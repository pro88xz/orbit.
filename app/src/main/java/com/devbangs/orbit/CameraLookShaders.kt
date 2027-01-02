package com.devbangs.orbit

/** OpenGL ES 2 shaders for the live camera looks. Positions are a full-screen quad. */
internal object CameraLookShaders {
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
precision mediump float;
varying vec2 at;
uniform samplerExternalOES uPicture;
void main() {
  gl_FragColor = texture2D(uPicture, at);
}
"""

    const val COPY = """
precision mediump float;
varying vec2 at;
uniform sampler2D uPicture;
void main() {
  gl_FragColor = texture2D(uPicture, at);
}
"""

    const val WARM = """
precision mediump float;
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
precision mediump float;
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
precision mediump float;
varying vec2 at;
uniform sampler2D uPicture;
uniform vec2 uStep;
void main() {
  vec3 c = texture2D(uPicture, at).rgb * 0.227027;
  c += texture2D(uPicture, at + uStep * 1.384615).rgb * 0.316216;
  c += texture2D(uPicture, at - uStep * 1.384615).rgb * 0.316216;
  c += texture2D(uPicture, at + uStep * 3.230769).rgb * 0.070270;
  c += texture2D(uPicture, at - uStep * 3.230769).rgb * 0.070270;
  gl_FragColor = vec4(c, 1.0);
}
"""

    const val SMOOTH = """
precision mediump float;
varying vec2 at;
uniform sampler2D uPicture;
uniform sampler2D uSoft;
uniform vec2 uSize;
uniform vec4 uFace;
uniform float uHasFace;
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
  float mask = skin(src);
  if (uHasFace > 0.5) {
    vec2 d = (at - uFace.xy) / max(uFace.zw, vec2(0.001));
    float oval = 1.0 - smoothstep(0.82, 1.08, dot(d, d));
    mask *= oval;
  }
  float edge = abs(lum(src) - lum(texture2D(uPicture, at + vec2(1.0, 0.0) / uSize).rgb));
  mask *= 1.0 - smoothstep(0.04, 0.12, edge);
  gl_FragColor = vec4(mix(src, soft, mask * 0.42), 1.0);
}
"""

    const val PERSON = """
precision mediump float;
varying vec2 at;
uniform sampler2D uPicture;
uniform sampler2D uSoft;
uniform sampler2D uMask;
void main() {
  vec3 src = texture2D(uPicture, at).rgb;
  vec3 soft = texture2D(uSoft, at).rgb;
  float person = texture2D(uMask, at).r;
  person = smoothstep(0.35, 0.65, person);
  gl_FragColor = vec4(mix(soft, src, person), 1.0);
}
"""

    const val STICKER = """
precision mediump float;
varying vec2 at;
uniform sampler2D uPicture;
void main() {
  gl_FragColor = texture2D(uPicture, at);
}
"""
}
