'use strict';
// Animals and other creatures: box models with animated legs and heads,
// behaviour (grazing, fleeing, hunting in packs), physics and spawning.
//
// Model coordinates are in blocks, x to the right, y up, facing -z.
// Each part: size s, rest centre c, optional animation pivot pv and kind a,
// static rotation r (about the part's centre), colours c0 (top) and c1 (bottom)
// as palette keys.

const box = (s, c, c0, c1, o) => Object.assign({ s, c, c0, c1: c1 || c0, r: null, a: null, pv: null, glow: 0 }, o || {});
const HEAD = (s, c, c0, c1, o) => box(s, c, c0, c1, Object.assign({ a: 'head' }, o || {}));
const pair = (fn) => [fn(-1), fn(1)];
function legs4(x, zf, zb, top, w, len, c0, c1) {
  return [[-x, zf, 'fl'], [x, zf, 'fr'], [-x, zb, 'bl'], [x, zb, 'br']].map(([lx, lz, a]) =>
    box([w, len, w], [lx, top - len / 2, lz], c0, c1, { pv: [lx, top, lz], a }));
}

const MOB_DEFS = {
  deer: {
    name: 'deer', hw: 0.32, h: 1.55, hp: 10, walk: 1.3, run: 8.2, ai: 'prey', fear: 14, stride: 2.2, graze: true,
    drops: [[ITEM_MEAT, 2]], voice: 'deer', head: [0, 1.2, -0.42],
    palette: { fur: [0.38, 0.23, 0.12], belly: [0.72, 0.62, 0.5], dark: [0.2, 0.13, 0.08], nose: [0.07, 0.05, 0.05], antler: [0.66, 0.58, 0.47], white: [0.93, 0.91, 0.87], eye: [0.03, 0.03, 0.03] },
    parts: [
      box([0.5, 0.56, 1.08], [0, 1.0, 0.02], 'fur', 'belly'),
      HEAD([0.2, 0.56, 0.24], [0, 1.36, -0.56], 'fur', 'belly', { r: [-0.5, 0, 0] }),
      HEAD([0.22, 0.25, 0.42], [0, 1.66, -0.76], 'fur', 'belly'),
      HEAD([0.13, 0.13, 0.12], [0, 1.6, -1.0], 'dark', 'nose'),
      ...pair(k => HEAD([0.035, 0.05, 0.04], [k * 0.11, 1.72, -0.86], 'eye')),
      ...pair(k => HEAD([0.06, 0.17, 0.05], [k * 0.14, 1.84, -0.64], 'fur', 'dark', { r: [0, 0, -k * 0.55] })),
      ...pair(k => HEAD([0.04, 0.34, 0.04], [k * 0.08, 1.95, -0.68], 'antler', null, { r: [0.25, 0, -k * 0.35], male: 1 })),
      ...pair(k => HEAD([0.035, 0.2, 0.035], [k * 0.19, 2.08, -0.7], 'antler', null, { r: [-0.3, 0, -k * 0.9], male: 1 })),
      ...pair(k => HEAD([0.035, 0.16, 0.035], [k * 0.13, 2.14, -0.82], 'antler', null, { r: [-0.7, 0, -k * 0.2], male: 1 })),
      ...legs4(0.17, -0.38, 0.4, 0.78, 0.11, 0.78, 'fur', 'dark'),
      box([0.12, 0.17, 0.07], [0, 1.16, 0.58], 'fur', 'white', { pv: [0, 1.24, 0.56], a: 'tail', r: [0.3, 0, 0] }),
    ],
  },
  rabbit: {
    name: 'rabbit', hw: 0.17, h: 0.42, hp: 3, walk: 1.4, run: 6.8, ai: 'prey', fear: 8, hop: true, stride: 4,
    drops: [[ITEM_MEAT, 1]], voice: 'rabbit', head: [0, 0.3, -0.12],
    palette: { fur: [0.55, 0.46, 0.35], belly: [0.82, 0.77, 0.7], dark: [0.3, 0.25, 0.2], white: [0.95, 0.94, 0.92], eye: [0.03, 0.03, 0.03], pink: [0.8, 0.6, 0.58] },
    variants: { snow: { fur: [0.93, 0.93, 0.92], belly: [0.97, 0.97, 0.96], dark: [0.8, 0.8, 0.8] }, sand: { fur: [0.76, 0.65, 0.48], belly: [0.9, 0.85, 0.76] } },
    parts: [
      box([0.26, 0.24, 0.34], [0, 0.2, 0.0], 'fur', 'belly'),
      box([0.28, 0.24, 0.18], [0, 0.18, 0.13], 'fur', 'belly'),
      HEAD([0.18, 0.18, 0.2], [0, 0.35, -0.2], 'fur', 'belly'),
      HEAD([0.06, 0.05, 0.04], [0, 0.32, -0.31], 'pink'),
      ...pair(k => HEAD([0.03, 0.04, 0.03], [k * 0.08, 0.39, -0.27], 'eye')),
      ...pair(k => HEAD([0.05, 0.22, 0.07], [k * 0.05, 0.54, -0.15], 'fur', 'dark', { r: [0.2, 0, -k * 0.15] })),
      ...legs4(0.08, -0.13, 0.12, 0.12, 0.06, 0.12, 'fur', 'belly'),
      box([0.09, 0.09, 0.07], [0, 0.26, 0.24], 'white'),
    ],
  },
  boar: {
    name: 'boar', hw: 0.32, h: 0.95, hp: 14, walk: 1.1, run: 6.4, ai: 'neutral', dmg: 4, reach: 1.5, stride: 3, graze: true,
    drops: [[ITEM_MEAT, 3]], voice: 'boar', head: [0, 0.72, -0.42],
    palette: { fur: [0.28, 0.22, 0.18], belly: [0.37, 0.31, 0.26], dark: [0.14, 0.11, 0.09], snout: [0.45, 0.34, 0.32], tusk: [0.93, 0.9, 0.82], eye: [0.02, 0.02, 0.02] },
    parts: [
      box([0.52, 0.56, 1.0], [0, 0.66, 0.05], 'fur', 'belly'),
      box([0.14, 0.12, 0.84], [0, 0.98, -0.02], 'dark'),
      HEAD([0.38, 0.36, 0.42], [0, 0.64, -0.64], 'fur', 'belly', { r: [-0.25, 0, 0] }),
      HEAD([0.2, 0.17, 0.14], [0, 0.55, -0.88], 'snout'),
      ...pair(k => HEAD([0.03, 0.1, 0.03], [k * 0.09, 0.63, -0.87], 'tusk', null, { r: [-0.4, 0, 0] })),
      ...pair(k => HEAD([0.08, 0.13, 0.04], [k * 0.14, 0.87, -0.5], 'dark', null, { r: [0, 0, -k * 0.4] })),
      ...pair(k => HEAD([0.04, 0.04, 0.03], [k * 0.12, 0.72, -0.79], 'eye')),
      ...legs4(0.16, -0.34, 0.38, 0.42, 0.12, 0.42, 'fur', 'dark'),
      box([0.04, 0.18, 0.04], [0, 0.78, 0.56], 'dark', null, { pv: [0, 0.86, 0.55], a: 'tail' }),
    ],
  },
  goat: {
    name: 'goat', hw: 0.28, h: 1.25, hp: 8, walk: 1.2, run: 7.2, ai: 'prey', fear: 10, stride: 2.4, graze: true, climber: true,
    drops: [[ITEM_MEAT, 1]], voice: 'goat', head: [0, 1.04, -0.36],
    palette: { fur: [0.88, 0.85, 0.78], belly: [0.76, 0.72, 0.64], horn: [0.34, 0.3, 0.25], hoof: [0.2, 0.18, 0.16], eye: [0.05, 0.04, 0.02] },
    parts: [
      box([0.42, 0.46, 0.82], [0, 0.86, 0.02], 'fur', 'belly'),
      HEAD([0.18, 0.4, 0.2], [0, 1.12, -0.44], 'fur', null, { r: [-0.35, 0, 0] }),
      HEAD([0.2, 0.24, 0.34], [0, 1.33, -0.6], 'fur', 'belly'),
      HEAD([0.07, 0.15, 0.06], [0, 1.15, -0.72], 'belly'),
      ...pair(k => HEAD([0.05, 0.28, 0.06], [k * 0.07, 1.52, -0.48], 'horn', null, { r: [0.65, 0, -k * 0.15] })),
      ...pair(k => HEAD([0.13, 0.05, 0.06], [k * 0.15, 1.4, -0.52], 'fur')),
      ...pair(k => HEAD([0.03, 0.04, 0.03], [k * 0.1, 1.38, -0.7], 'eye')),
      ...legs4(0.14, -0.3, 0.32, 0.64, 0.1, 0.64, 'fur', 'hoof'),
      box([0.08, 0.12, 0.06], [0, 1.08, 0.43], 'fur', null, { pv: [0, 1.1, 0.42], a: 'tail', r: [-0.5, 0, 0] }),
    ],
  },
  wolf: {
    name: 'wolf', hw: 0.3, h: 0.95, hp: 12, walk: 1.5, run: 7.4, ai: 'predator', dmg: 2, reach: 1.6, aggro: 24, stride: 2.6,
    drops: [], voice: 'wolf', head: [0, 0.86, -0.42], night: true,
    palette: { fur: [0.47, 0.45, 0.42], belly: [0.74, 0.72, 0.68], dark: [0.2, 0.19, 0.18], eye: [0.95, 0.78, 0.32] },
    parts: [
      box([0.36, 0.4, 0.86], [0, 0.72, 0.06], 'fur', 'belly'),
      box([0.42, 0.48, 0.32], [0, 0.76, -0.3], 'fur', 'belly'),
      HEAD([0.3, 0.28, 0.3], [0, 0.9, -0.6], 'fur', 'belly'),
      HEAD([0.14, 0.13, 0.22], [0, 0.84, -0.83], 'fur', 'belly'),
      HEAD([0.07, 0.05, 0.04], [0, 0.88, -0.95], 'dark'),
      ...pair(k => HEAD([0.08, 0.14, 0.05], [k * 0.09, 1.1, -0.56], 'fur', 'dark')),
      ...pair(k => HEAD([0.05, 0.035, 0.02], [k * 0.08, 0.95, -0.755], 'eye', null, { glow: 1 })),
      ...legs4(0.12, -0.3, 0.38, 0.54, 0.1, 0.54, 'fur', 'dark'),
      box([0.11, 0.11, 0.48], [0, 0.73, 0.66], 'fur', 'dark', { pv: [0, 0.86, 0.46], a: 'tail', r: [0.6, 0, 0] }),
    ],
  },
  bear: {
    name: 'bear', hw: 0.5, h: 1.45, hp: 30, walk: 1.0, run: 5.6, ai: 'predator', dmg: 6, reach: 2.0, aggro: 14, stride: 1.6, cave: true,
    drops: [[ITEM_MEAT, 4]], voice: 'bear', head: [0, 1.15, -0.7],
    palette: { fur: [0.26, 0.17, 0.11], belly: [0.19, 0.13, 0.08], snout: [0.42, 0.31, 0.22], dark: [0.07, 0.05, 0.04], eye: [0.02, 0.02, 0.02] },
    parts: [
      box([0.86, 0.86, 1.45], [0, 1.0, 0.05], 'fur', 'belly'),
      box([0.7, 0.3, 0.52], [0, 1.45, -0.32], 'fur'),
      HEAD([0.48, 0.44, 0.48], [0, 1.12, -0.92], 'fur', 'belly'),
      HEAD([0.24, 0.2, 0.22], [0, 1.02, -1.22], 'snout'),
      HEAD([0.1, 0.07, 0.05], [0, 1.08, -1.34], 'dark'),
      ...pair(k => HEAD([0.12, 0.12, 0.06], [k * 0.18, 1.38, -0.84], 'fur', 'dark')),
      ...pair(k => HEAD([0.05, 0.04, 0.03], [k * 0.12, 1.2, -1.16], 'eye')),
      ...legs4(0.27, -0.46, 0.5, 0.62, 0.24, 0.62, 'fur', 'dark'),
    ],
  },
  fish: {
    name: 'fish', hw: 0.12, h: 0.22, hp: 2, walk: 1.4, run: 4.5, ai: 'fish', stride: 6,
    drops: [[ITEM_FISH, 1]], voice: null,
    palette: { scale: [0.4, 0.48, 0.46], belly: [0.82, 0.84, 0.8], fin: [0.32, 0.38, 0.35], eye: [0.02, 0.02, 0.02] },
    variants: { gold: { scale: [0.62, 0.5, 0.26], fin: [0.55, 0.38, 0.2] } },
    parts: [
      box([0.1, 0.18, 0.36], [0, 0.11, 0], 'scale', 'belly'),
      box([0.08, 0.12, 0.1], [0, 0.1, -0.21], 'scale', 'belly'),
      ...pair(k => box([0.02, 0.03, 0.03], [k * 0.045, 0.13, -0.2], 'eye')),
      box([0.02, 0.07, 0.14], [0, 0.22, 0.02], 'fin'),
      box([0.02, 0.18, 0.14], [0, 0.11, 0.25], 'fin', null, { pv: [0, 0.11, 0.18], a: 'fin' }),
    ],
  },
};

