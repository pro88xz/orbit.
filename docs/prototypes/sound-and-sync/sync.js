// Orbit's sync engine, small enough to read. It listens to a song, watches a video, and bends the video's time so that
// its cuts and hits land on the beat. Nothing here knows the answers beforehand: it only gets sound and pictures.
(function (root) {
  const RATE = 11025, HOP = 128, FPS = RATE / HOP;

  /** One quiet channel at a low rate. Beats don't need more. */
  function plain(channels, rate) {
    const step = rate / RATE, n = Math.floor(channels[0].length / step), out = new Float32Array(n);
    for (let i = 0; i < n; i++) {
      const a = Math.floor(i * step), b = Math.max(a + 1, Math.floor((i + 1) * step)); let s = 0;
      for (const c of channels) for (let k = a; k < b && k < c.length; k++) s += c[k];
      out[i] = s / (channels.length * (b - a));
    }
    return out;
  }

  /** How suddenly the sound gets louder, low and high tones apart, so a kick counts and a held note doesn't. */
  function onsets(x) {
    const n = Math.floor(x.length / HOP), low = new Float32Array(n), mid = new Float32Array(n), high = new Float32Array(n), boom = new Float32Array(n), snap = new Float32Array(n);
    let l = 0, m = 0;
    for (let f = 0; f < n; f++) {
      let a = 0, b = 0, c = 0;
      for (let i = f * HOP; i < (f + 1) * HOP; i++) { l += 0.08 * (x[i] - l); m += 0.55 * (x[i] - m); a += l * l; b += (m - l) ** 2; c += (x[i] - m) ** 2; }
      low[f] = Math.log1p(900 * a / HOP); mid[f] = Math.log1p(900 * b / HOP); high[f] = Math.log1p(900 * c / HOP); boom[f] = Math.sqrt(a / HOP); snap[f] = Math.sqrt(c / HOP);
    }
    const o = new Float32Array(n), drum = new Float32Array(n);
    // The drum and the clap, by how loud they really are. A clap or snare sits on the beat in nearly all music people
    // dance to, while the kick likes to come early or late, so the clap has the bigger say.
    for (let f = 2; f < n; f++) drum[f] = Math.max(0, boom[f] - boom[f - 2]) + 9 * Math.max(0, snap[f] - snap[f - 2]);
    for (let f = 2; f < n; f++) o[f] = 1.6 * Math.max(0, low[f] - low[f - 2]) + Math.max(0, mid[f] - mid[f - 2]) + 0.7 * Math.max(0, high[f] - high[f - 2]);
    // Judged against its surroundings, so a quiet verse has beats too.
    const w = Math.round(FPS * 0.8), out = new Float32Array(n); let sum = 0;
    for (let f = 0; f < n + w; f++) { if (f < n) sum += o[f]; if (f - 2 * w >= 0) sum -= o[f - 2 * w]; const at = f - w; if (at >= 0) out[at] = Math.max(0, o[at] - sum / (2 * w)); }
    let sd = 0; for (const v of out) sd += v * v; sd = Math.sqrt(sd / n) || 1; for (let f = 0; f < n; f++) out[f] /= sd;
    return { o: out, drum };
  }

  /** The tempo at which the song looks most like itself a beat, two and four beats later. */
  function tempo(o) {
    const at = (lag) => { const a = Math.floor(lag), t = lag - a; let s = 0; for (let i = 0; i + a + 1 < o.length; i++) s += o[i] * ((1 - t) * o[i + a] + t * o[i + a + 1]); return s / (o.length - a); };
    let best = 0, bpm = 120;
    const rate = (b) => { const lag = 60 * FPS / b; return (0.7 * at(lag) + 0.5 * at(2 * lag) + 1.3 * at(4 * lag) + 0.8 * at(8 * lag)) * Math.exp(-0.5 * (Math.log2(b / 115) / 0.75) ** 2); };
    for (let b = 66; b <= 180; b += 1) { const s = rate(b); if (s > best) { best = s; bpm = b; } }
    let fine = bpm; best = 0;
    for (let b = bpm - 1.5; b <= bpm + 1.5; b += 0.1) { const s = rate(b); if (s > best) { best = s; fine = b; } }
    return fine;
  }

  /** Walks through the song a beat at a time, preferring steady steps but following the drummer. */
  function beats(o, drum, bpm) {
    const p = 60 * FPS / bpm, n = o.length, score = new Float32Array(n), from = new Int32Array(n).fill(-1);
    for (let i = 0; i < n; i++) {
      let best = 0, k = -1;
      for (let j = Math.max(0, Math.round(i - 1.6 * p)); j <= i - 0.6 * p; j++) { const s = score[j] - 160 * Math.log((i - j) / p) ** 2; if (s > best) { best = s; k = j; } }
      score[i] = o[i] + (k >= 0 ? best : 0); from[i] = k;
    }
    let end = n - 1; for (let i = Math.max(0, Math.floor(n - 1.5 * p)); i < n; i++) if (score[i] > score[end]) end = i;
    const out = []; for (let i = end; i >= 0; i = from[i]) out.push(i / FPS);
    out.reverse();
    // Many songs put the melody between the beats. If the drum is there too seldom, this walked on the wrong foot.
    const hits = (shift) => { let s = 0; for (const t of out) { const c = Math.round((t + shift) * FPS); let m = 0; for (let f = c - 3; f <= c + 3; f++) m = Math.max(m, drum[f] || 0); s += m; } return s; };
    if (hits(30 / bpm) > 1.02 * hits(0)) for (let i = 0; i < out.length; i++) out[i] += 30 / bpm;
    while (out.length && out[0] - 60 / bpm > 0.02) out.unshift(out[0] - 60 / bpm);
    return out;
  }

  /** Everything about a song that the match needs. */
  function listen(channels, rate) {
    const x = plain(channels, rate), { o, drum } = onsets(x), bpm = tempo(o), b = beats(o, drum, bpm);
    const power = []; for (let i = 0; i < x.length; i += RATE / 2) { let s = 0; const e = Math.min(x.length, i + RATE / 2); for (let k = i; k < e; k++) s += x[k] * x[k]; power.push(Math.sqrt(s / (e - i))); }
    const sure = b.map((t) => { let m = 0; for (let f = Math.round((t - 0.05) * FPS); f <= (t + 0.05) * FPS; f++) m = Math.max(m, o[f] || 0); return m; });
    return { bpm, beats: b, sure, power, length: x.length / RATE };
  }

  /** Where the song is at its strongest for this long, starting on a beat. */
  function strongest(song, need) {
    let best = -1, at = 0;
    for (const t of song.beats) { if (t + need > song.length) break; let s = 0, n = 0; for (let k = Math.floor(t * 2); k < (t + need) * 2; k++, n++) s += song.power[k] || 0; const lift = (song.power[Math.floor(t * 2)] || 0) - (song.power[Math.floor(t * 2) - 2] || 0); if (s / n + 0.5 * lift > best) { best = s / n + 0.5 * lift; at = t; } }
    return at;
  }

  /** Small grey pictures in, moments out. A cut changes the whole picture. A hit is a sudden change of pace inside one. */
  function watch(frames, fps) {
    const n = frames.length, move = new Float32Array(n), whole = new Float32Array(n), bins = 16;
    const count = (f) => { const h = new Float32Array(bins); for (const v of f) h[v >> 4]++; return h; };
    let last = count(frames[0]);
    for (let i = 1; i < n; i++) { let s = 0; for (let k = 0; k < frames[i].length; k++) s += Math.abs(frames[i][k] - frames[i - 1][k]); move[i] = s / frames[i].length; const h = count(frames[i]); let d = 0; for (let k = 0; k < bins; k++) d += Math.abs(h[k] - last[k]); whole[i] = d / frames[i].length; last = h; }
    const middle = [...move].sort((a, b) => a - b)[n >> 1] || 0.01, found = [];
    for (let i = 2; i < n - 1; i++) if (whole[i] > 0.35 && move[i] > 4 * middle && !(found.length && (i - 0.5) / fps - found[found.length - 1].t < 0.3)) found.push({ t: (i - 0.5) / fps, cut: true, strength: 1 });
    const near = (t) => found.some((f) => f.cut && Math.abs(f.t - t) < 0.22), hits = [];
    for (let i = 2; i < n - 2; i++) {
      const jump = move[i] - 0.5 * (move[i - 2] + move[Math.min(n - 1, i + 3)]);
      if (move[i] >= move[i - 1] && move[i] > move[i + 1] && jump > 0.35 * middle && !near(i / fps)) hits.push({ t: (i - 0.5) / fps, cut: false, strength: jump });
    }
    hits.sort((a, b) => b.strength - a.strength); const top = hits.length ? hits[Math.min(2, hits.length - 1)].strength : 1;
    for (const h of hits) if (h.strength > 0.18 * top && found.every((f) => Math.abs(f.t - h.t) > 0.3)) found.push({ ...h, strength: Math.min(1, h.strength / top) });
    return { moments: found.sort((a, b) => a.t - b.t), move };
  }

  /**
   * Gives moments a beat each, in order. Between two of them the video runs a little faster or slower, never more than
   * [bend]. A moment that would need more is left alone. Returns pairs: this second of the result shows that second of the video.
   */
  function match(moments, song, start, length, bend) {
    const grid = []; song.beats.forEach((b, i) => { const next = song.beats[i + 1] ?? b + 60 / song.bpm; grid.push({ t: b - start, w: 1 }); grid.push({ t: (b + next) / 2 - start, w: 0.45 }); });
    let win = null;
    // The song may start up to half a beat earlier or later, which nobody hears and which saves a lot of bending.
    for (let shift = -0.5; shift < 0.5; shift += 0.0625) {
      const off = shift * 60 / song.bpm; if (start + off < 0) continue;
      const g = grid.map((x) => ({ t: x.t - off, w: x.w })).filter((x) => x.t > 0.15 && x.t < length * 1.3);
      const states = [{ v: 0, t: 0, score: 0, back: null, m: -1 }];
      for (let i = 0; i < moments.length; i++) {
        const e = moments[i], options = [];
        for (const s of states) for (const b of g) {
          if (b.t <= s.t + 0.12) continue; const speed = (e.t - s.v) / (b.t - s.t); if (speed > 1 + bend) continue; if (speed < 1 / (1 + bend)) break;
          options.push({ v: e.t, t: b.t, back: s, m: i, score: s.score + b.w * (e.cut ? 1.5 : 0.6 + 0.6 * e.strength) - 2.2 * Math.abs(Math.log(speed)) - 1.2 * Math.abs(Math.log(speed)) * (e.t - s.v) });
        }
        options.sort((a, b) => b.score - a.score); const seen = new Set();
        for (const o of options) { const k = Math.round(o.t * 50); if (!seen.has(k) && seen.size < 6) { seen.add(k); states.push(o); } }
        if (states.length > 60) states.splice(0, states.length, ...states.sort((a, b) => b.score - a.score).slice(0, 60).sort((a, b) => a.v - b.v || a.t - b.t));
      }
      const top = states.reduce((a, b) => (b.score > a.score ? b : a)); if (!win || top.score > win.top.score) win = { top, off };
    }
    const pairs = []; for (let s = win.top; s; s = s.back) pairs.unshift([s.t, s.v]);
    const [t, v] = pairs[pairs.length - 1]; pairs.push([t + (length - v), length]);
    return { pairs, start: start + win.off, length: pairs[pairs.length - 1][0] };
  }

  const follow = (pairs, x, from, to) => { let i = 1; while (i < pairs.length - 1 && x > pairs[i][from]) i++; const a = pairs[i - 1], b = pairs[i], d = b[from] - a[from]; return d ? a[to] + (x - a[from]) * (b[to] - a[to]) / d : a[to]; };
  const videoAt = (pairs, t) => follow(pairs, t, 0, 1), shownAt = (pairs, v) => follow(pairs, v, 1, 0);

  /** How many moments are heard as being on the beat: within 50 thousandths of a second of a beat or the half between two. */
  function score(moments, song, plan) {
    const g = []; song.beats.forEach((b, i) => { g.push(b); if (song.beats[i + 1]) g.push((b + song.beats[i + 1]) / 2); });
    const on = moments.map((m) => { const t = shownAt(plan.pairs, m.t) + plan.start; return Math.min(...g.map((b) => Math.abs(b - t))) < 0.05; });
    let bent = 0; for (let i = 1; i < plan.pairs.length; i++) { const s = (plan.pairs[i][1] - plan.pairs[i - 1][1]) / (plan.pairs[i][0] - plan.pairs[i - 1][0]); bent = Math.max(bent, Math.abs(s - 1)); }
    return { on, hit: on.filter(Boolean).length, of: moments.length, bent };
  }
  const untouched = (start, length) => ({ pairs: [[0, 0], [length, length]], start, length });

  root.Sync = { listen, strongest, watch, match, score, videoAt, shownAt, untouched };
})(typeof window === 'undefined' ? globalThis : window);
