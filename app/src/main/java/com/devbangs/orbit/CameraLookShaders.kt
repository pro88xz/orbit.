package com.devbangs.orbit

/** OpenGL ES 2 shaders for the live camera looks. Positions are a full-screen quad. */
internal object CameraLookShaders {
    /** Half-exact numbers can't point at every spot of a large picture, so the exact ones are used wherever the phone has them. */
    private const val EXACT = """#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif"""

    const val VERTEX = """
attribute vec4 aPosition;
attribute vec4 aTexCoord;
uniform mat4 uTexMatrix;
varying vec2 at;
void main() {
  gl_Position = aPosition;
  at = (uTexMatrix * aTexCoord).xy;
}
"""

    const val OES = """
#extension GL_OES_EGL_image_external : require
$EXACT
varying vec2 at;
uniform samplerExternalOES uPicture;
void main() {
  gl_FragColor = texture2D(uPicture, at);
}
"""

    const val COPY = """
$EXACT
varying vec2 at;
uniform sampler2D uPicture;
void main() {
  gl_FragColor = texture2D(uPicture, at);
}
"""

    const val WARM = """
$EXACT
varying vec2 at;
uniform sampler2D uPicture;
void main() {
  vec3 c = texture2D(uPicture, at).rgb;
  c = (c - 0.5) * 1.08 + 0.5;
  c.r = min(1.0, c.r * 1.08 + 0.03);
  c.g = min(1.0, c.g * 1.02 + 0.01);
  c.b = max(0.0, c.b * 0.90);
  gl_FragColor = vec4(c, 1.0);
}
"""

    const val MONO = """
$EXACT
varying vec2 at;
uniform sampler2D uPicture;
uniform float uTime;
float hash(vec2 p) { return fract(sin(dot(p, vec2(127.1, 311.7))) * 43758.5453); }
void main() {
  vec3 c = texture2D(uPicture, at).rgb;
  float y = dot(c, vec3(0.299, 0.587, 0.114));
  y = clamp((y - 0.5) * 1.12 + 0.5, 0.0, 1.0);
  y += (hash(at * 420.0 + uTime) - 0.5) * 0.045;
  gl_FragColor = vec4(vec3(y), 1.0);
}
"""

    const val BLUR = """
$EXACT
varying vec2 at;
uniform sampler2D uPicture;
uniform vec2 uStep;
void main() {
  vec4 c = texture2D(uPicture, at) * 0.227027;
  c += texture2D(uPicture, at + uStep * 1.384615) * 0.316216;
  c += texture2D(uPicture, at - uStep * 1.384615) * 0.316216;
  c += texture2D(uPicture, at + uStep * 3.230769) * 0.070270;
  c += texture2D(uPicture, at - uStep * 3.230769) * 0.070270;
  gl_FragColor = c;
}
"""

    const val SMOOTH = """
$EXACT
varying vec2 at;
uniform sampler2D uPicture;
uniform sampler2D uSoft;
uniform vec2 uSize;
uniform vec2 uMiddle;
uniform vec2 uRight;
uniform vec2 uReach;
float lum(vec3 c) { return dot(c, vec3(0.299, 0.587, 0.114)); }
float skin(vec3 c) {
  float y = lum(c);
  float cb = 0.564 * (c.b - y) + 0.5;
  float cr = 0.713 * (c.r - y) + 0.5;
  float inY = smoothstep(0.16, 0.24, y) * (1.0 - smoothstep(0.86, 0.94, y));
  float inCb = smoothstep(0.30, 0.36, cb) * (1.0 - smoothstep(0.50, 0.56, cb));
  float inCr = smoothstep(0.50, 0.54, cr) * (1.0 - smoothstep(0.68, 0.74, cr));
  return inY * inCb * inCr;
}
void main() {
  vec3 src = texture2D(uPicture, at).rgb;
  vec3 soft = texture2D(uSoft, at).rgb;
  // In real pixels, along the face and across it, so a tilted head keeps its shape.
  vec2 d = at * uSize - uMiddle;
  d = vec2(dot(d, uRight), dot(d, vec2(-uRight.y, uRight.x))) / uReach;
  float mask = skin(src) * (1.0 - smoothstep(0.82, 1.08, dot(d, d)));
  float edge = abs(lum(src) - lum(texture2D(uPicture, at + vec2(1.0, 0.0) / uSize).rgb));
  mask *= 1.0 - smoothstep(0.04, 0.12, edge);
  gl_FragColor = vec4(mix(src, soft, mask * 0.42), 1.0);
}
"""

    /** The room with the person cut out. How much of the room is left in a spot is kept beside its colour. */
    const val CUT = """
$EXACT
varying vec2 at;
uniform sampler2D uPicture;
uniform sampler2D uMask;
void main() {
  float room = 1.0 - smoothstep(0.25, 0.60, texture2D(uMask, at).r);
  gl_FragColor = vec4(texture2D(uPicture, at).rgb * room, room);
}
"""

    const val PERSON = """
$EXACT
varying vec2 at;
uniform sampler2D uPicture;
uniform sampler2D uSoft;
uniform sampler2D uMask;
void main() {
  vec3 src = texture2D(uPicture, at).rgb;
  vec4 room = texture2D(uSoft, at);
  vec3 soft = room.a > 0.02 ? room.rgb / room.a : src;
  float person = smoothstep(0.35, 0.65, texture2D(uMask, at).r);
  gl_FragColor = vec4(mix(soft, src, person), 1.0);
}
"""

    const val STICKER = """
$EXACT
varying vec2 at;
uniform sampler2D uPicture;
void main() {
  gl_FragColor = texture2D(uPicture, at);
}
"""
}