// ---- in-place right-multiplied matrix helpers ------------------------------
function mTr(m, x, y, z) { for (let i = 0; i < 4; i++) m[12 + i] += m[i] * x + m[4 + i] * y + m[8 + i] * z; }
function mRx(m, a) { if (!a) return; const c = Math.cos(a), s = Math.sin(a); for (let i = 0; i < 4; i++) { const p = m[4 + i], q = m[8 + i]; m[4 + i] = p * c + q * s; m[8 + i] = q * c - p * s; } }
function mRy(m, a) { if (!a) return; const c = Math.cos(a), s = Math.sin(a); for (let i = 0; i < 4; i++) { const p = m[i], q = m[8 + i]; m[i] = p * c - q * s; m[8 + i] = p * s + q * c; } }
function mRz(m, a) { if (!a) return; const c = Math.cos(a), s = Math.sin(a); for (let i = 0; i < 4; i++) { const p = m[i], q = m[4 + i]; m[i] = p * c + q * s; m[4 + i] = q * c - p * s; } }
function mSc(m, x, y, z) { for (let i = 0; i < 4; i++) { m[i] *= x; m[4 + i] *= y; m[8 + i] *= z; } }

const INST_FLOATS = 26; // mat4, c0, c1, light(sky, torch, hurt, glow)
const srgb2lin = c => c.map(v => Math.pow(v, 2.2));

