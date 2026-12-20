'use strict';
// WebGL2 renderer.

// ---- 4x4 matrices (column-major) ------------------------------------------
const M4 = {
  mul(a, b) {
    const o = new Float32Array(16);
    for (let j = 0; j < 4; j++) for (let i = 0; i < 4; i++) {
      o[i + j * 4] = a[i] * b[j * 4] + a[i + 4] * b[j * 4 + 1] + a[i + 8] * b[j * 4 + 2] + a[i + 12] * b[j * 4 + 3];
    }
    return o;
  },
  persp(fovy, aspect, n, f) {
    const t = 1 / Math.tan(fovy / 2), o = new Float32Array(16);
    o[0] = t / aspect; o[5] = t; o[10] = (f + n) / (n - f); o[11] = -1; o[14] = 2 * f * n / (n - f);
    return o;
  },
  ortho(l, r, b, t, n, f) {
    const o = new Float32Array(16), lr = 1 / (l - r), bt = 1 / (b - t), nf = 1 / (n - f);
    o[0] = -2 * lr; o[5] = -2 * bt; o[10] = 2 * nf; o[12] = (l + r) * lr; o[13] = (t + b) * bt; o[14] = (f + n) * nf; o[15] = 1;
    return o;
  },
  lookAt(e, c, up) {
    let z0 = e[0] - c[0], z1 = e[1] - c[1], z2 = e[2] - c[2];
    let l = Math.hypot(z0, z1, z2); z0 /= l; z1 /= l; z2 /= l;
    let x0 = up[1] * z2 - up[2] * z1, x1 = up[2] * z0 - up[0] * z2, x2 = up[0] * z1 - up[1] * z0;
    l = Math.hypot(x0, x1, x2) || 1; x0 /= l; x1 /= l; x2 /= l;
    const y0 = z1 * x2 - z2 * x1, y1 = z2 * x0 - z0 * x2, y2 = z0 * x1 - z1 * x0;
    return new Float32Array([x0, y0, z0, 0, x1, y1, z1, 0, x2, y2, z2, 0,
      -(x0 * e[0] + x1 * e[1] + x2 * e[2]), -(y0 * e[0] + y1 * e[1] + y2 * e[2]), -(z0 * e[0] + z1 * e[1] + z2 * e[2]), 1]);
  },
  invert(a) {
    const o = new Float32Array(16);
    const a00 = a[0], a01 = a[1], a02 = a[2], a03 = a[3], a10 = a[4], a11 = a[5], a12 = a[6], a13 = a[7];
    const a20 = a[8], a21 = a[9], a22 = a[10], a23 = a[11], a30 = a[12], a31 = a[13], a32 = a[14], a33 = a[15];
    const b00 = a00 * a11 - a01 * a10, b01 = a00 * a12 - a02 * a10, b02 = a00 * a13 - a03 * a10, b03 = a01 * a12 - a02 * a11;
    const b04 = a01 * a13 - a03 * a11, b05 = a02 * a13 - a03 * a12, b06 = a20 * a31 - a21 * a30, b07 = a20 * a32 - a22 * a30;
    const b08 = a20 * a33 - a23 * a30, b09 = a21 * a32 - a22 * a31, b10 = a21 * a33 - a23 * a31, b11 = a22 * a33 - a23 * a32;
    let det = b00 * b11 - b01 * b10 + b02 * b09 + b03 * b08 - b04 * b07 + b05 * b06;
    if (!det) return o;
    det = 1 / det;
    o[0] = (a11 * b11 - a12 * b10 + a13 * b09) * det; o[1] = (a02 * b10 - a01 * b11 - a03 * b09) * det;
    o[2] = (a31 * b05 - a32 * b04 + a33 * b03) * det; o[3] = (a22 * b04 - a21 * b05 - a23 * b03) * det;
    o[4] = (a12 * b08 - a10 * b11 - a13 * b07) * det; o[5] = (a00 * b11 - a02 * b08 + a03 * b07) * det;
    o[6] = (a32 * b02 - a30 * b05 - a33 * b01) * det; o[7] = (a20 * b05 - a22 * b02 + a23 * b01) * det;
    o[8] = (a10 * b10 - a11 * b08 + a13 * b06) * det; o[9] = (a01 * b08 - a00 * b10 - a03 * b06) * det;
    o[10] = (a30 * b04 - a31 * b02 + a33 * b00) * det; o[11] = (a21 * b02 - a20 * b04 - a23 * b00) * det;
    o[12] = (a11 * b07 - a10 * b09 - a12 * b06) * det; o[13] = (a00 * b09 - a01 * b07 + a02 * b06) * det;
    o[14] = (a31 * b01 - a30 * b03 - a32 * b00) * det; o[15] = (a20 * b03 - a21 * b01 + a22 * b00) * det;
    return o;
  },
  point(m, p) {
    const x = p[0], y = p[1], z = p[2];
    return [m[0] * x + m[4] * y + m[8] * z + m[12], m[1] * x + m[5] * y + m[9] * z + m[13], m[2] * x + m[6] * y + m[10] * z + m[14]];
  },
  ident() { const o = new Float32Array(16); o[0] = o[5] = o[10] = o[15] = 1; return o; },
};

