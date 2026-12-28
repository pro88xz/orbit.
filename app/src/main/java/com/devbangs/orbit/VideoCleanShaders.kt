package com.devbangs.orbit

/**
 * The steps that take the grain out of a dim video, run on the phone's graphics chip. Each frame is laid over the
 * cleaned frame before it, part by part, because a hand moves the whole picture a little every time. What matches is
 * averaged, which removes grain and keeps detail. What doesn't match has moved, and is taken from the new frame only.
 *
 * Written for OpenGL ES 2, which every phone Orbit runs on has. Positions are in pixels of the full picture. A move
 * is stored as a colour: whole and part pixels, across and down.
 */
internal object VideoCleanShaders {
    const val VERTEX = """
attribute vec4 aFramePosition;
varying vec2 at;
void main() {
  gl_Position = aFramePosition;
  at = aFramePosition.xy * 0.5 + 0.5;
}
"""

    private const val HEAD = """
precision highp float;
varying vec2 at;
uniform vec2 uSize;
float lum(vec3 c) { return dot(c, vec3(0.299, 0.587, 0.114)); }
vec2 move(vec4 c) { return floor(c.rg * 255.0 + 0.5) - 128.0 + (floor(c.ba * 255.0 + 0.5) - 128.0) / 100.0; }
vec4 store(vec2 m) { m = clamp(m, -120.0, 120.0); vec2 whole = floor(m + 0.5); return vec4((whole + 128.0) / 255.0, ((m - whole) * 100.0 + 128.0) / 255.0); }
"""

    /** A smaller grey copy, each pixel the average of [uStep] by [uStep] below it. */
    const val SHRINK = HEAD + """
uniform sampler2D uPicture;
uniform float uStep;
void main() {
  float sum = 0.0;
  for (int y = 0; y < 4; y++) for (int x = 0; x < 4; x++)
    sum += lum(texture2D(uPicture, at + (vec2(float(x), float(y)) - 1.5) * uStep * 0.25 / uSize).rgb);
  gl_FragColor = vec4(vec3(sum / 16.0), 1.0);
}
"""

    /** The big movement, for parts 64 pixels wide, up to 96 pixels either way. */
    const val FIND = HEAD + """
uniform sampler2D uNow;
uniform sampler2D uBefore;
void main() {
  float least = 1e9; vec2 best = vec2(0.0);
  for (int my = -6; my <= 6; my++) for (int mx = -6; mx <= 6; mx++) {
    vec2 m = vec2(float(mx), float(my)) * 16.0;
    float sum = 0.0;
    for (int y = -3; y <= 3; y++) for (int x = -3; x <= 3; x++) {
      vec2 p = at + vec2(float(x), float(y)) * 16.0 / uSize;
      sum += abs(texture2D(uNow, p).r - texture2D(uBefore, p + m / uSize).r);
    }
    // Plain walls match anywhere. The smaller move wins unless the other is clearly better.
    sum += 0.02 * length(m) / 16.0;
    if (sum < least) { least = sum; best = m; }
  }
  gl_FragColor = store(best);
}
"""

    /** Settles the movement for parts 16 pixels wide. Used twice: in steps of 4 pixels on the small copies, then of 1 on the full ones. */
    const val SETTLE = HEAD + """
uniform sampler2D uNow;
uniform sampler2D uBefore;
uniform sampler2D uMoves;
uniform vec2 uGrid;
uniform float uStep;
uniform float uSpread;
float cost(vec2 m) {
  float sum = 0.0;
  for (int y = 0; y < 8; y++) for (int x = 0; x < 8; x++) {
    vec2 p = at + (vec2(float(x), float(y)) - 3.5) * uSpread / uSize;
    sum += abs(lum(texture2D(uNow, p).rgb) - lum(texture2D(uBefore, p + m / uSize).rgb));
  }
  return sum;
}
void main() {
  vec2 mid = (floor(at * uGrid) + 0.5) / uGrid;
  vec2 start = move(texture2D(uMoves, mid));
  float least = cost(start);
  // The parts next door may have found something better.
  for (int i = 0; i < 4; i++) {
    vec2 o = i == 0 ? vec2(1.0, 0.0) : i == 1 ? vec2(-1.0, 0.0) : i == 2 ? vec2(0.0, 1.0) : vec2(0.0, -1.0);
    vec2 m = move(texture2D(uMoves, mid + o / uGrid));
    float c = cost(m) * 1.04;
    if (c < least) { least = c; start = m; }
  }
  vec2 best = start;
  // Grain alone makes some moves look a little better. Only a real improvement counts.
  least *= 0.92;
  for (int my = -2; my <= 2; my++) for (int mx = -2; mx <= 2; mx++) {
    if (mx == 0 && my == 0) continue;
    vec2 m = start + vec2(float(mx), float(my)) * uStep;
    float c = cost(m);
    if (c < least) { least = c; best = m; }
  }
  gl_FragColor = store(best);
}
"""