// Writes one instance per part into out at index n. Returns the new n.
function writeParts(out, n, max, base, parts, palette, anim, light, extra) {
  const m = new Float32Array(16);
  for (const p of parts) {
    if (n >= max) break;
    if (p.male && !(extra && extra.male)) continue;
    m.set(base);
    if (p.pv) {
      mTr(m, p.pv[0], p.pv[1], p.pv[2]);
      const r = anim ? anim(p.a) : null;
      if (r) { mRy(m, r[1]); mRx(m, r[0]); mRz(m, r[2]); }
      mTr(m, p.c[0] - p.pv[0], p.c[1] - p.pv[1], p.c[2] - p.pv[2]);
    } else mTr(m, p.c[0], p.c[1], p.c[2]);
    if (p.r) { mRy(m, p.r[1]); mRx(m, p.r[0]); mRz(m, p.r[2]); }
    mSc(m, p.s[0], p.s[1], p.s[2]);
    const o = n * INST_FLOATS;
    out.set(m, o);
    const a = palette[p.c0], b = palette[p.c1];
    out[o + 16] = a[0]; out[o + 17] = a[1]; out[o + 18] = a[2];
    out[o + 19] = b[0]; out[o + 20] = b[1]; out[o + 21] = b[2];
    out[o + 22] = light[0]; out[o + 23] = light[1]; out[o + 24] = light[2]; out[o + 25] = p.glow;
    n++;
  }
  return n;
}