// ---- shaders ----------------------------------------------------------------
const GLSL_HEAD = `#version 300 es
precision highp float; precision highp int; precision highp sampler2DArray; precision highp sampler2DShadow;
`;
const GLSL_SKY = `
uniform vec3 u_sunDir, u_lightDir, u_sunCol, u_zenith, u_horizon, u_glow, u_ambient;
uniform float u_time, u_night, u_exposure;
vec3 skyGradient(vec3 d) {
  float h = clamp(d.y, -1.0, 1.0);
  vec3 c = mix(u_horizon, u_zenith, pow(clamp(h, 0.0, 1.0), 0.55));
  c = mix(c, u_horizon * 0.55 + u_zenith * 0.1, clamp(-h * 3.0, 0.0, 1.0));
  float s = max(dot(d, u_sunDir), 0.0);
  c += u_glow * (pow(s, 5.0) * 0.45 + pow(s, 40.0) * 0.7) * (1.0 - clamp(h, 0.0, 1.0) * 0.6);
  return c;
}
vec3 tonemap(vec3 c) {
  c *= u_exposure;
  c = (c * (2.51 * c + 0.03)) / (c * (2.43 * c + 0.59) + 0.14);
  return pow(clamp(c, 0.0, 1.0), vec3(1.0 / 2.2));
}
`;
const GLSL_WIND = `
uniform float u_wind;
vec3 windMove(vec3 wp, int kind, vec2 uv, int face) {
  if (u_wind > 0.5) {
    float ph = dot(wp.xz, vec2(0.61, 0.79));
    if (kind == 1) {
      wp.x += sin(u_time * 1.6 + ph) * 0.03; wp.z += cos(u_time * 1.3 + ph * 1.3) * 0.03;
      wp.y += sin(u_time * 2.1 + ph * 0.7) * 0.015;
    } else if (kind == 2 && uv.y < 0.5) {
      float w = sin(u_time * 1.8 + ph) + 0.4 * sin(u_time * 3.7 + ph * 2.0);
      wp.x += w * 0.07; wp.z += w * 0.05;
    }
  }
  if (kind == 3 && face == 2) wp.y += (sin(u_time * 1.1 + wp.x * 0.8 + wp.z * 0.5) + sin(u_time * 1.7 - wp.x * 0.4 + wp.z * 1.1)) * 0.02 - 0.04;
  return wp;
}
`;
const CHUNK_VS = GLSL_HEAD + `
layout(location=0) in uvec4 a_pos;
layout(location=1) in uvec4 a_info;
layout(location=2) in vec4 a_light;
uniform mat4 u_vp, u_model, u_shadowVP;
uniform vec3 u_offset, u_lightOverride;
uniform float u_time;
out vec3 v_world, v_uv, v_light, v_shadow;
out float v_tint;
flat out int v_face, v_kind;
const vec3 FN[6] = vec3[6](vec3(1,0,0), vec3(-1,0,0), vec3(0,1,0), vec3(0,-1,0), vec3(0,0,1), vec3(0,0,-1));
` + GLSL_WIND + `
void main() {
  int fl = int(a_info.w), face = fl & 7, kind = fl >> 3;
  vec2 uv = vec2(a_info.xy) / 255.0;
  vec3 wp = (u_model * vec4((vec3(a_pos.xyz) - vec3(64.0, 0.0, 64.0)) / 16.0 + u_offset, 1.0)).xyz;
  wp = windMove(wp, kind, uv, face);
  vec3 n = (kind == 2 || kind == 5) ? vec3(0, 1, 0) : mat3(u_model) * FN[face];
  v_shadow = (u_shadowVP * vec4(wp + n * 0.06, 1.0)).xyz * 0.5 + 0.5;
  v_world = wp;
  v_uv = vec3(uv, float(a_pos.w));
  v_light = u_lightOverride.x > 0.5 ? vec3(a_light.x, u_lightOverride.yz) : a_light.xyz;
  v_tint = a_info.z > 0u ? float(a_info.z - 1u) / 254.0 : -1.0;
  v_face = face; v_kind = kind;
  gl_Position = u_vp * vec4(wp, 1.0);
}`;
const CHUNK_FS = GLSL_HEAD + GLSL_SKY + `
uniform sampler2DArray u_tex, u_nrm;
uniform sampler2DShadow u_shadow;
uniform mat4 u_model;
uniform vec3 u_camPos, u_fogCol;
uniform float u_fogDensity, u_fogEnd, u_shadowOn, u_underwater, u_flicker, u_texel;
in vec3 v_world, v_uv, v_light, v_shadow;
in float v_tint;
flat in int v_face, v_kind;
out vec4 o;
const vec3 FN[6] = vec3[6](vec3(1,0,0), vec3(-1,0,0), vec3(0,1,0), vec3(0,-1,0), vec3(0,0,1), vec3(0,0,-1));
const vec3 FT[6] = vec3[6](vec3(0,0,-1), vec3(0,0,1), vec3(1,0,0), vec3(1,0,0), vec3(1,0,0), vec3(-1,0,0));
const vec3 FB[6] = vec3[6](vec3(0,-1,0), vec3(0,-1,0), vec3(0,0,1), vec3(0,0,-1), vec3(0,-1,0), vec3(0,-1,0));
float shadowAt(vec3 sp) {
  if (u_shadowOn < 0.5) return 1.0;
  if (sp.x < 0.0 || sp.x > 1.0 || sp.y < 0.0 || sp.y > 1.0 || sp.z > 1.0) return 1.0;
  float t = u_texel * 0.75, z = sp.z - 0.0003;
  float s = texture(u_shadow, vec3(sp.xy + vec2(-t, -t), z)) + texture(u_shadow, vec3(sp.xy + vec2(t, -t), z))
          + texture(u_shadow, vec3(sp.xy + vec2(-t, t), z)) + texture(u_shadow, vec3(sp.xy + vec2(t, t), z));
  return s * 0.25;
}
void main() {
  vec4 tex = texture(u_tex, v_uv);
  bool cut = v_kind == 1 || v_kind == 2 || v_kind == 5;
  if (cut && tex.a < 0.45) discard;
  vec3 alb = tex.rgb;
  if (v_tint >= 0.0) {
    float green = clamp((alb.g - alb.r) * 8.0, 0.0, 1.0);
    alb = mix(alb, alb * vec3(1.55, 1.08, 0.55), v_tint * green * 0.75);
    alb = mix(alb, alb * vec3(0.85, 1.06, 0.92), (1.0 - v_tint) * green * 0.5);
  }
  mat3 rot = mat3(u_model);
  vec3 N = (v_kind == 2 || v_kind == 5) ? vec3(0, 1, 0) : rot * FN[v_face];
  if (v_kind == 0 || v_kind == 1) {
    vec3 nm = texture(u_nrm, v_uv).xyz * 2.0 - 1.0;
    N = normalize(rot * (FT[v_face] * nm.x + FB[v_face] * nm.y + FN[v_face] * nm.z));
  }
  float ao = v_light.x, sky = v_light.y, blk = v_light.z;
  float aoF = mix(0.32, 1.0, ao);
  float skyF = sky * sky;
  float ndl = dot(N, u_lightDir);
  if (v_kind == 1 || v_kind == 2) ndl = abs(ndl) * 0.55 + 0.3;
  ndl = max(ndl, 0.0);
  float sh = shadowAt(v_shadow) * smoothstep(0.45, 0.8, sky);
  vec3 direct = u_sunCol * ndl * sh;
  vec3 amb = u_ambient * mix(0.5, 1.0, 0.5 + 0.5 * N.y) * skyF * aoF;
  vec3 torch = vec3(1.0, 0.58, 0.28) * pow(blk, 2.2) * 1.8 * u_flicker * aoF;
  vec3 col = alb * (direct * mix(0.75, 1.0, aoF) + amb + torch + vec3(0.006) * aoF);
  float alpha = 1.0;
  vec3 V = normalize(u_camPos - v_world);
  if (v_kind == 5) col = alb * (0.6 + 5.0 * smoothstep(0.5, 0.9, dot(alb, vec3(0.333))));
  if (v_kind == 4) {
    float fres = 0.04 + 0.96 * pow(1.0 - abs(dot(N, V)), 5.0);
    col = mix(col, skyGradient(reflect(-V, N)) * (0.3 + 0.7 * sky), fres * 0.7);
    col += u_sunCol * pow(max(dot(reflect(-V, N), u_lightDir), 0.0), 300.0) * 4.0 * sh;
    alpha = clamp(tex.a + fres * 0.5, 0.0, 1.0);
  }
  if (v_kind == 3) {
    vec3 n = FN[v_face];
    if (v_face == 2) {
      vec2 p = v_world.xz; float t = u_time; vec2 g = vec2(0.0);
      g += vec2(0.8, 0.6) * cos(dot(p, vec2(0.8, 0.6)) * 1.3 + t * 1.6) * 0.07;
      g += vec2(-0.5, 0.85) * cos(dot(p, vec2(-0.5, 0.85)) * 2.3 + t * 2.1) * 0.05;
      g += vec2(0.3, -0.95) * cos(dot(p, vec2(0.3, -0.95)) * 4.1 + t * 2.9) * 0.03;
      g += vec2(-0.9, -0.3) * cos(dot(p, vec2(-0.9, -0.3)) * 7.3 + t * 3.7) * 0.02;
      g += vec2(0.2, 0.98) * cos(dot(p, vec2(0.2, 0.98)) * 11.0 + t * 4.3) * 0.012;
      n = normalize(vec3(-g.x, 1.0, -g.y));
    }
    float side = dot(n, V) < 0.0 ? -1.0 : 1.0;
    n *= side;
    float cosT = max(dot(n, V), 0.0);
    float fres = 0.02 + 0.98 * pow(1.0 - cosT, 5.0);
    vec3 R = reflect(-V, n);
    vec3 refl = skyGradient(R) * (0.25 + 0.75 * sky);
    vec3 body = vec3(0.02, 0.075, 0.09) * (u_ambient * skyF * 1.6 + u_sunCol * 0.2 * sh + torch * 0.5 + 0.004);
    float spec = pow(max(dot(R, u_lightDir), 0.0), 260.0) * 7.0 * sh;
    if (side > 0.0) { col = mix(body, refl, fres) + u_sunCol * spec; alpha = mix(0.62, 1.0, fres); }
    else { col = mix(body * 2.0, refl * 0.4, 0.3); alpha = 0.55; }
  }
  float d = length(v_world - u_camPos);
  float f = 1.0 - exp(-pow(d * u_fogDensity, 2.0));
  f = max(f, smoothstep(u_fogEnd * 0.72, u_fogEnd, length((v_world - u_camPos).xz)));
  vec3 fc = u_underwater > 0.5 ? u_fogCol : skyGradient(-V);
  col = mix(col, fc, clamp(f, 0.0, 1.0));
  o = vec4(tonemap(col), alpha);
}`;
const SHADOW_VS = GLSL_HEAD + `
layout(location=0) in uvec4 a_pos;
layout(location=1) in uvec4 a_info;
uniform mat4 u_shadowVP, u_model;
uniform vec3 u_offset;
uniform float u_time;
out vec3 v_uv;
flat out int v_kind;
` + GLSL_WIND + `
void main() {
  int fl = int(a_info.w), face = fl & 7, kind = fl >> 3;
  vec2 uv = vec2(a_info.xy) / 255.0;
  vec3 wp = windMove((u_model * vec4((vec3(a_pos.xyz) - vec3(64.0, 0.0, 64.0)) / 16.0 + u_offset, 1.0)).xyz, kind, uv, face);
  v_uv = vec3(uv, float(a_pos.w)); v_kind = kind;
  gl_Position = u_shadowVP * vec4(wp, 1.0);
}`;
const SHADOW_FS = GLSL_HEAD + `
uniform sampler2DArray u_tex;
in vec3 v_uv;
flat in int v_kind;
out vec4 o;
void main() {
  if ((v_kind == 1 || v_kind == 2 || v_kind == 5) && texture(u_tex, v_uv).a < 0.45) discard;
  o = vec4(1.0);
}`;
const SKY_VS = GLSL_HEAD + `
out vec2 v_ndc;
void main() { vec2 p = vec2(gl_VertexID == 1 ? 3.0 : -1.0, gl_VertexID == 2 ? 3.0 : -1.0); v_ndc = p; gl_Position = vec4(p, 0.9999, 1.0); }`;
const SKY_FS = GLSL_HEAD + GLSL_SKY + `
uniform mat4 u_invVP;
uniform vec3 u_camPos, u_fogCol, u_sunDisk;
uniform float u_underwater, u_clouds;
in vec2 v_ndc;
out vec4 o;
float h2(vec2 p) { return fract(sin(dot(p, vec2(127.1, 311.7))) * 43758.5453); }
float h3(vec3 p) { return fract(sin(dot(p, vec3(127.1, 311.7, 74.7))) * 43758.5453); }
float vn(vec2 p) { vec2 i = floor(p), f = fract(p); f = f * f * (3.0 - 2.0 * f);
  return mix(mix(h2(i), h2(i + vec2(1, 0)), f.x), mix(h2(i + vec2(0, 1)), h2(i + vec2(1, 1)), f.x), f.y); }
float fbm(vec2 p) { float s = 0.0, a = 0.5; for (int i = 0; i < 5; i++) { s += a * vn(p); p = p * 2.03 + vec2(1.7, 9.2); a *= 0.5; } return s; }
void main() {
  if (u_underwater > 0.5) { o = vec4(tonemap(u_fogCol), 1.0); return; }
  vec4 p = u_invVP * vec4(v_ndc, 1.0, 1.0);
  vec3 d = normalize(p.xyz / p.w);
  vec3 c = skyGradient(d);
  float s = dot(d, u_sunDir);
  c += u_sunDisk * smoothstep(0.99935, 0.99965, s) * step(-0.02, d.y);
  float m = dot(d, -u_sunDir);
  c += vec3(0.75, 0.8, 0.95) * smoothstep(0.9993, 0.9996, m) * u_night * 0.6 * step(0.0, d.y);
  if (u_night > 0.01 && d.y > 0.0) {
    vec3 q = d * 160.0, id = floor(q);
    float h = h3(id);
    if (h > 0.9975) {
      float st = smoothstep(0.32, 0.0, length(fract(q) - 0.5));
      c += vec3(0.9, 0.93, 1.0) * st * u_night * (0.55 + 0.45 * sin(u_time * 2.0 + h * 400.0)) * 0.6 * smoothstep(0.0, 0.25, d.y);
    }
  }
  if (u_clouds > 0.5 && d.y > 0.0) {
    float t = (210.0 - u_camPos.y) / max(d.y, 0.02);
    vec2 cp = u_camPos.xz + d.xz * t;
    vec2 wind = vec2(u_time * 2.5, u_time * 0.9);
    float n = fbm((cp + wind) * 0.0025);
    float cov = smoothstep(0.5, 0.78, n);
    float n2 = fbm((cp + wind + u_sunDir.xz * 40.0) * 0.0025);
    float lit = clamp(0.55 + (n - n2) * 4.0, 0.25, 1.0);
    vec3 cc = (u_ambient * 1.3 + u_sunCol * 0.42 * lit) + u_glow * pow(max(s, 0.0), 6.0) * 0.6 * (1.0 - cov);
    float fade = smoothstep(0.0, 0.15, d.y) * exp(-t * 0.00012);
    c = mix(c, cc, cov * fade * 0.95);
  }
  o = vec4(tonemap(c), 1.0);
}`;
const PART_VS = GLSL_HEAD + `
layout(location=0) in vec4 a_p;
layout(location=1) in vec3 a_c;
uniform mat4 u_vp;
uniform float u_ph;
out vec3 v_c;
void main() { gl_Position = u_vp * vec4(a_p.xyz, 1.0); gl_PointSize = max(1.0, a_p.w * u_ph / gl_Position.w); v_c = a_c; }`;
const PART_FS = GLSL_HEAD + GLSL_SKY + `
in vec3 v_c;
out vec4 o;
void main() { o = vec4(tonemap(v_c), 1.0); }`;
const LINE_VS = GLSL_HEAD + `
layout(location=0) in vec3 a_p;
uniform mat4 u_vp;
uniform vec3 u_off;
uniform float u_scale;
out vec3 v_p;
void main() { v_p = a_p; gl_Position = u_vp * vec4(u_off + 0.5 + (a_p - 0.5) * u_scale, 1.0); }`;
const LINE_FS = GLSL_HEAD + `
uniform vec4 u_col;
uniform float u_progress;
uniform int u_mode;
in vec3 v_p;
out vec4 o;
vec2 h22(vec2 p) { return fract(sin(vec2(dot(p, vec2(127.1, 311.7)), dot(p, vec2(269.5, 183.3)))) * 43758.5453); }
void main() {
  if (u_mode == 0) { o = u_col; return; }
  vec3 a = abs(v_p - 0.5);
  vec2 uv = (a.x > a.y && a.x > a.z) ? v_p.yz : (a.y > a.z ? v_p.xz : v_p.xy);
  vec2 g = uv * 4.0, i = floor(g), f = fract(g);
  float d1 = 9.0, d2 = 9.0; vec2 best = vec2(0.0);
  for (int y = -1; y <= 1; y++) for (int x = -1; x <= 1; x++) {
    vec2 c = vec2(x, y), r = h22(i + c), q = c + r - f; float d = dot(q, q);
    if (d < d1) { d2 = d1; d1 = d; best = i + c; } else if (d < d2) d2 = d;
  }
  float edge = sqrt(d2) - sqrt(d1);
  float reach = length(uv - 0.5) * 1.5 + h22(best).x * 0.5;
  if (edge > 0.07 || reach > u_progress * 1.6) discard;
  o = vec4(0.0, 0.0, 0.0, 0.6);
}`;