    /** Averages the new frame with the cleaned one before it. The last number of each pixel is how many frames are in it, in eighths. */
    const val BLEND = HEAD + """
uniform sampler2D uNow;
uniform sampler2D uBefore;
uniform sampler2D uMoves;
uniform vec2 uGrid;
uniform float uGrain;
uniform float uFirst;
uniform float uSeed;
float dither(vec2 p) { return fract(sin(dot(p + uSeed, vec2(12.9898, 78.233))) * 43758.5453) - 0.5; }
void main() {
  vec2 px = 1.0 / uSize;
  vec3 c = texture2D(uNow, at).rgb;
  if (uFirst > 0.5) { gl_FragColor = vec4(c, 0.125); return; }
  // Slides smoothly from one part's move to the next.
  vec2 g = at * uGrid - 0.5; vec2 f = fract(g); vec2 k = (floor(g) + 0.5) / uGrid;
  vec2 m = mix(mix(move(texture2D(uMoves, k)), move(texture2D(uMoves, k + vec2(1.0, 0.0) / uGrid)), f.x),
               mix(move(texture2D(uMoves, k + vec2(0.0, 1.0) / uGrid)), move(texture2D(uMoves, k + 1.0 / uGrid)), f.x), f.y);
  vec2 from = at + m * px;
  vec4 b = texture2D(uBefore, from);
  vec3 d = vec3(0.0); vec3 low = c; vec3 high = c;
  for (int y = -1; y <= 1; y++) for (int x = -1; x <= 1; x++) {
    vec2 o = vec2(float(x), float(y)) * px * 1.5;
    vec3 n = texture2D(uNow, at + o).rgb;
    d += n - texture2D(uBefore, from + o).rgb;
    low = min(low, n); high = max(high, n);
  }
  d /= 9.0;
  float apart = max(abs(lum(d)), 0.6 * max(abs(d.r - d.b), abs(d.g - lum(d))));
  float same = 1.0 - smoothstep(0.9 * uGrain, 2.2 * uGrain, apart);
  if (from.x < 0.0 || from.y < 0.0 || from.x > 1.0 || from.y > 1.0) same = 0.0;
  // Nothing from before may be brighter or darker than what is round it now.
  vec3 kept = clamp(b.rgb, low - uGrain * 0.5, high + uGrain * 0.5);
  // How many frames are behind this pixel decides how much each new one counts. Eight is as far back as it goes.
  float behind = floor(b.a * 8.0 + 0.5) * same;
  float w = min(behind / (behind + 1.0), 0.86);
  gl_FragColor = vec4(mix(c, kept, w) + dither(gl_FragCoord.xy) / 255.0, min(behind + 1.0, 8.0) / 8.0);
}
"""

    /** What moved has had no averaging, so it is smoothed lightly by itself. Everything else gets a little crisper. */
    const val FINISH = HEAD + """
uniform sampler2D uClean;
uniform float uGrain;
void main() {
  vec2 px = 1.0 / uSize;
  vec4 c = texture2D(uClean, at);
  float todo = 1.0 - smoothstep(0.2, 0.6, c.a);
  float reach = uGrain * mix(0.5, 2.2, todo);
  vec3 sum = c.rgb; float total = 1.0; vec3 round = vec3(0.0);
  for (int y = -2; y <= 2; y++) for (int x = -2; x <= 2; x++) {
    if (x == 0 && y == 0) continue;
    vec2 o = vec2(float(x), float(y));
    vec3 n = texture2D(uClean, at + o * px).rgb;
    float far = dot(o, o);
    vec3 e = n - c.rgb;
    float w = exp(-far / 4.0) * max(0.0, 1.0 - dot(e, e) / (3.0 * reach * reach));
    sum += n * w; total += w;
    if (far < 2.5) round += n / 8.0;
  }
  vec3 smoothed = sum / total;
  vec3 edge = c.rgb - round;
  float real = smoothstep(0.4 * uGrain, 1.4 * uGrain, abs(lum(edge)));
  vec3 crisp = clamp(edge * 0.6 * real * (1.0 - todo), -0.06, 0.06);
  gl_FragColor = vec4(clamp(mix(c.rgb, smoothed, mix(0.6, 1.0, todo)) + crisp, 0.0, 1.0), 1.0);
}
"""
}