// Held items drawn with the same box renderer.
const ITEM_MODELS = {
  [ITEM_SPEAR]: { palette: { wood: [0.55, 0.4, 0.26], twine: [0.78, 0.7, 0.52], stone: [0.55, 0.55, 0.53] }, parts: [
    box([0.035, 0.035, 1.1], [0, 0, 0.1], 'wood'), box([0.05, 0.05, 0.07], [0, 0, -0.44], 'twine'),
    box([0.075, 0.075, 0.075], [0, 0, -0.52], 'stone', null, { r: [0, 0.785, 0] }), box([0.05, 0.03, 0.14], [0, 0, -0.6], 'stone', null, { r: [0, 0.785, 0] })] },
  [ITEM_MEAT]: { palette: { meat: [0.72, 0.26, 0.23], fat: [0.93, 0.85, 0.78], bone: [0.92, 0.89, 0.82] }, parts: [box([0.22, 0.09, 0.28], [0, 0, 0], 'meat'), box([0.23, 0.1, 0.05], [0, 0, 0.11], 'fat'), box([0.05, 0.05, 0.12], [0.03, 0, -0.19], 'bone'), box([0.08, 0.07, 0.05], [0.03, 0, -0.26], 'bone')] },
  [ITEM_COOKED]: { palette: { meat: [0.45, 0.26, 0.13], fat: [0.75, 0.56, 0.32], bone: [0.92, 0.89, 0.82] }, parts: [box([0.22, 0.09, 0.28], [0, 0, 0], 'meat'), box([0.23, 0.1, 0.05], [0, 0, 0.11], 'fat'), box([0.05, 0.05, 0.12], [0.03, 0, -0.19], 'bone'), box([0.08, 0.07, 0.05], [0.03, 0, -0.26], 'bone')] },
  [ITEM_FISH]: { palette: { s: [0.55, 0.62, 0.6], b: [0.86, 0.88, 0.85] }, parts: [box([0.07, 0.14, 0.32], [0, 0, 0], 's', 'b'), box([0.02, 0.14, 0.1], [0, 0, 0.2], 's')] },
  [ITEM_COOKED_FISH]: { palette: { s: [0.66, 0.44, 0.22], b: [0.78, 0.56, 0.32] }, parts: [box([0.07, 0.14, 0.32], [0, 0, 0], 's', 'b'), box([0.02, 0.14, 0.1], [0, 0, 0.2], 's')] },
  [ITEM_COAL]: { palette: { c: [0.1, 0.1, 0.1] }, parts: [box([0.16, 0.13, 0.15], [0, 0, 0], 'c', null, { r: [0.4, 0.5, 0.2] })] },
};
for (const k in ITEM_MODELS) { const pm = ITEM_MODELS[k]; for (const c in pm.palette) pm.palette[c] = srgb2lin(pm.palette[c]); }
for (const t in MOB_DEFS) {
  const d = MOB_DEFS[t];
  d.type = t;
  for (const p of d.parts) if (p.a === 'head') p.pv = d.head;
  d.linPalette = {};
  for (const c in d.palette) d.linPalette[c] = srgb2lin(d.palette[c]);
  d.linVariants = {};
  for (const v in d.variants || {}) {
    d.linVariants[v] = Object.assign({}, d.linPalette);
    for (const c in d.variants[v]) d.linVariants[v][c] = srgb2lin(d.variants[v][c]);
  }
}

// ---- creatures ---------------------------------------------------------
let MOB_SEQ = 0;
class Mob {
  constructor(type, x, y, z, variant) {
    const d = this.d = MOB_DEFS[type];
    this.type = type; this.id = ++MOB_SEQ;
    this.pos = [x, y, z]; this.vel = [0, 0, 0];
    this.yaw = Math.random() * Math.PI * 2; this.tYaw = this.yaw; this.pitch = 0;
    this.hp = d.hp; this.state = 'idle'; this.timer = 1 + Math.random() * 3;
    this.phase = Math.random() * 6; this.amp = 0; this.headPitch = 0; this.headYaw = 0;
    this.hurtT = 0; this.deadT = -1; this.cd = 0; this.provoked = 0; this.fleeFrom = null;
    this.onGround = false; this.inWater = false; this.male = Math.random() < 0.5;
    this.palette = (variant && d.linVariants[variant]) || d.linPalette;
    this.voiceT = 4 + Math.random() * 20; this.target = null; this.light = [15, 0];
  }
}

function entSolid(w, x0, y0, z0, x1, y1, z1) {
  for (let y = Math.floor(y0); y <= Math.floor(y1 - 1e-7); y++)
    for (let z = Math.floor(z0); z <= Math.floor(z1 - 1e-7); z++)
      for (let x = Math.floor(x0); x <= Math.floor(x1 - 1e-7); x++)
        if (w.solidAt(x, y, z)) return true;
  return false;
}
function entOverlap(w, m, p) { const r = m.d.hw; return entSolid(w, p[0] - r, p[1], p[2] - r, p[0] + r, p[1] + m.d.h, p[2] + r); }
function entMoveAxis(w, m, a, d) {
  const p = m.pos, r = m.d.hw, H = m.d.h;
  p[a] += d;
  if (!entOverlap(w, m, p)) return false;
  if (a === 1) p[1] = d > 0 ? Math.floor(p[1] + H) - H - 1e-4 : Math.floor(p[1]) + 1 + 1e-4;
  else p[a] = d > 0 ? Math.floor(p[a] + r) - r - 1e-4 : Math.floor(p[a] - r) + 1 + r + 1e-4;
  if (entOverlap(w, m, p)) p[a] -= d;
  return true;
}
function entPhysics(w, m, dt) {
  const v = m.vel;
  m.inWater = w.get(Math.floor(m.pos[0]), Math.floor(m.pos[1] + m.d.h * 0.4), Math.floor(m.pos[2])) === B.WATER;
  if (m.inWater) { v[1] += (m.deadT < 0 ? 3 : -4) * dt; v[1] = clamp(v[1], -2, 2.2); v[1] *= 1 - Math.min(1, 1.5 * dt); }
  else v[1] = Math.max(v[1] - GRAVITY * dt, -50);
  const steps = Math.max(1, Math.ceil(Math.max(Math.abs(v[0]), Math.abs(v[1]), Math.abs(v[2])) * dt / 0.3));
  const sdt = dt / steps;
  let hitH = false;
  for (let s = 0; s < steps; s++) {
    if (entMoveAxis(w, m, 0, v[0] * sdt)) { hitH = true; v[0] = 0; }
    if (entMoveAxis(w, m, 2, v[2] * sdt)) { hitH = true; v[2] = 0; }
    const dy = v[1] * sdt;
    if (entMoveAxis(w, m, 1, dy)) { if (dy < 0) m.onGround = true; v[1] = 0; }
    else if (dy !== 0) m.onGround = false;
  }
  return hitH;
}
function angTo(a, b, rate) {
  let d = ((b - a + Math.PI) % (Math.PI * 2) + Math.PI * 2) % (Math.PI * 2) - Math.PI;
  return a + clamp(d, -rate, rate);
}
const yawToward = (from, to) => Math.atan2(-(to[0] - from[0]), -(to[2] - from[2]));

