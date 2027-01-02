// The sample video: a ball on a court at dusk, drawn frame by frame. Its bounces and cuts were placed by hand, off any beat,
// the way a real video is. The engine is never told where they are.
(function (root) {
  const LENGTH = 12.4, CUTS = [4.1, 6.7, 9.6];
  const HITS = [0.62, 1.25, 1.93, 2.52, 3.2, 3.78, 4.72, 5.4, 5.98, 7.3, 7.95, 8.5, 9.15, 10.55, 11.3, 11.95];
  const near = (t) => { let d = 9; for (const h of HITS) if (t >= h) d = Math.min(d, t - h); return d; };
  const arc = (t, a, b) => { const list = [a, ...HITS.filter((h) => h > a && h < b), b]; let i = 0; while (i < list.length - 2 && t >= list[i + 1]) i++; const s = list[i], e = list[i + 1], u = (t - s) / (e - s); return { up: 4 * u * (1 - u) * (e - s) ** 2, u, i }; };
  function court(c, w, h, sky, ground, sun) {
    const g = c.createLinearGradient(0, 0, 0, h * 0.7); g.addColorStop(0, sky[0]); g.addColorStop(1, sky[1]); c.fillStyle = g; c.fillRect(0, 0, w, h);
    if (sun) { c.fillStyle = sun[3]; c.beginPath(); c.arc(w * sun[0], h * sun[1], w * sun[2], 0, 7); c.fill(); }
    c.fillStyle = ground; c.fillRect(0, h * 0.7, w, h * 0.3);
  }
  function ball(c, x, y, r, turn, flat) {
    c.save(); c.translate(x, y); c.scale(1 + flat * 0.35, 1 - flat * 0.35); c.rotate(turn);
    c.fillStyle = '#e07a35'; c.beginPath(); c.arc(0, 0, r, 0, 7); c.fill();
    c.fillStyle = '#b4561f'; c.beginPath(); c.arc(0, 0, r, 0.3, Math.PI - 0.3); c.quadraticCurveTo(0, r * 0.35, r * 0.95, r * 0.3); c.fill();
    c.strokeStyle = '#3a1c10'; c.lineWidth = r * 0.09; c.beginPath(); c.moveTo(-r, 0); c.lineTo(r, 0); c.moveTo(0, -r); c.lineTo(0, r); c.stroke();
    c.beginPath(); c.arc(-r * 1.25, 0, r * 0.95, -0.75, 0.75); c.stroke(); c.beginPath(); c.arc(r * 1.25, 0, r * 0.95, Math.PI - 0.75, Math.PI + 0.75); c.stroke(); c.restore();
  }
  const shade = (c, x, y, r, a) => { c.fillStyle = `rgba(20,8,14,${a})`; c.beginPath(); c.ellipse(x, y, r, r * 0.22, 0, 0, 7); c.fill(); };
  function dust(c, x, y, d, w) { if (d > 0.3) return; const u = d / 0.3; c.fillStyle = `rgba(255,226,190,${0.75 * (1 - u)})`; for (let k = 0; k < 8; k++) { const s = k < 4 ? -1 : 1, q = (k % 4) + 1; c.beginPath(); c.arc(x + s * q * w * 0.06 * (0.4 + u * 1.6), y - q * w * 0.012 * u * 4 * (1 - u) * 3, w * 0.022 * (1 - u * 0.6), 0, 7); c.fill(); } }
  function shoe(c, x, y, s, main, sole) { c.fillStyle = main; c.beginPath(); c.moveTo(x - s * 0.5, y - s * 0.62); c.lineTo(x - s * 0.1, y - s * 0.66); c.quadraticCurveTo(x + s * 0.02, y - s * 0.36, x + s * 0.42, y - s * 0.28); c.quadraticCurveTo(x + s * 0.66, y - s * 0.22, x + s * 0.64, y - s * 0.08); c.lineTo(x - s * 0.5, y - s * 0.08); c.closePath(); c.fill(); c.fillStyle = sole; c.fillRect(x - s * 0.52, y - s * 0.1, s * 1.18, s * 0.1); c.strokeStyle = sole; c.lineWidth = s * 0.035; for (let k = 0; k < 3; k++) { c.beginPath(); c.moveTo(x - s * 0.04 + k * s * 0.11, y - s * 0.5 + k * s * 0.08); c.lineTo(x + s * 0.1 + k * s * 0.11, y - s * 0.56 + k * s * 0.09); c.stroke(); } }
  function draw(c, w, h, v) {
    const d = near(v), shake = d < 0.12 ? (1 - d / 0.12) * w * 0.012 : 0; c.save(); c.translate(0, shake);
    if (v < CUTS[0]) {
      court(c, w, h, ['#3b2350', '#e98a5b'], '#6d2f34', [0.7, 0.43, 0.17, '#ffd59a']);
      c.fillStyle = '#4a2338'; for (let k = 0; k < 6; k++) c.fillRect(w * (k * 0.19 - 0.05), h * (0.5 + 0.045 * ((k * 7) % 4)), w * 0.16, h * 0.3); c.fillStyle = '#6d2f34'; c.fillRect(0, h * 0.7, w, h * 0.32);
      c.strokeStyle = '#f3d9b8'; c.lineWidth = w * 0.012; c.beginPath(); c.moveTo(0, h * 0.86); c.lineTo(w, h * 0.8); c.stroke();
      const a = arc(v, 0, CUTS[0]), r = w * 0.15, x = w * (0.3 + 0.1 * v), y = h * 0.82 - r - a.up * h * 0.95; shade(c, x, h * 0.82, r * (1.1 - Math.min(0.5, a.up)), 0.45); ball(c, x, y, r, v * 4, d < 0.1 ? 1 - d / 0.1 : 0); dust(c, x, h * 0.82, d, w);
    } else if (v < CUTS[1]) {
      court(c, w, h, ['#f0b27a', '#f7d9ae'], '#274b57', null); c.fillStyle = '#1d3a45'; c.fillRect(0, h * 0.84, w, h * 0.2); c.strokeStyle = '#f4f0e6'; c.lineWidth = w * 0.02; c.beginPath(); c.moveTo(-5, h * 0.93); c.lineTo(w + 5, h * 0.88); c.stroke();
      const a = arc(v, CUTS[0], CUTS[1]), left = a.i % 2 === 0, lift = Math.min(0.22, a.up * 0.7) * h, s = w * 0.42, y = h * 0.84; c.fillStyle = '#7b3f2c'; c.fillRect(w * 0.13, 0, w * 0.13, y - s * 0.55 - (left ? lift : 0)); c.fillRect(w * 0.55, 0, w * 0.13, y - s * 0.5 - (left ? 0 : lift));
      shade(c, w * 0.26, y, s * 0.6, left ? 0.2 : 0.4); shade(c, w * 0.7, y + h * 0.03, s * 0.6, left ? 0.4 : 0.2); shoe(c, w * 0.24, y - (left ? lift : 0), s, '#f4f0e6', '#d6402f'); shoe(c, w * 0.66, y + h * 0.03 - (left ? 0 : lift), s, '#f4f0e6', '#d6402f'); dust(c, left ? w * 0.7 : w * 0.26, y + h * 0.02, d, w * 1.3);
    } else if (v < CUTS[2]) {
      c.fillStyle = '#244c43'; c.fillRect(0, 0, w, h + 9); c.strokeStyle = '#e9e2cf'; c.lineWidth = w * 0.022; c.beginPath(); c.arc(w * 0.5, h * 0.5, w * 0.4, 0, 7); c.moveTo(0, h * 0.5); c.lineTo(w, h * 0.5); c.stroke(); c.fillStyle = '#b4562f'; c.beginPath(); c.arc(w * 0.5, h * 0.5, w * 0.17, 0, 7); c.fill();
      const a = arc(v, CUTS[1], CUTS[2]), s = a.i % 2 ? 1 : -1, x = w * (0.5 + s * 0.27 * Math.cos(Math.PI * a.u) * -1), y = h * (0.3 + 0.13 * a.i), k = 1 + 1.6 * Math.min(0.3, a.up), hand = (hx, hy) => { c.fillStyle = '#7a4a33'; c.beginPath(); c.arc(hx, hy, w * 0.1, 0, 7); c.fill(); c.lineWidth = w * 0.045; c.strokeStyle = '#7a4a33'; for (let q = -2; q <= 2; q++) { c.beginPath(); c.moveTo(hx, hy); c.lineTo(hx + q * w * 0.045, hy - w * 0.16); c.stroke(); } };
      hand(w * 0.16, y + h * 0.05); hand(w * 0.84, y + h * 0.05); shade(c, x + w * 0.04, y + h * 0.05 * k, w * 0.12, 0.4); ball(c, x, y, w * 0.12 * k, v * 5, 0); if (d < 0.18) { c.strokeStyle = `rgba(255,255,255,${0.9 - d * 5})`; c.lineWidth = w * 0.02; c.beginPath(); c.arc(x, y, w * (0.15 + d * 1.1), 0, 7); c.stroke(); }
    } else {
      court(c, w, h, ['#16203f', '#c2577a'], '#3a1f3a', [0.22, 0.56, 0.1, '#ffc9a0']); c.fillStyle = '#e9edf2'; c.fillRect(w * 0.2, h * 0.14, w * 0.6, h * 0.2); c.strokeStyle = '#d6402f'; c.lineWidth = w * 0.02; c.strokeRect(w * 0.38, h * 0.2, w * 0.24, h * 0.1); c.fillStyle = '#20263a'; c.fillRect(w * 0.47, h * 0.34, w * 0.06, h * 0.4);
      const first = HITS[13], rim = h * 0.345, before = v < first, u = before ? (v - CUTS[2]) / (first - CUTS[2]) : 0, a = before ? null : arc(v, first, LENGTH), fall = before ? 0 : a.i === 0 ? a.u ** 2 : 1, r = w * 0.085; const x = before ? w * (0.02 + 0.48 * u) : w * (0.5 + 0.05 * (v - first)), y = before ? h * (0.8 - 0.455 * u - 0.62 * u * (1 - u)) : a.i === 0 ? rim + (h * 0.8 - r - rim) * fall : h * 0.8 - r - a.up * h * 0.7;
      ball(c, x, y, r, v * 6, 0); const swing = !before && v - first < 0.5 ? Math.sin((v - first) * 22) * (0.5 - (v - first)) * w * 0.16 : 0; c.strokeStyle = '#f4f0e6'; c.lineWidth = w * 0.009; for (let k = 0; k <= 5; k++) { c.beginPath(); c.moveTo(w * (0.39 + 0.044 * k), rim); c.quadraticCurveTo(w * (0.42 + 0.032 * k) + swing, h * 0.4, w * (0.44 + 0.024 * k) + swing * 0.5, h * 0.45); c.stroke(); } c.strokeStyle = '#d6402f'; c.lineWidth = w * 0.025; c.beginPath(); c.moveTo(w * 0.38, rim); c.lineTo(w * 0.62, rim); c.stroke();
      if (v > HITS[14]) dust(c, x, h * 0.8, d, w); if (!before && v - first < 0.22) { c.strokeStyle = `rgba(255,236,210,${0.9 - (v - first) * 4})`; c.lineWidth = w * 0.018; for (let k = 0; k < 7; k++) { const q = -2.6 + k * 0.35, e = w * (0.16 + (v - first) * 0.6); c.beginPath(); c.moveTo(w * 0.5 + Math.cos(q) * e, rim + Math.sin(q) * e); c.lineTo(w * 0.5 + Math.cos(q) * (e + w * 0.08), rim + Math.sin(q) * (e + w * 0.08)); c.stroke(); } }
    }
    c.restore();
  }
  root.Clip = { LENGTH, CUTS, HITS, draw };
})(typeof window === 'undefined' ? globalThis : window);
