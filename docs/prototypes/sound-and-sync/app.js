{
  const $ = (id) => document.getElementById(id), icon = (n) => `<svg viewBox="0 0 256 256" aria-hidden="true"><path d="${ICONS[n]}"/></svg>`;
  const safe = (s) => String(s).replace(/[&<>"']/g, (c) => `&#${c.charCodeAt(0)};`), clock = (s) => `${Math.floor(s / 60)}:${String(Math.floor(s % 60)).padStart(2, '0')}`;
  const BONE = '#f2efe9', FAINT = 'rgba(242,239,233,.34)', LINE = 'rgba(242,239,233,.14)', SIGNAL = '#d9ff3d', LONG = Clip.LENGTH, calm = matchMedia('(prefers-reduced-motion: reduce)').matches;
  const remember = { get: (k) => { try { return localStorage.getItem('orbit-sound-' + k); } catch { return null; } }, set: (k, v) => { try { v == null ? localStorage.removeItem('orbit-sound-' + k) : localStorage.setItem('orbit-sound-' + k, v); } catch { /* not kept */ } } };

  // Sound
  let ctx, songGain, clipGain, seen = null, thump = null;
  const vol = { clip: 0.6, song: 0.8 };
  function wake() {
    if (!ctx) { ctx = new (window.AudioContext || window.webkitAudioContext)(); songGain = ctx.createGain(); clipGain = ctx.createGain(); songGain.connect(ctx.destination); clipGain.connect(ctx.destination); levels(); }
    if (ctx.state !== 'running') ctx.resume(); return ctx;
  }
  const levels = () => { if (ctx) { songGain.gain.value = vol.song ** 1.5; clipGain.gain.value = vol.clip ** 1.5; } };
  /** The video's own sound: a ball hitting the ground, made once. */
  function bounce() { if (!thump) { const n = 5000, b = ctx.createBuffer(1, n, 22050), d = b.getChannelData(0); for (let i = 0; i < n; i++) { const q = i / 22050; d[i] = 0.9 * Math.sin(6.283 * (95 * q + 5 * (1 - Math.exp(-q * 60)))) * Math.exp(-q * 26) + 0.25 * (Math.random() * 2 - 1) * Math.exp(-q * 160); } thump = b; } return thump; }

  // Songs
  const songs = Songs.list.map((s, i) => ({ ...s, added: (i * 5) % 8, length: (s.bpm > 110 ? 20 : 14) * 16 * 60 / s.bpm / 4 + 0.6 }));
  function load(s) {
    if (s.buf) return s; const x = Songs.make(s); s.buf = wake().createBuffer(1, x.length, Songs.RATE); s.buf.copyToChannel(x, 0); return finish(s);
  }
  function finish(s) {
    s.length = s.buf.duration; const d = s.buf.getChannelData(0), n = 600, step = d.length / n; s.peaks = Array.from({ length: n }, (_, i) => { let m = 0; for (let k = Math.floor(i * step); k < (i + 1) * step; k += 7) m = Math.max(m, Math.abs(d[k] || 0)); return m; }); const top = Math.max(...s.peaks, 0.01); s.peaks = s.peaks.map((p) => p / top); return s;
  }
  const heard = (s) => (s.info ??= Sync.listen(Array.from({ length: Math.min(2, s.buf.numberOfChannels) }, (_, c) => s.buf.getChannelData(c)), s.buf.sampleRate));
  function art(s) {
    const [a, b, k] = s.art, shape = { sun: `<circle cx="24" cy="30" r="12" fill="${b}"/><path d="M0 34h48v14H0z" fill="${b}" opacity=".55"/>`, moon: `<circle cx="28" cy="20" r="12" fill="${b}"/><circle cx="33" cy="16" r="11" fill="${a}"/>`, bars: `<path d="M8 48V22h7v26zM20 48V10h7v38zM32 48V28h7v20z" fill="${b}"/>`, wave: `<path d="M0 28c8-8 16-8 24 0s16 8 24 0v20H0z" fill="${b}"/><path d="M0 38c8-6 16-6 24 0s16 6 24 0v10H0z" fill="${a}" opacity=".6"/>`, own: `<circle cx="24" cy="24" r="14" fill="none" stroke="${b}" stroke-width="3"/><circle cx="24" cy="24" r="4" fill="${b}"/>` }[k];
    return `<svg viewBox="0 0 48 48" aria-hidden="true"><path d="M0 0h48v48H0z" fill="${a}"/>${shape}</svg>`;
  }

  // One thing plays at a time. The sound's own clock moves the pictures, so they can't drift apart.
  let now = null;
  function stop() { if (now) { now.nodes.forEach((n) => { try { n.stop(); } catch { /* over */ } }); now = null; } document.querySelectorAll('.vid').forEach((v) => v.classList.remove('on')); showPlaying(); }
  function play(kind, song, from, long, plan, at = 0) {
    stop(); const c = wake(), t0 = c.currentTime + 0.05, nodes = [];
    if (song) { const n = c.createBufferSource(); n.buffer = song.buf; n.connect(songGain); n.start(t0, from + at, Math.max(0.05, long - at)); nodes.push(n); }
    if (plan) for (const h of Clip.HITS) { const t = Sync.shownAt(plan.pairs, h) - at; if (t >= 0) { const n = c.createBufferSource(); n.buffer = bounce(); n.connect(clipGain); n.start(t0 + t); nodes.push(n); } }
    now = { kind, song, from, long, plan, t0, at, nodes }; if (kind === 'edit') $('e-vid').classList.add('on'); if (kind === 'part') $('p-vid').classList.add('on'); showPlaying();
  }
  const where = () => (now ? Math.max(0, ctx.currentTime - now.t0 - Math.min(0.3, ctx.outputLatency || 0) + now.at) : 0);

  // Pictures
  function fit(c) { const r = c.getBoundingClientRect(), k = Math.min(2.5, devicePixelRatio || 1), w = Math.round(r.width * k), h = Math.round(r.height * k); if (c.width !== w || c.height !== h) { c.width = w; c.height = h; } const x = c.getContext('2d'); x.setTransform(k, 0, 0, k, 0, 0); x.clearRect(0, 0, r.width, r.height); return [x, r.width, r.height]; }
  const film = (id, v) => { const [x, w, h] = fit($(id)); if (w) Clip.draw(x, w, h, Math.min(LONG - 0.01, v)); };
  function wave(x, song, a, b, X, y, w, h, colour) { const n = Math.floor(w / 4); x.fillStyle = colour; for (let i = 0; i < n; i++) { const t = a + (b - a) * (i + 0.5) / n, p = song.peaks[Math.floor(t / song.length * song.peaks.length)]; if (t < 0 || p == null) continue; const q = Math.max(2, p * h); x.beginPath(); x.roundRect(X + i * 4, y + (h - q) / 2, 2.4, q, 1.2); x.fill(); } }

  // Editor
  const my = { song: null, start: 0, mode: 'off', plans: {} };
  const plan = () => (my.song ? my.plans[my.mode] || Sync.untouched(my.start, LONG) : Sync.untouched(0, LONG));
  const watched = () => { if (!seen) { const fps = 24, W = 40, H = 71, c = document.createElement('canvas'); c.width = W; c.height = H; const x = c.getContext('2d', { willReadFrequently: true }), f = []; for (let i = 0; i < LONG * fps; i++) { Clip.draw(x, W, H, i / fps); const d = x.getImageData(0, 0, W, H).data, g = new Uint8Array(W * H); for (let k = 0; k < g.length; k++) g[k] = (d[k * 4] * 3 + d[k * 4 + 1] * 6 + d[k * 4 + 2]) / 10; f.push(g); } seen = Sync.watch(f, fps); } return seen; };
  const editPlay = (at = 0) => { const p = plan(); play('edit', my.song, p.start, p.length, p, at); };
  const slider = (id, name, i, v) => `<div class="vol"><label for="${id}">${icon(i)}${name}</label><input type="range" id="${id}" min="0" max="100" value="${v * 100}" style="--v:${v * 100}%"></div>`;
  function panel() {
    const s = my.song; $('e-tag').hidden = my.mode === 'off'; $('e-len').textContent = clock(plan().length);
    if (!s) $('panel').innerHTML = slider('v-clip', 'Video', 'vol', vol.clip) + `<button class="big soft" id="add">${icon('note')}Add a sound</button><p class="tiny">From this phone. Only use sound you made or have permission to use.</p>`;
    else {
      const m = watched().moments, was = my.info && Sync.score(m, my.info, Sync.untouched(my.start, LONG)), is = my.info && my.mode !== 'off' && Sync.score(m, my.info, plan());
      $('panel').innerHTML = `<div class="row"><span class="art">${art(s)}</span><span style="flex:1"><b class="cut" style="display:block;font-size:16px;font-weight:600">${safe(s.title)}</b><span class="small num">${clock(my.start)} to ${clock(my.start + LONG)}</span></span><button id="change" style="font-weight:700;font-size:13px;height:44px;padding:0 4px">Change</button><button id="drop" style="font-weight:700;font-size:13px;height:44px;padding:0 4px;color:var(--clay)">Remove</button></div>`
        + (my.plans.tight ? `<canvas id="lanes" role="img" aria-label="Your moves above, the beats below"></canvas><div class="seg">${[['off', 'Original'], ['natural', 'Natural'], ['tight', 'Tight']].map(([k, n]) => `<button data-mode="${k}" aria-pressed="${my.mode === k}">${n}</button>`).join('')}</div><p class="small num">${is ? `${is.hit} of ${is.of} moves are on the beat. It was ${was.hit}. The speed changes by ${Math.round(is.bent * 100)}% at most.` : `As you filmed it. ${was.hit} of ${was.of} moves happen to be on the beat.`}</p>`
          : slider('v-clip', 'Video', 'vol', vol.clip) + slider('v-song', 'Added', 'note', vol.song) + `<button class="big" id="sync">${icon('sync')}Sync video</button>`);
    }
    for (const [id, k] of [['v-clip', 'clip'], ['v-song', 'song']]) $(id)?.addEventListener('input', (e) => { vol[k] = e.target.value / 100; e.target.style.setProperty('--v', e.target.value + '%'); levels(); });
    $('add')?.addEventListener('click', () => { stop(); remember.get('music') ? openList() : sheet('ask'); }); $('change')?.addEventListener('click', () => { stop(); openList(); });
    $('drop')?.addEventListener('click', () => { stop(); Object.assign(my, { song: null, mode: 'off', plans: {}, info: null }); panel(); news('Sound removed'); });
    $('sync')?.addEventListener('click', () => { stop(); remember.get('told') ? sync() : sheet('tell'); });
    document.querySelectorAll('[data-mode]').forEach((b) => b.addEventListener('click', () => { my.mode = b.dataset.mode; panel(); editPlay(); }));
  }
  function lanes(t) {
    if (!$('lanes') || !my.info) return; const [x, w, h] = fit($('lanes')), p = plan(), at = (s) => 6 + (w - 12) * s / p.length, on = Sync.score(watched().moments, my.info, p).on, top = 12, low = h - 12;
    my.info.beats.forEach((b, i) => { const q = b - p.start; if (q < -0.02 || q > p.length) return; x.fillStyle = FAINT; x.fillRect(at(q) - 1, low - 6, 2, 12); });
    watched().moments.forEach((m, i) => { const q = at(Sync.shownAt(p.pairs, m.t)); x.strokeStyle = on[i] ? BONE : LINE; x.lineWidth = on[i] ? 1.5 : 1; x.beginPath(); x.moveTo(q, top + 6); x.lineTo(q, low - 8); x.stroke(); x.fillStyle = on[i] ? BONE : FAINT; x.beginPath(); m.cut ? x.roundRect(q - 2.5, top - 8, 5, 16, 2) : x.arc(q, top, 4.5, 0, 7); x.fill(); });
    x.fillStyle = SIGNAL; x.fillRect(at(Math.min(t, p.length)) - 1, 0, 2, h);
  }

  // The sync itself, shown while it happens
  let working = null;
  async function sync() {
    const names = ['Watching your video', 'Listening to the song', 'Matching them']; $('steps').innerHTML = names.map((n) => `<li>${icon('check')}<span>${n}</span></li>`).join(''); $('busy').classList.add('on');
    const li = [...$('steps').children], hold = (ms) => new Promise((r) => setTimeout(r, calm ? 60 : ms)), step = async (i, job, done) => { li[i].className = 'now'; working = { i, from: performance.now() }; await hold(60); const r = job(); await hold(1150); li[i].className = 'done'; li[i].lastChild.textContent = done(r); return r; };
    try {
      const m = (await step(0, watched, (r) => `${r.moments.filter((q) => q.cut).length} cuts and ${r.moments.filter((q) => !q.cut).length} moves found`)).moments;
      my.info = await step(1, () => heard(my.song), (r) => `${Math.round(r.bpm)} beats a minute`);
      await step(2, () => { my.plans = { natural: Sync.match(m, my.info, my.start, LONG, 0.1), tight: Sync.match(m, my.info, my.start, LONG, 0.25) }; }, () => 'Moved onto the beat');
      await hold(450); my.mode = 'tight';
    } catch (e) { my.plans = {}; my.mode = 'off'; news("Couldn't sync this one. Try another part."); }
    working = null; $('busy').classList.remove('on'); panel(); if (my.mode !== 'off') editPlay();
  }
  function work() {
    const [x, w, h] = fit($('work')), u = calm ? 1 : Math.min(1, (performance.now() - working.from) / 1050), k = working.i, m = seen?.moments || [], n = 9, fw = (w - (n - 1) * 4) / n, fh = Math.min(72, fw * 1.78);
    for (let i = 0; i < n; i++) { x.save(); x.beginPath(); x.roundRect(i * (fw + 4), 0, fw, fh, 5); x.clip(); x.translate(i * (fw + 4), 0); x.globalAlpha = k || i / n < u ? 1 : 0.25; Clip.draw(x, fw, fh, LONG * (i + 0.5) / n); x.restore(); }
    const at = (t) => w * t / LONG, y = fh + 16, low = h - 14, p = my.plans.tight, ease = k === 2 ? 1 - (1 - u) ** 3 : 0;
    if (k > 0 && my.song) wave(x, my.song, my.start, my.start + LONG, 0, h - 44, w, 40, 'rgba(242,239,233,.2)');
    if (k > 0 && my.info) for (const b of my.info.beats) { const q = b - my.start; if (q >= 0 && q <= LONG && (k > 1 || q / LONG < u)) { x.fillStyle = BONE; x.fillRect(at(q) - 1, low - 16, 2, 20); } }
    for (const q of m) { if (!k && q.t / LONG > u) continue; const X = at(q.t + (p ? (Sync.shownAt(p.pairs, q.t) + p.start - my.start - q.t) * ease : 0)); x.fillStyle = BONE; x.beginPath(); q.cut ? x.roundRect(X - 2.5, y - 8, 5, 16, 2) : x.arc(X, y, 4.5, 0, 7); x.fill(); if (k === 2) { x.strokeStyle = `rgba(242,239,233,${0.5 * u})`; x.beginPath(); x.moveTo(X, y + 9); x.lineTo(X, low - 18); x.stroke(); } }
    if (k < 2 && u < 1) { x.fillStyle = SIGNAL; k ? x.fillRect(w * u - 1, h - 48, 2, 48) : x.fillRect(w * u - 1, 0, 2, fh + 26); }
  }

  // Library
  let picked = null, chip = 'All', own = null; const screen = (id, on) => $(id).classList.toggle('off', !on);
  function openList() { remember.set('music', 1); chips(); list(); screen('lib', true); }
  const chips = () => { $('chips').innerHTML = ['All', 'Newest', 'Artists', 'Fast', 'Slow'].map((c) => `<button aria-pressed="${c === chip}">${c}</button>`).join(''); [...$('chips').children].forEach((b) => (b.onclick = () => { chip = b.textContent; chips(); list(); })); };
  const row = (s) => `<button class="song" data-id="${s.id}" aria-label="Listen to ${safe(s.title)} by ${safe(s.artist)}"><span class="art${picked === s ? ' on' : ''}${now ? '' : ' still'}">${art(s)}<span class="eq"><i></i><i></i><i></i></span></span><span class="t"><b class="cut">${safe(s.title)}</b><span class="small cut" style="display:block">${safe(s.artist)}</span></span><span class="small num">${clock(s.length)}</span></button>`;
  function list() {
    const q = $('q').value.trim().toLowerCase(), all = own ? [own, ...songs] : songs; let r = all.filter((s) => !q || (s.title + ' ' + s.artist).toLowerCase().includes(q));
    if (chip === 'Newest') r = [...r].sort((a, b) => a.added - b.added); if (chip === 'Fast') r = r.filter((s) => (s.bpm || s.info?.bpm || 0) >= 112); if (chip === 'Slow') r = r.filter((s) => (s.bpm || s.info?.bpm || 999) < 100); if (chip === 'Artists') r = [...r].sort((a, b) => a.artist.localeCompare(b.artist)); else if (chip === 'All') r = [...r].sort((a, b) => (b === own) - (a === own) || a.title.localeCompare(b.title));
    let last = ''; $('l-count').textContent = `${all.length} songs`;
    $('list').innerHTML = (r.map((s) => (chip === 'Artists' && s.artist !== last ? `<p class="small" style="padding:14px 20px 2px;font-weight:600">${safe((last = s.artist))}</p>` : '') + row(s)).join('') || `<p class="small" style="padding:40px 20px;text-align:center">Nothing called "${safe($('q').value.trim())}". Try fewer letters.</p>`)
      + `<label class="song own" for="file"><span class="art" style="background:var(--fill);display:grid;place-items:center"><span style="width:22px">${icon('up')}</span></span><span class="t"><b>Try a song of your own</b><span class="small">It stays on your phone</span></span></label><input type="file" id="file" accept="audio/*" style="position:absolute;opacity:0;width:1px;height:1px">`;
    document.querySelectorAll('#list button.song').forEach((b) => (b.onclick = () => { const s = all.find((z) => z.id === b.dataset.id); if (picked === s && now) return pause(); if (picked === s && s.at > 0) return listenTo(s, s.at); listenTo(s, 0); }));
    $('file').onchange = (e) => take(e.target.files[0]);
  }
  function listenTo(s, at) { wake(); load(s); picked = s; s.at = 0; play('list', s, 0, s.length, null, Math.min(at, s.length - 0.2)); mini(); list(); }
  function pause() { if (picked) picked.at = where(); stop(); }
  function mini() {
    const s = picked; $('mini').hidden = !s; if (!s) return; $('mini').innerHTML = `<canvas class="wave" id="seek" role="slider" tabindex="0" aria-label="Where in the song"></canvas><div class="row"><button class="round" id="toggle" aria-label="Pause">${icon('pause')}</button><span style="flex:1"><b class="cut" style="display:block">${safe(s.title)}</b><span class="small num" id="m-time"></span></span><button class="pill" id="use">Use it</button></div>`;
    $('toggle').onclick = () => (now ? pause() : listenTo(s, s.at || 0)); $('use').onclick = () => toPart(s);
    const go = (e) => { const r = $('seek').getBoundingClientRect(); listenTo(s, s.length * Math.min(0.98, Math.max(0, (e.clientX - r.left) / r.width))); }; $('seek').onclick = go; $('seek').onkeydown = (e) => { const d = { ArrowRight: 5, ArrowLeft: -5 }[e.key]; if (d) listenTo(s, Math.max(0, (now ? where() : s.at || 0) + d)); };
  }
  function showPlaying() { const on = !!now; if ($('toggle')) { $('toggle').innerHTML = icon(on ? 'pause' : 'play'); $('toggle').setAttribute('aria-label', on ? 'Pause' : 'Play'); } document.querySelectorAll('.art.on').forEach((a) => a.classList.toggle('still', !on)); }
  async function take(f) {
    if (!f) return; news('Opening your song'); wake();
    try { const buf = await ctx.decodeAudioData(await f.arrayBuffer()); if (buf.duration < LONG + 2) return news('That one is too short for this video'); own = finish({ id: 'own', title: f.name.replace(/\.[^.]+$/, '').slice(0, 60), artist: 'Your phone', art: ['#1f1f21', '#f2efe9', 'own'], buf, added: -1 }); $('q').value = ''; chip = 'All'; chips(); listenTo(own, 0); $('list').scrollTop = 0; }
    catch { news("Orbit can't play that file. Try an MP3 or M4A."); }
  }

  // Part
  let part = null; const snap = (t) => { const b = heard(part.song).beats.filter((q) => q + LONG <= part.song.length + 0.05); return b.length ? b.reduce((a, q) => (Math.abs(q - t) < Math.abs(a - t) ? q : a), b[0]) : 0; };
  function toPart(s) { stop(); part = { song: load(s), start: 0 }; part.start = my.song === s ? my.start : snap(Sync.strongest(heard(s), LONG)); $('p-name').textContent = s.title; screen('part', true); partPlay(); }
  const partPlay = () => { play('part', part.song, part.start, LONG, Sync.untouched(part.start, LONG)); };
  const partTime = () => { $('p-time').textContent = `${clock(part.start)} to ${clock(part.start + LONG)} · ${Math.round(heard(part.song).bpm)} beats a minute`; $('close').setAttribute('aria-valuetext', `Starts at ${clock(part.start)}`); };
  function drawPart() {
    const s = part.song, room = LONG * 0.16, a = part.start - room, b = part.start + LONG + room; { const [x, w, h] = fit($('close')), at = (t) => w * (t - a) / (b - a), l = at(part.start), r = at(part.start + LONG); wave(x, s, a, b, 0, 12, w, h - 24, FAINT); x.save(); x.beginPath(); x.rect(l, 0, r - l, h); x.clip(); x.clearRect(l, 0, r - l, h); wave(x, s, a, b, 0, 12, w, h - 24, BONE); x.restore(); for (const q of heard(s).beats) if (q > a && q < b) { x.fillStyle = q >= part.start - 0.01 && q <= part.start + LONG ? BONE : FAINT; x.fillRect(at(q) - 0.75, h - 7, 1.5, 7); } x.strokeStyle = BONE; x.lineWidth = 3; x.beginPath(); x.roundRect(l, 1.5, r - l, h - 3, 10); x.stroke(); if (now?.kind === 'part') { x.fillStyle = SIGNAL; x.fillRect(at(part.start + Math.min(LONG, where())) - 1, 4, 2, h - 8); } }
    const [x, w, h] = fit($('whole')), l = w * part.start / s.length, r = w * (part.start + LONG) / s.length; wave(x, s, 0, s.length, 0, 14, w, h - 28, FAINT); x.save(); x.beginPath(); x.rect(l, 0, r - l, h); x.clip(); x.fillStyle = 'rgba(242,239,233,.12)'; x.fillRect(l, 0, r - l, h); wave(x, s, 0, s.length, 0, 14, w, h - 28, BONE); x.restore(); x.strokeStyle = BONE; x.lineWidth = 2; x.beginPath(); x.roundRect(l + 1, 4, Math.max(8, r - l - 2), h - 8, 7); x.stroke();
  }
  function drag(id, secondsAcross, way) { const c = $(id); let from = null; c.onpointerdown = (e) => { stop(); try { c.setPointerCapture(e.pointerId); } catch { /* old browser */ } from = { x: e.clientX, start: part.start }; if (id === 'whole') { const r = c.getBoundingClientRect(), t = part.song.length * (e.clientX - r.left) / r.width; if (t < part.start || t > part.start + LONG) { part.start = clamp(t - LONG / 2); from.start = part.start; } } }; c.onpointermove = (e) => { if (from) { part.start = clamp(from.start + way * (e.clientX - from.x) / c.clientWidth * secondsAcross()); partTime(); } }; c.onpointerup = c.onpointercancel = () => { if (from) { from = null; part.start = snap(part.start); partTime(); partPlay(); } }; }
  const clamp = (t) => Math.max(0, Math.min(part.song.length - LONG, t));

  // Sheets and small news
  let back = null; function sheet(id) { document.querySelectorAll('.sheet').forEach((s) => s.classList.toggle('on', s.id === id)); if (id) { back = document.activeElement; $(id).querySelector('button').focus(); } else back?.focus?.(); }
  let timer; function news(t) { $('news').firstChild.textContent = t; $('news').classList.add('on'); clearTimeout(timer); timer = setTimeout(() => $('news').classList.remove('on'), 2200); }
  function showSync() { const [x, w, h] = fit($('show')), beat = 0.56, t = calm ? 3 : (performance.now() / 1000) % 5, u = t < 1.2 ? 0 : Math.min(1, (t - 1.2) / 0.9), k = 1 - (1 - u) ** 3, off = [0.1, -0.17, 0.2, -0.12, 0.16, -0.2, 0.08], n = off.length, gap = (w - 48) / (n - 1); for (let i = 0; i < n; i++) { const b = 24 + i * gap, m = b + off[i] * gap * 1.7 * (1 - k); x.fillStyle = FAINT; x.beginPath(); x.roundRect(b - 2, h - 48, 4, 26, 2); x.fill(); x.strokeStyle = `rgba(242,239,233,${0.15 + 0.7 * k})`; x.lineWidth = 1.5; x.beginPath(); x.moveTo(m, 46); x.lineTo(b, h - 52); x.stroke(); x.fillStyle = BONE; x.beginPath(); i === 3 ? x.roundRect(m - 3, 22, 6, 24, 3) : x.arc(m, 34, 7, 0, 7); x.fill(); } if (k === 1 && !calm) { const i = Math.floor((t - 2.1) / 0.4); if (i >= 0 && i < n) { x.fillStyle = SIGNAL; x.beginPath(); x.arc(24 + i * gap, 34, 9, 0, 7); x.fill(); } } }

  // Buttons
  const put = (id, i) => ($(id).innerHTML = icon(i)); put('e-back', 'back'); put('e-info', 'info'); put('l-close', 'x'); put('l-find', 'find'); put('p-back', 'back'); document.querySelectorAll('.go').forEach((g) => (g.innerHTML = icon('play')));
  $('ask-list').innerHTML = [['note', 'It reads songs, not your photos or messages'], ['phone', 'Nothing is sent anywhere until you post']].map(([i, t]) => `<li>${icon(i)}<span>${t}</span></li>`).join('');
  $('tell-list').innerHTML = [['cut', 'Your cuts and moves are found by watching the picture'], ['note', 'The beat is found by listening, whatever the tempo'], ['back', 'Go back to the original whenever you like']].map(([i, t]) => `<li>${icon(i)}<span>${t}</span></li>`).join('');
  $('tools').innerHTML = [['half', 'Looks'], ['text', 'Text'], ['stack', 'Templates'], ['cut', 'Trim'], ['note', 'Sound'], ['image', 'Cover']].map(([i, n]) => `<button class="${n === 'Sound' ? 'on' : ''}">${icon(i)}${n}</button>`).join(''); [...$('tools').children].forEach((b) => (b.onclick = () => b.className || news('Only Sound works in this prototype')));
  const fresh = () => { stop(); ['music', 'told'].forEach((k) => remember.set(k, null)); Object.assign(my, { song: null, start: 0, mode: 'off', plans: {}, info: null }); picked = null; mini(); screen('lib', false); screen('part', false); sheet(null); panel(); };
  $('e-back').onclick = () => { fresh(); news('Started over'); }; $('e-info').onclick = () => { stop(); sheet('about'); }; $('e-next').onclick = () => news('This is where the prototype ends'); $('about-ok').onclick = () => sheet(null); $('about-new').onclick = fresh;
  $('e-vid').onclick = () => (now ? stop() : editPlay()); $('p-vid').onclick = () => (now ? stop() : partPlay());
  $('ask-yes').onclick = () => { sheet(null); openList(); }; $('ask-no').onclick = () => { sheet(null); openList(); $('file').click(); }; $('tell-yes').onclick = () => { remember.set('told', 1); sheet(null); sync(); }; $('tell-no').onclick = () => sheet(null);
  $('l-close').onclick = () => { stop(); screen('lib', false); }; $('q').oninput = list; $('p-back').onclick = () => { stop(); screen('part', false); };
  $('p-best').onclick = () => { part.start = snap(Sync.strongest(heard(part.song), LONG)); partTime(); partPlay(); };
  $('p-use').onclick = () => { stop(); if (my.song !== part.song || my.start !== part.start) Object.assign(my, { song: part.song, start: part.start, mode: 'off', plans: {}, info: null }); screen('part', false); screen('lib', false); panel(); editPlay(); };
  $('close').onkeydown = (e) => { const d = { ArrowRight: 1, ArrowLeft: -1 }[e.key]; if (d) { part.start = snap(clamp(part.start + d * 60 / heard(part.song).bpm)); partTime(); partPlay(); } };
  drag('close', () => LONG * 1.32, -1); drag('whole', () => part.song.length, 1);
  document.querySelectorAll('.sheet').forEach((s) => (s.onclick = (e) => { if (e.target === s) sheet(null); })); addEventListener('keydown', (e) => { if (e.key === 'Escape') sheet(null); }); document.addEventListener('visibilitychange', () => { if (document.hidden) stop(); });

  // Every frame draws only what is on screen.
  function frame() {
    const t = where(); if (now && t >= now.long) { if (now.kind === 'edit') editPlay(); else if (now.kind === 'part') partPlay(); else { picked.at = 0; stop(); } }
    if (working) work(); else if (!$('part').classList.contains('off') && part) { film('film2', now?.kind === 'part' ? t : 0); drawPart(); if (!$('p-time').textContent || $('p-time').dataset.s !== part.song.id + part.start) { partTime(); $('p-time').dataset.s = part.song.id + part.start; } }
    else if (!$('lib').classList.contains('off')) { if (picked && $('seek')) { const s = picked, at = now ? t : s.at || 0, [x, w, h] = fit($('seek')); wave(x, s, 0, s.length, 0, 2, w, h - 4, FAINT); x.save(); x.beginPath(); x.rect(0, 0, w * at / s.length, h); x.clip(); x.clearRect(0, 0, w, h); wave(x, s, 0, s.length, 0, 2, w, h - 4, SIGNAL); x.restore(); $('m-time').textContent = `${clock(at)} of ${clock(s.length)}`; } }
    else { const p = plan(), q = now?.kind === 'edit' ? Math.min(t, p.length) : 0; film('film', now?.kind === 'edit' ? Sync.videoAt(p.pairs, q) : 0.35); lanes(q); }
    if ($('tell').classList.contains('on')) showSync(); requestAnimationFrame(frame);
  }
  panel(); requestAnimationFrame(frame);
}
