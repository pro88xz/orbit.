// Songs made up on the spot, so the prototype has something real to listen to and nobody's music is copied.
(function (root) {
  const RATE = 22050;
  const list = [
    { id: 'a', title: 'Palm Wine Sunday', artist: 'Kofi Lane', bpm: 104, root: 57, scale: [0, 3, 5, 7, 10], kind: 'afro', art: ['#f2a33a', '#7a2e1d', 'sun'] },
    { id: 'b', title: 'Night Bus Home', artist: 'Mara Quist', bpm: 88, root: 53, scale: [0, 3, 5, 7, 10], kind: 'slow', art: ['#27406b', '#e8c37a', 'moon'] },
    { id: 'c', title: 'Run It Twice', artist: 'Delta Sixteen', bpm: 140, root: 50, scale: [0, 2, 3, 7, 8], kind: 'trap', art: ['#c8362f', '#1b1b1d', 'bars'] },
    { id: 'd', title: 'Rooftop Water', artist: 'Ines & the Tide', bpm: 122, root: 60, scale: [0, 2, 4, 7, 9], kind: 'house', art: ['#2f8f83', '#f0e3c4', 'wave'] },
    { id: 'e', title: 'Hands Up, Freetown', artist: 'Kofi Lane', bpm: 112, root: 55, scale: [0, 2, 4, 7, 9], kind: 'afro', art: ['#e2533b', '#ffd27a', 'sun'] },
    { id: 'f', title: 'Slow Letter', artist: 'Mara Quist', bpm: 76, root: 58, scale: [0, 3, 5, 7, 10], kind: 'slow', art: ['#6d4a7c', '#f1c9b5', 'moon'] },
    { id: 'g', title: 'Copper Wire', artist: 'Delta Sixteen', bpm: 128, root: 52, scale: [0, 3, 5, 6, 10], kind: 'house', art: ['#b46a3c', '#20242b', 'bars'] },
    { id: 'h', title: 'First Rain', artist: 'Ines & the Tide', bpm: 96, root: 62, scale: [0, 2, 4, 7, 9], kind: 'afro', art: ['#3b6ea5', '#cfe3ee', 'wave'] },
  ];
  const patterns = {
    afro: { kick: [0, 3, 6, 10, 12], clap: [4, 12], hat: [0, 2, 4, 6, 7, 8, 10, 12, 14, 15], bass: [0, 3, 6, 10, 14], pluck: [2, 5, 8, 11, 14] },
    slow: { kick: [0, 7, 10], clap: [4, 12], hat: [0, 2, 4, 6, 8, 10, 12, 14], bass: [0, 7, 10], pluck: [0, 3, 6, 9, 12] },
    trap: { kick: [0, 6, 10], clap: [8], hat: [0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15], bass: [0, 6, 10], pluck: [0, 4, 7, 12] },
    house: { kick: [0, 4, 8, 12], clap: [4, 12], hat: [2, 6, 10, 14], bass: [2, 5, 7, 10, 13], pluck: [0, 3, 6, 9, 12, 14] },
  };
  /** Sixteen bars: quiet, building, full, a breath, full again. */
  function make(s) {
    let seed = s.id.charCodeAt(0) * 7919 + s.bpm; const rnd = () => ((seed = (seed * 16807) % 2147483647) / 2147483647);
    const step = 60 / s.bpm / 4, bars = s.bpm > 110 ? 20 : 14, length = bars * 16 * step + 0.6, x = new Float32Array(Math.floor(length * RATE)), p = patterns[s.kind];
    const add = (t, dur, f) => { const a = Math.floor(t * RATE), n = Math.min(Math.floor(dur * RATE), x.length - a); for (let i = 0; i < n; i++) x[a + i] += f(i / RATE); };
    const hz = (m) => 440 * 2 ** ((m - 69) / 12), TAU = Math.PI * 2;
    const chords = [0, 3, 1, 4].map((k) => k % s.scale.length);
    for (let bar = 0; bar < bars; bar++) {
      const u = bar / bars, full = (u >= 0.35 && u < 0.7) || u >= 0.78, quiet = u < 0.14, rest = u >= 0.7 && u < 0.78, base = s.scale[chords[bar % 4]];
      for (let i = 0; i < 16; i++) {
        const t = (bar * 16 + i) * step + (rnd() - 0.5) * 0.006;
        if (p.kick.includes(i) && !quiet && !rest) add(Math.max(0, t), 0.24, (q) => (full ? 0.75 : 0.5) * Math.sin(TAU * (46 * q + 9 * (1 - Math.exp(-q * 32)))) * Math.exp(-q * 15));
        if (p.clap.includes(i) && !quiet && !rest) add(Math.max(0, t), 0.16, (q) => (full ? 0.3 : 0.2) * (rnd() * 2 - 1) * Math.exp(-q * 26));
        if (p.hat.includes(i) && !rest) { let was = 0; add(Math.max(0, t), 0.05, (q) => { const w = rnd() * 2 - 1, h = w - was; was = w; return (full ? 0.1 : 0.06) * h * Math.exp(-q * 80); }); }
        if (p.bass.includes(i) && full) { const f = hz(s.root - 24 + base); add(Math.max(0, t), step * 2.6, (q) => 0.3 * Math.tanh(1.8 * Math.sin(TAU * f * q)) * Math.min(1, q * 90) * Math.exp(-q * 5)); }
        if (p.pluck.includes(i)) { const f = hz(s.root + s.scale[(i + bar + chords[bar % 4]) % s.scale.length]); add(Math.max(0, t), 0.5, (q) => (full ? 0.13 : 0.16) * (Math.sin(TAU * f * q) + 0.4 * Math.sin(TAU * 2 * f * q) + 0.2 * Math.sin(TAU * 3 * f * q)) * Math.min(1, q * 200) * Math.exp(-q * 7)); }
      }
      for (const k of [0, 2, 4]) { const f = hz(s.root - 12 + base + s.scale[k % s.scale.length] * (k ? 1 : 0)), d = 16 * step; add(bar * d, d, (q) => 0.045 * (Math.sin(TAU * f * q) + 0.5 * Math.sin(TAU * f * 1.004 * q)) * Math.min(1, q * 6) * Math.min(1, (d - q) * 6)); }
    }
    for (let i = 0; i < x.length; i++) x[i] = Math.tanh(x[i] * 1.15) * 0.85;
    return x;
  }
  root.Songs = { RATE, list, make };
})(typeof window === 'undefined' ? globalThis : window);