const MOB_VS = GLSL_HEAD + `
layout(location=0) in vec3 a_pos;
layout(location=1) in vec3 a_nrm;
layout(location=2) in vec4 i_m0;
layout(location=3) in vec4 i_m1;
layout(location=4) in vec4 i_m2;
layout(location=5) in vec4 i_m3;
layout(location=6) in vec3 i_c0;
layout(location=7) in vec3 i_c1;
layout(location=8) in vec4 i_light;
uniform mat4 u_vp, u_shadowVP;
out vec3 v_world, v_n, v_col, v_shadow, v_lp;
out vec4 v_light;
void main() {
  mat4 M = mat4(i_m0, i_m1, i_m2, i_m3);
  vec4 wp = M * vec4(a_pos, 1.0);
  vec3 n = normalize(mat3(M) * a_nrm);
  vec3 size = vec3(length(i_m0.xyz), length(i_m1.xyz), length(i_m2.xyz));
  v_world = wp.xyz; v_n = n;
  v_lp = a_pos * size;
  float g = a_pos.y + 0.5;
  v_col = a_nrm.y > 0.5 ? i_c0 : a_nrm.y < -0.5 ? i_c1 : mix(i_c1, i_c0, smoothstep(0.08, 0.4, g));
  v_light = i_light;
  v_shadow = (u_shadowVP * vec4(wp.xyz + n * 0.04, 1.0)).xyz * 0.5 + 0.5;
  gl_Position = u_vp * wp;
}`;
const MOB_FS = GLSL_HEAD + GLSL_SKY + `
uniform sampler2DShadow u_shadow;
uniform vec3 u_camPos, u_fogCol;
uniform float u_fogDensity, u_fogEnd, u_shadowOn, u_underwater, u_flicker, u_texel, u_hand;
in vec3 v_world, v_n, v_col, v_shadow, v_lp;
in vec4 v_light;
out vec4 o;
float h3(vec3 p) { return fract(sin(dot(p, vec3(127.1, 311.7, 74.7))) * 43758.5453); }
float vn(vec3 p) {
  vec3 i = floor(p), f = fract(p); f = f * f * (3.0 - 2.0 * f);
  return mix(mix(mix(h3(i), h3(i + vec3(1,0,0)), f.x), mix(h3(i + vec3(0,1,0)), h3(i + vec3(1,1,0)), f.x), f.y),
             mix(mix(h3(i + vec3(0,0,1)), h3(i + vec3(1,0,1)), f.x), mix(h3(i + vec3(0,1,1)), h3(i + vec3(1,1,1)), f.x), f.y), f.z);
}
float shadowAt(vec3 sp) {
  if (u_shadowOn < 0.5) return 1.0;
  if (sp.x < 0.0 || sp.x > 1.0 || sp.y < 0.0 || sp.y > 1.0 || sp.z > 1.0) return 1.0;
  float t = u_texel * 0.75, z = sp.z - 0.0004;
  float s = texture(u_shadow, vec3(sp.xy + vec2(-t, -t), z)) + texture(u_shadow, vec3(sp.xy + vec2(t, -t), z))
          + texture(u_shadow, vec3(sp.xy + vec2(-t, t), z)) + texture(u_shadow, vec3(sp.xy + vec2(t, t), z));
  return s * 0.25;
}
void main() {
  vec3 N = normalize(v_n);
  // Fur / hide: fine streaky noise, a little coarser mottling.
  vec3 q = v_lp * vec3(34.0, 20.0, 34.0);
  float fur = vn(q) * 0.55 + vn(q * 2.3 + 7.1) * 0.3 + vn(v_lp * 6.0) * 0.15;
  vec3 alb = v_col * (0.78 + 0.42 * fur);
  float sky = v_light.x, blk = v_light.y;
  float skyF = sky * sky;
  float ndl = max(dot(N, u_lightDir), 0.0);
  float sh = shadowAt(v_shadow) * smoothstep(0.45, 0.8, sky);
  vec3 direct = u_sunCol * ndl * sh;
  vec3 amb = u_ambient * mix(0.45, 1.0, 0.5 + 0.5 * N.y) * skyF;
  vec3 torch = vec3(1.0, 0.58, 0.28) * pow(blk, 2.2) * 1.8 * u_flicker;
  vec3 col = alb * (direct + amb + torch + vec3(0.006));
  col = mix(col, vec3(0.6, 0.02, 0.01) * (0.2 + skyF + blk), v_light.z * 0.55);
  col += v_col * v_light.w * (0.25 + 2.5 * u_night);
  if (u_hand < 0.5) {
    vec3 V = normalize(u_camPos - v_world);
    float d = length(v_world - u_camPos);
    float f = 1.0 - exp(-pow(d * u_fogDensity, 2.0));
    f = max(f, smoothstep(u_fogEnd * 0.72, u_fogEnd, length((v_world - u_camPos).xz)));
    vec3 fc = u_underwater > 0.5 ? u_fogCol : skyGradient(-V);
    col = mix(col, fc, clamp(f, 0.0, 1.0));
  }
  o = vec4(tonemap(col), 1.0);
}`;
const MOB_SHADOW_VS = GLSL_HEAD + `
layout(location=0) in vec3 a_pos;
layout(location=2) in vec4 i_m0;
layout(location=3) in vec4 i_m1;
layout(location=4) in vec4 i_m2;
layout(location=5) in vec4 i_m3;
uniform mat4 u_shadowVP;
void main() { gl_Position = u_shadowVP * (mat4(i_m0, i_m1, i_m2, i_m3) * vec4(a_pos, 1.0)); }`;
const MOB_SHADOW_FS = GLSL_HEAD + `
out vec4 o;
void main() { o = vec4(1.0); }`;