const Mobs = {
  list: [], spawnT: 0, enabled: true, hostile: true,
  inst: new Float32Array(INST_FLOATS * 1600), handInst: new Float32Array(INST_FLOATS * 16),
  onAttackPlayer: null, onDeath: null, onSound: null,
  clear() { this.list.length = 0; },
  count(pred) { let n = 0; for (const m of this.list) if (m.deadT < 0 && pred(m)) n++; return n; },

  update(dt, w, player, env, creative) {
    if (!this.enabled) { this.list.length = 0; return; }
    const pp = player.pos;
    for (let i = this.list.length - 1; i >= 0; i--) {
      const m = this.list[i], d = m.d;
      const dx = m.pos[0] - pp[0], dz = m.pos[2] - pp[2], dist = Math.hypot(dx, m.pos[1] - pp[1], dz);
      // Despawn far away, and predators that stay out after dawn.
      if (dist > 110 || (d.night && env.day > 0.7 && dist > 28 && m.provoked <= 0) || (!w.chunkAt(Math.floor(m.pos[0]), Math.floor(m.pos[2])))) { this.list.splice(i, 1); continue; }
      if (!w.chunkAt(Math.floor(m.pos[0]), Math.floor(m.pos[2])).mesh) continue;
      m.light = w.lightAt(Math.floor(m.pos[0]), Math.floor(m.pos[1] + 0.5), Math.floor(m.pos[2]));
      if (d.ai === 'fish') m.light = [Math.min(15, m.light[0] + 2), m.light[1]]; // scales catch light under water
      m.hurtT = Math.max(0, m.hurtT - dt * 3); m.cd -= dt; m.provoked -= dt; m.timer -= dt;
      if (m.deadT >= 0) {
        m.deadT += dt;
        m.vel[0] *= 1 - Math.min(1, 4 * dt); m.vel[2] *= 1 - Math.min(1, 4 * dt);
        entPhysics(w, m, dt);
        if (m.deadT > 1.3) { this.list.splice(i, 1); if (this.onDeath) this.onDeath(m); }
        continue;
      }
      if (d.ai === 'fish') { this.fish(dt, w, m, player, dist); continue; }
      let want = 0, rate = 2.5;
      const plAlive = !player.dead && !creative;
      // --- choose what to do ---
      if (d.ai === 'prey') {
        let threat = null;
        if (m.provoked > 0 && m.fleeFrom) threat = m.fleeFrom;
        else if (dist < d.fear && !player.dead && (player.sprint || dist < d.fear * 0.45) && !player.sneak) threat = pp;
        else for (const o of this.list) {
          if (o.d.ai === 'predator' && o.deadT < 0 && Math.hypot(o.pos[0] - m.pos[0], o.pos[2] - m.pos[2]) < 11) { threat = o.pos; break; }
        }
        if (threat) { m.state = 'flee'; m.tYaw = yawToward(threat, m.pos) + Math.sin(m.id + performance.now() * 0.0007) * 0.5; want = d.run; rate = 7; }
      } else if (d.ai === 'neutral') {
        if (m.provoked > 0 && plAlive) m.target = player; else m.target = null;
      } else if (d.ai === 'predator') {
        const awake = m.provoked > 0 || (d.night ? env.night > 0.35 : m.light[0] < 6);
        m.target = null;
        if (awake && this.hostile && plAlive && dist < d.aggro) m.target = player;
        else if (awake && d.night) {
          let best = 16;
          for (const o of this.list) if (o.d.ai === 'prey' && o.deadT < 0) { const e = Math.hypot(o.pos[0] - m.pos[0], o.pos[2] - m.pos[2]); if (e < best) { best = e; m.target = o; } }
        }
        if (!awake && dist < 9 && !player.dead) { m.state = 'flee'; m.tYaw = yawToward(pp, m.pos); want = d.walk * 1.6; }
        if (m.hp < d.hp * 0.35 && m.provoked > 0) { m.target = null; m.state = 'flee'; m.tYaw = yawToward(pp, m.pos); want = d.run * 0.9; rate = 6; }
      }
      if (m.target) {
        const t = m.target.pos, td = Math.hypot(t[0] - m.pos[0], t[2] - m.pos[2]), tdy = Math.abs(t[1] - m.pos[1]);
        if (m.state !== 'chase' && this.onSound && d.voice) this.onSound(d.voice === 'wolf' ? 'wolf_growl' : d.voice, m.pos);
        m.state = 'chase'; m.tYaw = yawToward(m.pos, t); rate = 8;
        want = td < d.reach * 0.7 ? 0 : d.run;
        if (td < d.reach && tdy < 1.6 && m.cd <= 0) {
          m.cd = 1.2 + Math.random() * 0.5;
          const kx = (t[0] - m.pos[0]) / (td || 1), kz = (t[2] - m.pos[2]) / (td || 1);
          if (m.target === player) { if (this.onAttackPlayer) this.onAttackPlayer(m, d.dmg, [kx, kz]); }
          else this.hurt(m.target, d.dmg, m.pos, false);
          if (this.onSound && d.voice) this.onSound(d.voice === 'wolf' ? 'wolf_bite' : d.voice, m.pos);
        }
      } else if (m.state === 'chase') { m.state = 'idle'; m.timer = 1; }
      if (want === 0 && m.state !== 'chase') {
        if (m.state === 'flee') { m.state = 'idle'; m.timer = 1 + Math.random() * 2; }
        if (m.timer <= 0) {
          const r = Math.random();
          if (r < 0.35) { m.state = 'idle'; m.timer = 2 + Math.random() * 4; }
          else if (r < 0.6 && d.graze) { m.state = 'graze'; m.timer = 3 + Math.random() * 5; }
          else { m.state = 'walk'; m.timer = 2 + Math.random() * 4; m.tYaw = m.yaw + (Math.random() - 0.5) * 3; }
        }
        if (m.state === 'walk') want = d.walk;
      }
      // --- look before stepping off a cliff or into water ---
      if (want > 0 && m.onGround) {
        const fx = -Math.sin(m.tYaw), fz = -Math.cos(m.tYaw);
        const ax = Math.floor(m.pos[0] + fx * (d.hw + 0.8)), az = Math.floor(m.pos[2] + fz * (d.hw + 0.8)), y0 = Math.floor(m.pos[1] + 0.01);
        let drop = 0;
        while (drop < 5 && !w.solidAt(ax, y0 - 1 - drop, az)) drop++;
        const wet = w.get(ax, y0 - drop, az) === B.WATER || w.get(ax, y0 - 1 - drop, az) === B.WATER;
        const maxDrop = m.state === 'chase' || m.state === 'flee' ? 4 : d.climber ? 3 : 2;
        if (drop > maxDrop || (wet && m.state === 'walk')) {
          if (m.state === 'walk') { m.tYaw += Math.PI * (0.6 + Math.random() * 0.8); want = 0; }
          else if (drop > 4) want = 0;
        }
      }
      m.yaw = angTo(m.yaw, m.tYaw, rate * dt);
      const fx = -Math.sin(m.yaw), fz = -Math.cos(m.yaw);
      const k = Math.min(1, (m.onGround ? 10 : m.inWater ? 3 : 1.5) * dt);
      m.vel[0] += (fx * want - m.vel[0]) * k; m.vel[2] += (fz * want - m.vel[2]) * k;
      if (d.hop && want > 0 && m.onGround) m.vel[1] = want > 3 ? 5.2 : 4.0;
      const hitH = entPhysics(w, m, dt);
      if (hitH && want > 0 && (m.onGround || m.inWater)) {
        const fy = Math.floor(m.pos[1] + 0.01), ax = Math.floor(m.pos[0] + fx * (d.hw + 0.4)), az = Math.floor(m.pos[2] + fz * (d.hw + 0.4));
        if (!w.solidAt(ax, fy + 1, az) && !w.solidAt(ax, fy + Math.ceil(d.h) + 1, az)) m.vel[1] = 7.0;
        else if (m.state === 'walk') m.tYaw += Math.PI * 0.7;
      }
      // --- animation ---
      const sp = Math.hypot(m.vel[0], m.vel[2]);
      m.phase += sp * dt * d.stride;
      m.amp += (Math.min(1, sp / 2.5) - m.amp) * Math.min(1, dt * 6);
      const hp = m.state === 'graze' ? -0.75 : 0;
      m.headPitch += (hp - m.headPitch) * Math.min(1, dt * 3);
      const look = m.state === 'idle' && dist < 12 ? clamp(angTo(0, yawToward(m.pos, pp) - m.yaw, 9), -0.8, 0.8) : 0;
      m.headYaw += (look - m.headYaw) * Math.min(1, dt * 3);
      m.voiceT -= dt;
      if (m.voiceT < 0) {
        m.voiceT = 8 + Math.random() * 22;
        if (d.voice && dist < 44 && this.onSound) {
          if (d.voice === 'wolf') { if (env.night > 0.4 && Math.random() < 0.5) this.onSound('wolf_howl', m.pos); }
          else if (m.state !== 'flee') this.onSound(d.voice, m.pos);
        }
      }
    }
  },

  fish(dt, w, m, player, dist) {
    const d = m.d, inW = w.get(Math.floor(m.pos[0]), Math.floor(m.pos[1] + 0.1), Math.floor(m.pos[2])) === B.WATER;
    if (!inW) {
      m.vel[1] = Math.max(m.vel[1] - GRAVITY * dt, -20);
      if (m.onGround && Math.random() < dt * 3) { m.vel[1] = 3; m.yaw += (Math.random() - 0.5) * 2; }
      entPhysics(w, m, dt);
      m.hp -= dt * 0.4; m.phase += dt * 20; m.amp = 1;
      if (m.hp <= 0) m.deadT = 0;
      return;
    }
    let speed = d.walk;
    if (dist < 5 && !player.dead) { m.tYaw = yawToward(player.pos, m.pos); speed = d.run; m.timer = 1.5; }
    else if (m.timer <= 0) { m.timer = 1.5 + Math.random() * 4; m.tYaw = m.yaw + (Math.random() - 0.5) * 2.5; m.tPitch = (Math.random() - 0.5) * 0.6; }
    m.yaw = angTo(m.yaw, m.tYaw, 3 * dt);
    m.pitch += ((m.tPitch || 0) - m.pitch) * Math.min(1, dt * 2);
    const cp = Math.cos(m.pitch), v = [-Math.sin(m.yaw) * cp * speed, Math.sin(m.pitch) * speed, -Math.cos(m.yaw) * cp * speed];
    const nx = m.pos[0] + v[0] * dt * 4, ny = m.pos[1] + 0.1 + v[1] * dt * 4, nz = m.pos[2] + v[2] * dt * 4;
    if (w.get(Math.floor(nx), Math.floor(ny), Math.floor(nz)) !== B.WATER || w.get(Math.floor(nx), Math.floor(ny + 0.35), Math.floor(nz)) !== B.WATER) {
      m.tYaw = m.yaw + Math.PI * (0.7 + Math.random() * 0.6); m.tPitch = -(m.tPitch || 0) - 0.1; m.yaw = angTo(m.yaw, m.tYaw, 6 * dt);
      m.vel = [0, 0, 0];
    } else {
      m.vel = v;
      for (let a = 0; a < 3; a++) m.pos[a] += v[a] * dt;
    }
    m.phase += speed * dt * d.stride; m.amp = 1;
  },

  hurt(m, dmg, fromPos, byPlayer) {
    if (m.deadT >= 0) return;
    m.hp -= dmg; m.hurtT = 1; m.provoked = 10; m.fleeFrom = fromPos.slice();
    const dx = m.pos[0] - fromPos[0], dz = m.pos[2] - fromPos[2], l = Math.hypot(dx, dz) || 1;
    m.vel[0] += dx / l * 5.5; m.vel[2] += dz / l * 5.5; if (m.onGround || m.inWater) m.vel[1] = 4.5;
    m.killedByPlayer = byPlayer;
    if (m.d.ai === 'prey' || m.d.ai === 'fish') m.timer = 6;
    if (m.hp <= 0) m.deadT = 0;
    if (this.onSound) this.onSound(m.hp <= 0 ? 'die_' + m.type : 'hurt_' + m.type, m.pos);
  },

  raycast(o, d, maxD) {
    let best = null;
    for (const m of this.list) {
      if (m.deadT >= 0) continue;
      const r = m.d.hw + 0.05;
      const lo = [m.pos[0] - r, m.pos[1], m.pos[2] - r], hi = [m.pos[0] + r, m.pos[1] + m.d.h, m.pos[2] + r];
      let t0 = 0, t1 = maxD;
      for (let a = 0; a < 3; a++) {
        if (Math.abs(d[a]) < 1e-9) { if (o[a] < lo[a] || o[a] > hi[a]) { t0 = 1; t1 = 0; break; } continue; }
        let ta = (lo[a] - o[a]) / d[a], tb = (hi[a] - o[a]) / d[a];
        if (ta > tb) { const q = ta; ta = tb; tb = q; }
        t0 = Math.max(t0, ta); t1 = Math.min(t1, tb);
        if (t0 > t1) break;
      }
      if (t0 <= t1 && (!best || t0 < best.t)) best = { mob: m, t: t0 };
    }
    return best;
  },

  // ---- spawning ----------------------------------------------------------
  spawnTick(w, player, env, renderDist, look) {
    if (!this.enabled) return;
    const passive = this.count(m => m.d.ai === 'prey' || m.d.ai === 'neutral');
    const wolves = this.count(m => m.type === 'wolf'), bears = this.count(m => m.type === 'bear'), fish = this.count(m => m.type === 'fish');
    const rmax = Math.min(renderDist * 16 - 10, 76);
    if (passive < 22) this.trySurface(w, player, env, rmax, look, false);
    if (this.hostile && env.night > 0.5 && wolves < 6 && Math.random() < 0.3) this.trySurface(w, player, env, rmax, look, true);
    if (this.hostile && bears < 2 && Math.random() < 0.15) this.tryCave(w, player, look);
    if (fish < 14 && Math.random() < 0.5) this.tryWater(w, player, rmax, look);
  },
  pickPoint(player, rmin, rmax, look, hidden) {
    for (let k = 0; k < 6; k++) {
      const a = Math.random() * Math.PI * 2, r = rmin + Math.random() * (rmax - rmin);
      const dx = Math.cos(a), dz = Math.sin(a);
      if (r < (hidden || 48) && dx * look[0] + dz * look[2] > 0.45) continue; // not in plain view
      return [Math.floor(player.pos[0] + dx * r), Math.floor(player.pos[2] + dz * r)];
    }
    return null;
  },
  ready(w, x, z) { const c = w.chunkAt(x, z); return c && c.mesh; },
  groundAt(w, x, z) {
    for (let y = CH - 2; y > 1; y--) { const b = w.get(x, y, z); if (SOLID[b] || b === B.WATER) return [y, b]; }
    return null;
  },
  fits(w, d, x, y, z) {
    const r = d.hw;
    return !entSolid(w, x + 0.5 - r, y, z + 0.5 - r, x + 0.5 + r, y + d.h, z + 0.5 + r);
  },
  trySurface(w, player, env, rmax, look, hunters) {
    const pt = this.pickPoint(player, hunters ? 30 : 24, Math.max(rmax, 32), look);
    if (!pt || !this.ready(w, pt[0], pt[1])) return;
    const g = this.groundAt(w, pt[0], pt[1]);
    if (!g) return;
    const [y, b] = g;
    if (![B.GRASS, B.SNOW, B.SAND, B.DIRT, B.GRAVEL, B.STONE].includes(b)) return;
    if (w.lightAt(pt[0], y + 1, pt[1])[0] < 12) return;
    const col = w.column(pt[0], pt[1], {});
    let type, n, variant = null;
    if (hunters) { if (col.biome === BIOME.DESERT) return; type = 'wolf'; n = 2 + (Math.random() * 2 | 0); }
    else {
      const r = Math.random();
      if (col.h > SEA + 34 || (b === B.STONE)) { type = 'goat'; n = 2 + (Math.random() * 2 | 0); }
      else if (col.biome === BIOME.DESERT) { type = 'rabbit'; n = 1 + (Math.random() * 2 | 0); variant = 'sand'; }
      else if (col.biome === BIOME.SNOWY) { if (r < 0.65) { type = 'rabbit'; variant = 'snow'; n = 1 + (Math.random() * 3 | 0); } else { type = 'goat'; n = 2; } }
      else if (col.biome === BIOME.FOREST) { if (r < 0.45) { type = 'deer'; n = 2 + (Math.random() * 3 | 0); } else if (r < 0.75) { type = 'boar'; n = 1 + (Math.random() * 3 | 0); } else { type = 'rabbit'; n = 1 + (Math.random() * 3 | 0); } }
      else { if (r < 0.5) { type = 'deer'; n = 2 + (Math.random() * 4 | 0); } else if (r < 0.68) { type = 'boar'; n = 1 + (Math.random() * 2 | 0); } else { type = 'rabbit'; n = 1 + (Math.random() * 3 | 0); } }
    }
    const d = MOB_DEFS[type];
    for (let i = 0; i < n; i++) {
      const x = pt[0] + Math.round((Math.random() - 0.5) * 6), z = pt[1] + Math.round((Math.random() - 0.5) * 6);
      if (!this.ready(w, x, z)) continue;
      const gg = this.groundAt(w, x, z);
      if (!gg || gg[1] === B.WATER || !SOLID[gg[1]]) continue;
      if (!this.fits(w, d, x, gg[0] + 1, z)) continue;
      this.list.push(new Mob(type, x + 0.5, gg[0] + 1.01, z + 0.5, variant));
    }
  },
  tryCave(w, player, look) {
    const pt = this.pickPoint(player, 14, 40, look);
    if (!pt || !this.ready(w, pt[0], pt[1])) return;
    const g = this.groundAt(w, pt[0], pt[1]);
    if (!g) return;
    const d = MOB_DEFS.bear;
    for (let y = g[0] - 6; y > 5; y--) {
      if (!w.solidAt(pt[0], y - 1, pt[1]) || w.solidAt(pt[0], y, pt[1]) || w.get(pt[0], y, pt[1]) === B.WATER) continue;
      const [sky, blk] = w.lightAt(pt[0], y, pt[1]);
      if (sky > 2 || blk > 4) continue;
      if (!this.fits(w, d, pt[0], y, pt[1])) continue;
      if (Math.abs(y - player.pos[1]) > 24) return;
      this.list.push(new Mob('bear', pt[0] + 0.5, y + 0.01, pt[1] + 0.5));
      return;
    }
  },
  tryWater(w, player, rmax, look) {
    const pt = this.pickPoint(player, 8, Math.max(20, Math.min(rmax, 48)), look, 14);
    if (!pt || !this.ready(w, pt[0], pt[1])) return;
    if (w.get(pt[0], SEA, pt[1]) !== B.WATER || w.get(pt[0], SEA - 3, pt[1]) !== B.WATER) return;
    const n = 3 + (Math.random() * 4 | 0), variant = Math.random() < 0.3 ? 'gold' : null, yaw = Math.random() * 6.28;
    for (let i = 0; i < n; i++) {
      const x = pt[0] + (Math.random() - 0.5) * 3, z = pt[1] + (Math.random() - 0.5) * 3, y = SEA - 1.5 - Math.random() * 1.5;
      if (w.get(Math.floor(x), Math.floor(y), Math.floor(z)) !== B.WATER) continue;
      const f = new Mob('fish', x, y, z, variant); f.yaw = f.tYaw = yaw;
      this.list.push(f);
    }
  },

  // ---- drawing -------------------------------------------------------------
  instances(cam, maxDist, night) {
    const out = this.inst, max = out.length / INST_FLOATS, base = new Float32Array(16);
    let n = 0;
    for (const m of this.list) {
      const dx = m.pos[0] - cam[0], dz = m.pos[2] - cam[2];
      if (dx * dx + dz * dz > maxDist * maxDist) continue;
      const d = m.d;
      base.fill(0); base[0] = base[5] = base[10] = base[15] = 1;
      const bob = d.hop ? 0 : Math.abs(Math.sin(m.phase)) * 0.035 * m.amp;
      mTr(base, m.pos[0], m.pos[1] + bob, m.pos[2]);
      mRy(base, m.yaw);
      if (d.ai === 'fish') { mTr(base, 0, 0.11, 0); mRx(base, m.pitch); mTr(base, 0, -0.11, 0); }
      if (m.deadT >= 0) {
        const t = Math.min(1, m.deadT * 2.5);
        mTr(base, d.hw * t, 0, 0); mRz(base, -t * Math.PI / 2); mTr(base, -d.hw * t * 0.3, 0, 0);
      }
      const ph = m.phase, amp = m.amp * (d.hop ? 0.3 : 0.65);
      const anim = a => {
        switch (a) {
          case 'fl': case 'br': return [Math.sin(ph) * amp, 0, 0];
          case 'fr': case 'bl': return [-Math.sin(ph) * amp, 0, 0];
          case 'head': return [m.headPitch + (m.state === 'chase' ? 0.15 : 0), m.headYaw, 0];
          case 'tail': return [0, Math.sin(performance.now() * 0.006 + m.id) * (m.state === 'chase' ? 0.15 : 0.35), 0];
          case 'fin': return [0, Math.sin(ph * 2) * 0.6, 0];
        }
        return null;
      };
      const light = [m.light[0] / 15, m.light[1] / 15, m.hurtT];
      n = writeParts(out, n, max, base, d.parts, m.palette, anim, light, { male: m.male && m.type === 'deer' });
    }
    return n;
  },
};