class Renderer {
  constructor(canvas) {
    const gl = canvas.getContext('webgl2', { antialias: true, alpha: false, powerPreference: 'high-performance' });
    if (!gl) throw new Error('WebGL2 is not available');
    this.gl = gl; this.canvas = canvas;
    this.chunkProg = this.program(CHUNK_VS, CHUNK_FS);
    this.shadowProg = this.program(SHADOW_VS, SHADOW_FS);
    this.skyProg = this.program(SKY_VS, SKY_FS);
    this.partProg = this.program(PART_VS, PART_FS);
    this.lineProg = this.program(LINE_VS, LINE_FS);
    this.mobProg = this.program(MOB_VS, MOB_FS);
    this.mobShadowProg = this.program(MOB_SHADOW_VS, MOB_SHADOW_FS);
    this.quadCap = 0; this.ibo = gl.createBuffer();
    this.ensureQuads(1 << 16);
    this.skyVao = gl.createVertexArray();
    this.shadowSize = 0; this.shadowRange = 72;
    this.setShadowSize(2048);
    // Cube for outline and crack overlay.
    const P = [];
    const E = [[0, 0, 0, 1, 0, 0], [1, 0, 0, 1, 0, 1], [1, 0, 1, 0, 0, 1], [0, 0, 1, 0, 0, 0], [0, 1, 0, 1, 1, 0], [1, 1, 0, 1, 1, 1],
      [1, 1, 1, 0, 1, 1], [0, 1, 1, 0, 1, 0], [0, 0, 0, 0, 1, 0], [1, 0, 0, 1, 1, 0], [1, 0, 1, 1, 1, 1], [0, 0, 1, 0, 1, 1]];
    for (const e of E) P.push(...e);
    for (const f of FACE_C) { const [a, b, c, d] = f; P.push(...a, ...b, ...c, ...a, ...c, ...d); }
    this.cubeVao = gl.createVertexArray(); gl.bindVertexArray(this.cubeVao);
    const cb = gl.createBuffer(); gl.bindBuffer(gl.ARRAY_BUFFER, cb);
    gl.bufferData(gl.ARRAY_BUFFER, new Float32Array(P), gl.STATIC_DRAW);
    gl.enableVertexAttribArray(0); gl.vertexAttribPointer(0, 3, gl.FLOAT, false, 12, 0);
    this.partVao = gl.createVertexArray(); gl.bindVertexArray(this.partVao);
    this.partVbo = gl.createBuffer(); gl.bindBuffer(gl.ARRAY_BUFFER, this.partVbo);
    gl.enableVertexAttribArray(0); gl.vertexAttribPointer(0, 4, gl.FLOAT, false, 28, 0);
    gl.enableVertexAttribArray(1); gl.vertexAttribPointer(1, 3, gl.FLOAT, false, 28, 16);
    // Unit cube with normals for creatures and held items, drawn instanced.
    const CV = [];
    const faces = [[[1, 0, 0], [0, 0, -1], [0, 1, 0]], [[-1, 0, 0], [0, 0, 1], [0, 1, 0]], [[0, 1, 0], [1, 0, 0], [0, 0, -1]],
      [[0, -1, 0], [1, 0, 0], [0, 0, 1]], [[0, 0, 1], [1, 0, 0], [0, 1, 0]], [[0, 0, -1], [-1, 0, 0], [0, 1, 0]]];
    for (const [n, t, b] of faces) {
      const corner = (i, j) => [0, 1, 2].map(k => n[k] * 0.5 + t[k] * i * 0.5 + b[k] * j * 0.5);
      for (const [i, j] of [[-1, -1], [1, -1], [1, 1], [-1, -1], [1, 1], [-1, 1]]) CV.push(...corner(i, j), ...n);
    }
    this.mobVao = gl.createVertexArray(); gl.bindVertexArray(this.mobVao);
    const mvb = gl.createBuffer(); gl.bindBuffer(gl.ARRAY_BUFFER, mvb);
    gl.bufferData(gl.ARRAY_BUFFER, new Float32Array(CV), gl.STATIC_DRAW);
    gl.enableVertexAttribArray(0); gl.vertexAttribPointer(0, 3, gl.FLOAT, false, 24, 0);
    gl.enableVertexAttribArray(1); gl.vertexAttribPointer(1, 3, gl.FLOAT, false, 24, 12);
    this.mobInst = gl.createBuffer(); gl.bindBuffer(gl.ARRAY_BUFFER, this.mobInst);
    const ST = 26 * 4;
    for (let i = 0; i < 4; i++) { gl.enableVertexAttribArray(2 + i); gl.vertexAttribPointer(2 + i, 4, gl.FLOAT, false, ST, i * 16); gl.vertexAttribDivisor(2 + i, 1); }
    gl.enableVertexAttribArray(6); gl.vertexAttribPointer(6, 3, gl.FLOAT, false, ST, 64); gl.vertexAttribDivisor(6, 1);
    gl.enableVertexAttribArray(7); gl.vertexAttribPointer(7, 3, gl.FLOAT, false, ST, 76); gl.vertexAttribDivisor(7, 1);
    gl.enableVertexAttribArray(8); gl.vertexAttribPointer(8, 4, gl.FLOAT, false, ST, 88); gl.vertexAttribDivisor(8, 1);
    gl.bindVertexArray(null);
    this.singles = {};
    this.stats = { chunks: 0, tris: 0 };
  }
  program(vs, fs) {
    const gl = this.gl;
    const sh = (type, src) => {
      const s = gl.createShader(type); gl.shaderSource(s, src); gl.compileShader(s);
      if (!gl.getShaderParameter(s, gl.COMPILE_STATUS)) throw new Error(gl.getShaderInfoLog(s) + '\n' + src.split('\n').map((l, i) => (i + 1) + ': ' + l).join('\n'));
      return s;
    };
    const p = gl.createProgram();
    gl.attachShader(p, sh(gl.VERTEX_SHADER, vs)); gl.attachShader(p, sh(gl.FRAGMENT_SHADER, fs));
    gl.linkProgram(p);
    if (!gl.getProgramParameter(p, gl.LINK_STATUS)) throw new Error(gl.getProgramInfoLog(p));
    const u = {};
    const n = gl.getProgramParameter(p, gl.ACTIVE_UNIFORMS);
    for (let i = 0; i < n; i++) { const info = gl.getActiveUniform(p, i); u[info.name.replace(/\[0\]$/, '')] = gl.getUniformLocation(p, info.name); }
    return { p, u };
  }
  ensureQuads(n) {
    if (n <= this.quadCap) return;
    const cap = Math.max(n, this.quadCap * 2);
    const idx = new Uint32Array(cap * 6);
    for (let q = 0; q < cap; q++) { const v = q * 4, i = q * 6; idx[i] = v; idx[i + 1] = v + 1; idx[i + 2] = v + 2; idx[i + 3] = v; idx[i + 4] = v + 2; idx[i + 5] = v + 3; }
    const gl = this.gl;
    gl.bindVertexArray(null);
    gl.bindBuffer(gl.ELEMENT_ARRAY_BUFFER, this.ibo);
    gl.bufferData(gl.ELEMENT_ARRAY_BUFFER, idx, gl.STATIC_DRAW);
    this.quadCap = cap;
  }
  setShadowSize(size) {
    const gl = this.gl;
    if (size === this.shadowSize) return;
    if (this.shadowTex) { gl.deleteTexture(this.shadowTex); gl.deleteFramebuffer(this.shadowFbo); }
    this.shadowSize = size;
    this.shadowTex = gl.createTexture();
    gl.bindTexture(gl.TEXTURE_2D, this.shadowTex);
    gl.texStorage2D(gl.TEXTURE_2D, 1, gl.DEPTH_COMPONENT24, size, size);
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, gl.LINEAR);
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MAG_FILTER, gl.LINEAR);
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_S, gl.CLAMP_TO_EDGE);
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_T, gl.CLAMP_TO_EDGE);
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_COMPARE_MODE, gl.COMPARE_REF_TO_TEXTURE);
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_COMPARE_FUNC, gl.LEQUAL);
    this.shadowFbo = gl.createFramebuffer();
    gl.bindFramebuffer(gl.FRAMEBUFFER, this.shadowFbo);
    gl.framebufferTexture2D(gl.FRAMEBUFFER, gl.DEPTH_ATTACHMENT, gl.TEXTURE_2D, this.shadowTex, 0);
    gl.drawBuffers([gl.NONE]); gl.readBuffer(gl.NONE);
    gl.bindFramebuffer(gl.FRAMEBUFFER, null);
  }
  uploadTextures(t) {
    const gl = this.gl;
    const mk = (data, fmt) => {
      const tex = gl.createTexture();
      gl.bindTexture(gl.TEXTURE_2D_ARRAY, tex);
      const levels = Math.log2(TS) + 1;
      gl.texStorage3D(gl.TEXTURE_2D_ARRAY, levels, fmt, TS, TS, L.COUNT);
      gl.texSubImage3D(gl.TEXTURE_2D_ARRAY, 0, 0, 0, 0, TS, TS, L.COUNT, gl.RGBA, gl.UNSIGNED_BYTE, data);
      gl.generateMipmap(gl.TEXTURE_2D_ARRAY);
      gl.texParameteri(gl.TEXTURE_2D_ARRAY, gl.TEXTURE_MIN_FILTER, gl.LINEAR_MIPMAP_LINEAR);
      gl.texParameteri(gl.TEXTURE_2D_ARRAY, gl.TEXTURE_MAG_FILTER, gl.LINEAR);
      gl.texParameteri(gl.TEXTURE_2D_ARRAY, gl.TEXTURE_WRAP_S, gl.CLAMP_TO_EDGE);
      gl.texParameteri(gl.TEXTURE_2D_ARRAY, gl.TEXTURE_WRAP_T, gl.CLAMP_TO_EDGE);
      const an = gl.getExtension('EXT_texture_filter_anisotropic');
      if (an) gl.texParameterf(gl.TEXTURE_2D_ARRAY, an.TEXTURE_MAX_ANISOTROPY_EXT, Math.min(8, gl.getParameter(an.MAX_TEXTURE_MAX_ANISOTROPY_EXT)));
      return tex;
    };
    this.albedo = mk(t.albedo, gl.SRGB8_ALPHA8);
    this.normal = mk(t.normal, gl.RGBA8);
  }
  makeVao(data, n) {
    const gl = this.gl;
    this.ensureQuads(n / 4);
    const vao = gl.createVertexArray(); gl.bindVertexArray(vao);
    const vbo = gl.createBuffer(); gl.bindBuffer(gl.ARRAY_BUFFER, vbo);
    gl.bufferData(gl.ARRAY_BUFFER, data, gl.STATIC_DRAW);
    gl.enableVertexAttribArray(0); gl.vertexAttribIPointer(0, 4, gl.UNSIGNED_SHORT, 16, 0);
    gl.enableVertexAttribArray(1); gl.vertexAttribIPointer(1, 4, gl.UNSIGNED_BYTE, 16, 8);
    gl.enableVertexAttribArray(2); gl.vertexAttribPointer(2, 4, gl.UNSIGNED_BYTE, true, 16, 12);
    gl.bindBuffer(gl.ELEMENT_ARRAY_BUFFER, this.ibo);
    gl.bindVertexArray(null);
    return { vao, vbo, count: n / 4 * 6 };
  }
  freeVao(m) { if (!m) return; this.gl.deleteVertexArray(m.vao); this.gl.deleteBuffer(m.vbo); }
  setChunkMesh(c, md) {
    this.freeChunk(c);
    c.mesh = {
      solid: md.solidN ? this.makeVao(md.solid, md.solidN) : null,
      trans: md.transN ? this.makeVao(md.trans, md.transN) : null,
    };
  }
  freeChunk(c) { if (c.mesh) { this.freeVao(c.mesh.solid); this.freeVao(c.mesh.trans); c.mesh = null; } }
  single(id) {
    if (!this.singles[id]) { const m = meshSingle(id); this.singles[id] = this.makeVao(m.data, m.n); }
    return this.singles[id];
  }

  // s: frame state built by the game.
  render(s) {
    const gl = this.gl, W = this.canvas.width, H = this.canvas.height;
    const ident = M4.ident();
    // Shadow pass.
    let shadowVP = ident;
    if (s.shadows) {
      const Ld = s.env.lightDir, R = this.shadowRange;
      const up = Math.abs(Ld[1]) > 0.99 ? [0, 0, 1] : [0, 1, 0];
      const lv = M4.lookAt([0, 0, 0], [-Ld[0], -Ld[1], -Ld[2]], up);
      const c = M4.point(lv, s.cam);
      const tx = 2 * R / this.shadowSize;
      const cx = Math.round(c[0] / tx) * tx, cy = Math.round(c[1] / tx) * tx;
      shadowVP = M4.mul(M4.ortho(cx - R, cx + R, cy - R, cy + R, -c[2] - 180, -c[2] + 180), lv);
      gl.bindFramebuffer(gl.FRAMEBUFFER, this.shadowFbo);
      gl.viewport(0, 0, this.shadowSize, this.shadowSize);
      gl.clear(gl.DEPTH_BUFFER_BIT);
      gl.enable(gl.DEPTH_TEST); gl.depthFunc(gl.LEQUAL); gl.depthMask(true);
      gl.disable(gl.CULL_FACE); gl.disable(gl.BLEND);
      gl.enable(gl.POLYGON_OFFSET_FILL); gl.polygonOffset(1.5, 2.0);
      const p = this.shadowProg; gl.useProgram(p.p);
      gl.uniformMatrix4fv(p.u.u_shadowVP, false, shadowVP);
      gl.uniformMatrix4fv(p.u.u_model, false, ident);
      gl.uniform1f(p.u.u_time, s.time); gl.uniform1f(p.u.u_wind, s.wind ? 1 : 0);
      gl.activeTexture(gl.TEXTURE0); gl.bindTexture(gl.TEXTURE_2D_ARRAY, this.albedo); gl.uniform1i(p.u.u_tex, 0);
      const R2 = (R + 16) * (R + 16);
      for (const c of s.chunks) {
        if (!c.mesh || !c.mesh.solid) continue;
        const dx = c.cx * 16 + 8 - s.cam[0], dz = c.cz * 16 + 8 - s.cam[2];
        if (dx * dx + dz * dz > R2) continue;
        gl.uniform3f(p.u.u_offset, c.cx * 16, 0, c.cz * 16);
        gl.bindVertexArray(c.mesh.solid.vao); gl.drawElements(gl.TRIANGLES, c.mesh.solid.count, gl.UNSIGNED_INT, 0);
      }
      for (const f of s.falling) {
        const m = this.single(f.id);
        gl.uniform3f(p.u.u_offset, f.x, f.fy, f.z);
        gl.bindVertexArray(m.vao); gl.drawElements(gl.TRIANGLES, m.count, gl.UNSIGNED_INT, 0);
      }
      if (s.mobs && s.mobs.n) {
        const mp = this.mobShadowProg; gl.useProgram(mp.p);
        gl.uniformMatrix4fv(mp.u.u_shadowVP, false, shadowVP);
        gl.bindVertexArray(this.mobVao); gl.bindBuffer(gl.ARRAY_BUFFER, this.mobInst);
        gl.bufferData(gl.ARRAY_BUFFER, s.mobs.data.subarray(0, s.mobs.n * 26), gl.STREAM_DRAW);
        gl.drawArraysInstanced(gl.TRIANGLES, 0, 36, s.mobs.n);
        s.mobs.uploaded = true;
      }
      gl.disable(gl.POLYGON_OFFSET_FILL);
      gl.bindFramebuffer(gl.FRAMEBUFFER, null);
    }
    gl.viewport(0, 0, W, H);
    gl.clearColor(0, 0, 0, 1);
    gl.clear(gl.COLOR_BUFFER_BIT | gl.DEPTH_BUFFER_BIT);
    const env = s.env;
    const setEnv = (u) => {
      gl.uniform3fv(u.u_sunDir, env.sunDir); gl.uniform3fv(u.u_lightDir, env.lightDir); gl.uniform3fv(u.u_sunCol, env.sunCol);
      gl.uniform3fv(u.u_zenith, env.zenith); gl.uniform3fv(u.u_horizon, env.horizon); gl.uniform3fv(u.u_glow, env.glow);
      gl.uniform3fv(u.u_ambient, env.ambient); gl.uniform1f(u.u_time, s.time); gl.uniform1f(u.u_night, env.night);
      gl.uniform1f(u.u_exposure, env.exposure);
    };
    // Sky.
    gl.disable(gl.DEPTH_TEST); gl.depthMask(false); gl.disable(gl.BLEND);
    let p = this.skyProg; gl.useProgram(p.p); setEnv(p.u);
    const viewRot = new Float32Array(s.view); viewRot[12] = viewRot[13] = viewRot[14] = 0;
    gl.uniformMatrix4fv(p.u.u_invVP, false, M4.invert(M4.mul(s.proj, viewRot)));
    gl.uniform3fv(p.u.u_camPos, s.cam); gl.uniform3fv(p.u.u_fogCol, env.fogCol); gl.uniform3fv(p.u.u_sunDisk, env.sunDisk);
    gl.uniform1f(p.u.u_underwater, s.underwater ? 1 : 0); gl.uniform1f(p.u.u_clouds, s.clouds ? 1 : 0);
    gl.bindVertexArray(this.skyVao); gl.drawArrays(gl.TRIANGLES, 0, 3);
    // Terrain.
    gl.enable(gl.DEPTH_TEST); gl.depthFunc(gl.LEQUAL); gl.depthMask(true);
    gl.enable(gl.CULL_FACE); gl.cullFace(gl.BACK);
    p = this.chunkProg; gl.useProgram(p.p); setEnv(p.u);
    const u = p.u;
    gl.uniformMatrix4fv(u.u_vp, false, s.vp); gl.uniformMatrix4fv(u.u_model, false, ident);
    gl.uniformMatrix4fv(u.u_shadowVP, false, shadowVP);
    gl.uniform3fv(u.u_camPos, s.cam); gl.uniform3fv(u.u_fogCol, env.fogCol);
    gl.uniform1f(u.u_fogDensity, s.fogDensity); gl.uniform1f(u.u_fogEnd, s.fogEnd);
    gl.uniform1f(u.u_shadowOn, s.shadows ? 1 : 0); gl.uniform1f(u.u_underwater, s.underwater ? 1 : 0);
    gl.uniform1f(u.u_flicker, s.flicker); gl.uniform1f(u.u_texel, 1 / this.shadowSize);
    gl.uniform1f(u.u_wind, s.wind ? 1 : 0); gl.uniform3f(u.u_lightOverride, 0, 0, 0);
    gl.activeTexture(gl.TEXTURE0); gl.bindTexture(gl.TEXTURE_2D_ARRAY, this.albedo); gl.uniform1i(u.u_tex, 0);
    gl.activeTexture(gl.TEXTURE1); gl.bindTexture(gl.TEXTURE_2D_ARRAY, this.normal); gl.uniform1i(u.u_nrm, 1);
    gl.activeTexture(gl.TEXTURE2); gl.bindTexture(gl.TEXTURE_2D, this.shadowTex); gl.uniform1i(u.u_shadow, 2);
    const vis = [];
    const planes = frustumPlanes(s.vp);
    for (const c of s.chunks) {
      if (!c.mesh) continue;
      const x0 = c.cx * 16, z0 = c.cz * 16;
      if (!aabbVisible(planes, x0, 0, z0, x0 + 16, c.top + 2, z0 + 16)) continue;
      const dx = x0 + 8 - s.cam[0], dz = z0 + 8 - s.cam[2];
      vis.push([dx * dx + dz * dz, c]);
    }
    vis.sort((a, b) => a[0] - b[0]);
    let tris = 0;
    for (const [, c] of vis) {
      if (!c.mesh.solid) continue;
      gl.uniform3f(u.u_offset, c.cx * 16, 0, c.cz * 16);
      gl.bindVertexArray(c.mesh.solid.vao); gl.drawElements(gl.TRIANGLES, c.mesh.solid.count, gl.UNSIGNED_INT, 0);
      tris += c.mesh.solid.count / 3;
    }
    for (const f of s.falling) {
      const m = this.single(f.id), lt = f.light || [15, 0];
      gl.uniform3f(u.u_lightOverride, 1, lt[0] / 15, lt[1] / 15);
      gl.uniform3f(u.u_offset, f.x, f.fy, f.z);
      gl.bindVertexArray(m.vao); gl.drawElements(gl.TRIANGLES, m.count, gl.UNSIGNED_INT, 0);
    }
    gl.uniform3f(u.u_lightOverride, 0, 0, 0);
    // Creatures.
    const drawMobs = (inst, vp, hand) => {
      const mp = this.mobProg; gl.useProgram(mp.p); setEnv(mp.u);
      gl.uniformMatrix4fv(mp.u.u_vp, false, vp); gl.uniformMatrix4fv(mp.u.u_shadowVP, false, shadowVP);
      gl.uniform3fv(mp.u.u_camPos, s.cam); gl.uniform3fv(mp.u.u_fogCol, env.fogCol);
      gl.uniform1f(mp.u.u_fogDensity, s.fogDensity); gl.uniform1f(mp.u.u_fogEnd, s.fogEnd);
      gl.uniform1f(mp.u.u_shadowOn, s.shadows && !hand ? 1 : 0); gl.uniform1f(mp.u.u_underwater, s.underwater ? 1 : 0);
      gl.uniform1f(mp.u.u_flicker, s.flicker); gl.uniform1f(mp.u.u_texel, 1 / this.shadowSize); gl.uniform1f(mp.u.u_hand, hand ? 1 : 0);
      gl.activeTexture(gl.TEXTURE2); gl.bindTexture(gl.TEXTURE_2D, this.shadowTex); gl.uniform1i(mp.u.u_shadow, 2);
      gl.bindVertexArray(this.mobVao); gl.bindBuffer(gl.ARRAY_BUFFER, this.mobInst);
      if (!inst.uploaded) gl.bufferData(gl.ARRAY_BUFFER, inst.data.subarray(0, inst.n * 26), gl.STREAM_DRAW);
      inst.uploaded = false;
      gl.disable(gl.CULL_FACE);
      gl.drawArraysInstanced(gl.TRIANGLES, 0, 36, inst.n);
      gl.enable(gl.CULL_FACE);
      gl.useProgram(p.p);
    };
    if (s.mobs && s.mobs.n) drawMobs(s.mobs, s.vp, false);
    // Particles.
    if (s.particles.n) {
      const pp = this.partProg; gl.useProgram(pp.p); setEnv(pp.u);
      gl.uniformMatrix4fv(pp.u.u_vp, false, s.vp); gl.uniform1f(pp.u.u_ph, H * s.proj[5] * 0.5);
      gl.bindVertexArray(this.partVao); gl.bindBuffer(gl.ARRAY_BUFFER, this.partVbo);
      gl.bufferData(gl.ARRAY_BUFFER, s.particles.data.subarray(0, s.particles.n * 7), gl.STREAM_DRAW);
      gl.drawArrays(gl.POINTS, 0, s.particles.n);
      gl.useProgram(p.p);
    }
    // Water and glass, far to near.
    gl.enable(gl.BLEND); gl.blendFunc(gl.SRC_ALPHA, gl.ONE_MINUS_SRC_ALPHA);
    gl.disable(gl.CULL_FACE);
    for (let k = vis.length - 1; k >= 0; k--) {
      const c = vis[k][1];
      if (!c.mesh.trans) continue;
      gl.uniform3f(u.u_offset, c.cx * 16, 0, c.cz * 16);
      gl.bindVertexArray(c.mesh.trans.vao); gl.drawElements(gl.TRIANGLES, c.mesh.trans.count, gl.UNSIGNED_INT, 0);
      tris += c.mesh.trans.count / 3;
    }
    // Selection outline and crack overlay.
    if (s.target) {
      const lp = this.lineProg; gl.useProgram(lp.p);
      gl.uniformMatrix4fv(lp.u.u_vp, false, s.vp);
      gl.uniform3f(lp.u.u_off, s.target[0], s.target[1], s.target[2]);
      gl.bindVertexArray(this.cubeVao);
      if (s.breakProgress > 0) {
        gl.uniform1i(lp.u.u_mode, 1); gl.uniform1f(lp.u.u_scale, 1.004); gl.uniform1f(lp.u.u_progress, s.breakProgress);
        gl.depthMask(false);
        gl.drawArrays(gl.TRIANGLES, 24, 36);
      }
      gl.uniform1i(lp.u.u_mode, 0); gl.uniform1f(lp.u.u_scale, 1.004);
      gl.uniform4f(lp.u.u_col, 0.02, 0.02, 0.02, 0.55);
      gl.drawArrays(gl.LINES, 0, 24);
      gl.depthMask(true);
    }
    gl.disable(gl.BLEND);
    // Held item.
    if (s.handItems && s.handItems.n) {
      gl.clear(gl.DEPTH_BUFFER_BIT);
      drawMobs(s.handItems, s.vp, true);
    } else if (s.hand) {
      gl.clear(gl.DEPTH_BUFFER_BIT);
      gl.enable(gl.CULL_FACE);
      gl.useProgram(p.p);
      const m = this.single(s.hand.id);
      gl.uniformMatrix4fv(u.u_model, false, s.hand.model);
      gl.uniform3f(u.u_offset, -0.5, -0.5, -0.5);
      gl.uniform3f(u.u_lightOverride, 1, s.hand.light[0] / 15, s.hand.light[1] / 15);
      gl.uniform1f(u.u_wind, 0);
      const tr = BLOCKS[s.hand.id].kind === K_GLASS;
      if (tr) { gl.enable(gl.BLEND); gl.blendFunc(gl.SRC_ALPHA, gl.ONE_MINUS_SRC_ALPHA); }
      gl.bindVertexArray(m.vao); gl.drawElements(gl.TRIANGLES, m.count, gl.UNSIGNED_INT, 0);
      gl.disable(gl.BLEND);
    }
    gl.bindVertexArray(null);
    this.stats.chunks = vis.length; this.stats.tris = tris;
  }
}

function frustumPlanes(m) {
  const P = [];
  const r = i => [m[i], m[i + 4], m[i + 8], m[i + 12]];
  const r0 = r(0), r1 = r(1), r2 = r(2), r3 = r(3);
  for (const [a, sgn] of [[r0, 1], [r0, -1], [r1, 1], [r1, -1], [r2, 1], [r2, -1]]) {
    P.push([r3[0] + sgn * a[0], r3[1] + sgn * a[1], r3[2] + sgn * a[2], r3[3] + sgn * a[3]]);
  }
  return P;
}
function aabbVisible(P, x0, y0, z0, x1, y1, z1) {
  for (const p of P) {
    const x = p[0] > 0 ? x1 : x0, y = p[1] > 0 ? y1 : y0, z = p[2] > 0 ? z1 : z0;
    if (p[0] * x + p[1] * y + p[2] * z + p[3] < 0) return false;
  }
  return true;
}
