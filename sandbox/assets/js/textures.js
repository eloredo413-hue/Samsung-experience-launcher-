'use strict';
// Procedural block textures: colour (sRGB) plus a height field turned into a
// normal map, so blocks catch the light like real surfaces.

const TS = 128;
const tn = [tileNoise(11), tileNoise(23), tileNoise(37), tileNoise(51), tileNoise(67), tileNoise(83)];
const pxr = (u, v, s) => ihash(Math.floor(u * TS), Math.floor(v * TS), 5, s || 99);

function setc(o, r, g, b, a, h) { o[0] = r; o[1] = g; o[2] = b; o[3] = a; o[4] = h; }

function texStone(u, v, o) {
  const b = tfbm(tn[0], u, v, 4, 4, 5), f = tfbm(tn[5], u, v, 16, 16, 3);
  const r = 1 - Math.abs(tfbm(tn[1], u, v, 3, 3, 4) * 2 - 1);
  const crack = smoothstep(0.955, 0.985, r);
  const s = pxr(u, v);
  const m = tfbm(tn[4], u, v, 2, 2, 2);
  let c = 0.4 + (b - 0.5) * 0.55 + (f - 0.5) * 0.3 + (s - 0.5) * 0.09;
  c *= 1 - crack * 0.35;
  c = clamp(c, 0, 1) * 255;
  setc(o, c * (0.99 + m * 0.03), c * 0.985, c * (0.96 + (1 - m) * 0.05), 1, b * 0.6 + f * 0.3 - crack * 0.4 + s * 0.06);
}
function texDirt(u, v, o) {
  const b = tfbm(tn[2], u, v, 6, 6, 5), s = pxr(u, v);
  const w = worley(u, v, 12, 12, 5, 0.9);
  const peb = w[2] > 0.78 ? smoothstep(0.2, 0.13, w[0]) * 0.6 : 0;
  const k = 0.78 + (b - 0.5) * 1.0 + (s - 0.5) * 0.16;
  let r = 112 * k, g = 80 * k, bl = 56 * k;
  if (peb > 0) { const pg = 0.7 + (w[2] - 0.78) * 1.5; r = lerp(r, 118 * pg, peb); g = lerp(g, 104 * pg, peb); bl = lerp(bl, 88 * pg, peb); }
  setc(o, r, g, bl, 1, b * 0.6 + peb * 0.4 * (1 - w[0] * 3) + s * 0.1);
}
function texGrassTop(u, v, o) {
  const b = tfbm(tn[3], u, v, 5, 5, 4), f = tfbm(tn[4], u, v, 16, 16, 2), s = pxr(u, v);
  const t = clamp(b * 0.55 + f * 0.45 + (s - 0.5) * 0.4, 0, 1);
  let r = lerp(40, 108, t), g = lerp(72, 146, t), bl = lerp(24, 54, t);
  if (s > 0.986) { r = 140; g = 146; bl = 72; }
  setc(o, r, g, bl, 1, t);
}
const _t = [0, 0, 0, 0, 0];
function texGrassSide(u, v, o, top, depth, jag) {
  texDirt(u, v, o);
  const j = jag === undefined ? 0.1 : jag;
  const edge = (depth || 0.15) + tfbm(tn[1], u, 0.5, 8, 1, 3) * 0.14 + (ihash(Math.floor(u * TS), 0, 9, 3) - 0.5) * j;
  if (v < edge) {
    (top || texGrassTop)(u, v, _t);
    const sh = 1 - 0.22 * (v / edge);
    setc(o, _t[0] * sh, _t[1] * sh, _t[2] * sh, 1, 0.8 + _t[4] * 0.2);
  } else if (v < edge + 0.035) {
    o[0] *= 0.72; o[1] *= 0.72; o[2] *= 0.72; o[4] *= 0.6;
  }
}
function texSand(u, v, o) {
  const b = tfbm(tn[0], u, v, 8, 8, 4), s = pxr(u, v);
  const rip = Math.sin((v * 6 + tfbm(tn[1], u, v, 3, 3, 3) * 2.2) * Math.PI * 2) * 0.5 + 0.5;
  const k = 0.9 + (b - 0.5) * 0.3 + (s - 0.5) * 0.2 + rip * 0.05;
  setc(o, 219 * k, 201 * k, 155 * k, 1, rip * 0.35 + s * 0.35 + b * 0.3);
}
function texGravel(u, v, o) {
  const w = worley(u, v, 10, 10, 8, 1.0), s = pxr(u, v);
  const dome = clamp(1 - w[0] * 1.6, 0, 1), gap = smoothstep(0.0, 0.12, w[1] - w[0]);
  const base = 0.36 + w[2] * 0.34;
  const k = base * (0.6 + 0.4 * dome) * (0.5 + 0.5 * gap) + (s - 0.5) * 0.06;
  const warm = ihash(Math.floor(w[2] * 1000), 0, 0, 4);
  setc(o, 255 * k * (0.98 + warm * 0.06), 255 * k, 255 * k * (1.02 - warm * 0.06), 1, dome * gap);
}
function texBark(u, v, o, col) {
  const g = tfbm(tn[2], u, v, 10, 2, 4), f = tfbm(tn[3], u, v, 24, 4, 2), s = pxr(u, v);
  const groove = smoothstep(0.4, 0.56, g);
  const k = (0.38 + 0.62 * groove) * (0.86 + 0.28 * f) + (s - 0.5) * 0.07;
  setc(o, col[0] * k, col[1] * k, col[2] * k, 1, groove * 0.8 + f * 0.2);
}
function texLogTop(u, v, o, bark, wood) {
  const dx = u - 0.5, dy = v - 0.5, d = Math.sqrt(dx * dx + dy * dy);
  const w = tfbm(tn[0], u, v, 4, 4, 3);
  if (d > 0.43 + (w - 0.5) * 0.05) { texBark(u, v, o, bark); return; }
  const ring = Math.sin((d * 24 + w * 1.4) * Math.PI * 2) * 0.5 + 0.5;
  const k = 0.84 + ring * 0.16 - d * 0.3 + (pxr(u, v) - 0.5) * 0.06;
  setc(o, wood[0] * k, wood[1] * k, wood[2] * k, 1, ring * 0.35 + (d > 0.41 ? -0.3 : 0));
}
function texLeaves(u, v, o, c0, c1, seed) {
  setc(o, 0, 0, 0, 0, 0);
  for (let layer = 0; layer < 3; layer++) {
    const g = 5 + layer * 2;
    const w = worley((u + layer * 0.37) % 1, (v + layer * 0.61) % 1, g, g, seed + layer * 7, 1.0);
    const ang = w[2] * Math.PI * 2, ca = Math.cos(ang), sa = Math.sin(ang);
    const lx = -(w[3] * ca + w[4] * sa), ly = w[3] * sa - w[4] * ca;
    const d = Math.sqrt((lx / 0.52) * (lx / 0.52) + (ly / (0.25 * (1 - 0.35 * lx))) * (ly / (0.25 * (1 - 0.35 * lx))));
    if (d >= 1) continue;
    const vein = Math.abs(ly) < 0.018 ? 0.82 : 1;
    const k = (0.55 + layer * 0.17) * (0.8 + 0.2 * (1 - d)) * vein + (pxr(u, v) - 0.5) * 0.06;
    const t = ihash(Math.floor(w[2] * 9973), layer, 0, seed);
    setc(o, lerp(c0[0], c1[0], t) * k, lerp(c0[1], c1[1], t) * k, lerp(c0[2], c1[2], t) * k, 1, layer * 0.3 + (1 - d) * 0.35);
  }
}
function texPineNeedles(u, v, o) {
  setc(o, 0, 0, 0, 0, 0);
  for (let layer = 0; layer < 4; layer++) {
    const g = 4 + layer;
    const w = worley((u + layer * 0.29) % 1, (v + layer * 0.53) % 1, g, g, 61 + layer * 5, 0.9);
    const ang = (w[2] - 0.5) * 1.6 + Math.PI / 2, ca = Math.cos(ang), sa = Math.sin(ang);
    const lx = -(w[3] * ca + w[4] * sa), ly = w[3] * sa - w[4] * ca;
    if (Math.abs(lx) > 0.55) continue;
    const reach = 0.42 * (1 - Math.abs(lx) / 0.62);
    const twig = Math.abs(ly) < 0.018;
    const needle = Math.abs(ly) < reach && (((lx + Math.abs(ly) * 0.9) * 18) % 1 + 1) % 1 < 0.42;
    if (!twig && !needle) continue;
    const k = (0.5 + layer * 0.16) * (twig ? 0.7 : 0.9 + 0.2 * (1 - Math.abs(ly) / 0.42)) + (pxr(u, v) - 0.5) * 0.1;
    if (twig) setc(o, 70 * k, 52 * k, 36 * k, 1, layer * 0.3);
    else setc(o, 34 * k, 70 * k, 46 * k, 1, layer * 0.3 + 0.2);
  }
}
function texPlanks(u, v, o) {
  const row = Math.floor(v * 4), fv = v * 4 - row, rid = ihash(row, 0, 3, 41);
  const uu = (u + rid) % 1;
  const grain = tfbm(tn[2], uu, v, 2, 24, 4), fine = tfbm(tn[3], u, v, 4, 64, 2);
  const seamV = smoothstep(0.0, 0.06, fv) * smoothstep(1.0, 0.94, fv);
  const seamU = Math.abs(uu - 0.5) < 0.007 ? 0.45 : 1;
  const k = (0.74 + (grain - 0.5) * 0.9 + fine * 0.1 + (rid - 0.5) * 0.18) * (0.4 + 0.6 * seamV) * seamU;
  setc(o, 172 * k, 128 * k, 80 * k, 1, seamV * 0.7 * seamU + grain * 0.3);
}
function texCobble(u, v, o) {
  const w = worley(u, v, 5, 5, 31, 0.85), s = pxr(u, v), b = tfbm(tn[0], u, v, 8, 8, 3);
  const stone = smoothstep(0.03, 0.13, w[1] - w[0]), dome = clamp(1 - w[0] * 1.25, 0, 1);
  const base = 0.4 + w[2] * 0.24;
  const k = lerp(0.2 + (b - 0.5) * 0.1, base * (0.68 + 0.32 * dome) + (b - 0.5) * 0.16, stone) + (s - 0.5) * 0.05;
  setc(o, 255 * k, 252 * k, 246 * k, 1, stone * (0.5 + 0.5 * dome) + b * 0.1);
}
function texGlass(u, v, o) {
  const e = Math.min(u, v, 1 - u, 1 - v);
  if (e < 2.5 / TS) { setc(o, 214, 230, 232, 0.9, 1); return; }
  const d = (u + v) % 1;
  const streak = (Math.abs(d - 0.32) < 0.025 || Math.abs(d - 0.4) < 0.012) && u < 0.75 && v < 0.75;
  if (streak) setc(o, 245, 250, 252, 0.4, 0.5);
  else setc(o, 200, 224, 230, 0.13, 0.5);
}
function texSnow(u, v, o) {
  const b = tfbm(tn[4], u, v, 6, 6, 4), s = pxr(u, v);
  const k = 0.86 + (b - 0.5) * 0.14;
  if (s > 0.994) setc(o, 250, 252, 255, 1, 1);
  else setc(o, 222 * k, 230 * k, 242 * k, 1, b);
}
function texBedrock(u, v, o) {
  const w = worley(u, v, 6, 6, 17, 1.0), b = tfbm(tn[1], u, v, 8, 8, 4), s = pxr(u, v);
  const k = 0.1 + w[2] * 0.3 * (1 - w[0]) + (b - 0.5) * 0.35 + (s - 0.5) * 0.1;
  const c = clamp(k, 0.03, 1) * 255;
  setc(o, c, c, c * 1.02, 1, w[2] * (1 - w[0]) + b * 0.5);
}
function texBlades(u, v, o, n, seed, col, maxH) {
  const t = 1 - v;
  setc(o, 0, 0, 0, 0, 0);
  for (let i = 0; i < n; i++) {
    const bx = 0.07 + i * (0.86 / (n - 1)) + (ihash(i, 0, 1, seed) - 0.5) * 0.06;
    const bh = maxH * (0.5 + ihash(i, 1, 1, seed) * 0.5);
    const lean = (ihash(i, 2, 1, seed) - 0.5) * 0.4;
    if (t > bh) continue;
    const tt = t / bh, cx = bx + lean * tt * tt, w = 0.034 * (1 - tt) + 0.005;
    if (Math.abs(u - cx) < w) {
      const sh = (0.5 + 0.5 * tt) * (0.85 + 0.3 * ihash(i, 3, 1, seed)) * (1 - 0.3 * Math.abs(u - cx) / w);
      setc(o, col[0] * sh, col[1] * sh, col[2] * sh, 1, tt);
    }
  }
}
function texFern(u, v, o) {
  const t = 1 - v; setc(o, 0, 0, 0, 0, 0);
  for (let i = 0; i < 3; i++) {
    const bx = 0.25 + i * 0.25, lean = (i - 1) * 0.28, len = 0.75 - Math.abs(i - 1) * 0.15;
    if (t > len) continue;
    const tt = t / len, cx = bx + lean * tt * tt;
    const dx = u - cx;
    const leaflet = (1 - tt) * 0.16 + 0.02;
    const onStem = Math.abs(dx) < 0.012;
    const seg = (tt * 14) % 1;
    const onLeaf = Math.abs(dx) < leaflet && Math.abs(seg - 0.5 - dx * 1.5 * Math.sign(dx)) < 0.3 - Math.abs(dx) / leaflet * 0.25;
    if (onStem || onLeaf) {
      const sh = 0.55 + 0.45 * tt + (pxr(u, v) - 0.5) * 0.1;
      setc(o, 52 * sh, 110 * sh, 36 * sh, 1, tt);
    }
  }
}
function texFlower(u, v, o, petal, centre) {
  const t = 1 - v;
  setc(o, 0, 0, 0, 0, 0);
  const sx = 0.5 + 0.035 * Math.sin(t * 7);
  if (t < 0.62 && Math.abs(u - sx) < 0.022) setc(o, 58, 110, 40, 1, 0.5);
  const lx = u - 0.5, ly = t - 0.24;
  if (Math.abs(ly - lx * 0.6) < 0.05 * (1 - Math.abs(lx) / 0.2) && Math.abs(lx) < 0.2) setc(o, 66, 124, 44, 1, 0.5);
  const hx = u - 0.5, hy = t - 0.72, d = Math.sqrt(hx * hx + hy * hy), a = Math.atan2(hy, hx);
  const pr = 0.19 * (0.72 + 0.28 * Math.abs(Math.cos(a * 2.5)));
  if (d < pr) {
    const k = 0.78 + 0.22 * (1 - d / pr) + (pxr(u, v) - 0.5) * 0.08;
    setc(o, petal[0] * k, petal[1] * k, petal[2] * k, 1, 1 - d / pr);
  }
  if (d < 0.055) setc(o, centre[0], centre[1], centre[2], 1, 1);
}
function texOre(u, v, o, col, seed) {
  texStone(u, v, o);
  const w = worley(u, v, 4, 4, seed, 0.8), b = tfbm(tn[2], u, v, 8, 8, 3);
  if (w[0] < 0.17 + (b - 0.5) * 0.22) {
    const k = 0.72 + (1 - w[0] * 4) * 0.35 + (pxr(u, v) - 0.5) * 0.25;
    setc(o, col[0] * k, col[1] * k, col[2] * k, 1, 0.95);
  }
}
function texClay(u, v, o) {
  const b = tfbm(tn[5], u, v, 4, 4, 4), s = pxr(u, v);
  const k = 0.92 + (b - 0.5) * 0.22 + (s - 0.5) * 0.04;
  setc(o, 158 * k, 164 * k, 176 * k, 1, b * 0.4);
}
function texBricks(u, v, o) {
  const row = Math.floor(v * 4), fv = v * 4 - row, uu = (u + (row % 2) * 0.5) % 1;
  const col = Math.floor(uu * 2), fu = uu * 2 - col;
  const id = ihash(col + row * 7, row, 4, 13), b = tfbm(tn[0], u, v, 8, 8, 3), s = pxr(u, v);
  if (fv < 0.1 || fu < 0.05) {
    const k = 0.8 + (b - 0.5) * 0.25;
    setc(o, 188 * k, 182 * k, 170 * k, 1, 0.05);
  } else {
    const k = 0.74 + id * 0.3 + (b - 0.5) * 0.35 + (s - 0.5) * 0.1;
    const edge = Math.min(fv - 0.1, 1 - fv, (fu - 0.05) * 0.5, (1 - fu) * 0.5);
    setc(o, 152 * k, 70 * k, 50 * k, 1, 0.6 + Math.min(edge * 6, 0.3) + b * 0.1);
  }
}
function texSandstoneTop(u, v, o) {
  const b = tfbm(tn[3], u, v, 5, 5, 4), s = pxr(u, v);
  const k = 0.92 + (b - 0.5) * 0.18 + (s - 0.5) * 0.08;
  setc(o, 222 * k, 204 * k, 156 * k, 1, b * 0.5);
}
function texSandstoneSide(u, v, o) {
  const band = tfbm(tn[1], u, v, 1, 8, 3), b = tfbm(tn[3], u, v, 6, 6, 3), s = pxr(u, v);
  let k = 0.86 + (band - 0.5) * 0.4 + (b - 0.5) * 0.12 + (s - 0.5) * 0.08;
  if (v < 0.08) k *= 1.05; else if (v > 0.88) k *= 0.88;
  setc(o, 218 * k, 196 * k, 148 * k, 1, band * 0.6 + b * 0.2);
}
function texStoneBrick(u, v, o) {
  const row = Math.floor(v * 2), fv = v * 2 - row, uu = (u + row * 0.5) % 1;
  texStone(uu, v, o);
  const id = ihash(row, Math.floor(uu * 1), 2, 77);
  const mortar = fv < 0.06 || uu < 0.03;
  if (mortar) { setc(o, 70, 70, 68, 1, 0); return; }
  const k = 0.94 + (id - 0.5) * 0.16;
  const edge = Math.min(fv - 0.06, 1 - fv, uu - 0.03, 1 - uu);
  o[0] *= k; o[1] *= k; o[2] *= k; o[4] = o[4] * 0.3 + 0.6 + Math.min(edge * 8, 0.25);
}
function texTorch(u, v, o) {
  const t = 1 - v;
  setc(o, 0, 0, 0, 0, 0);
  if (Math.abs(u - 0.5) < 0.055 && t < 0.62) { const k = 0.75 + (u - 0.5) * 3; setc(o, 118 * k, 84 * k, 50 * k, 1, 0.5); }
  if (t >= 0.56 && t < 0.68 && Math.abs(u - 0.5) < 0.07) setc(o, 255, 170, 70, 1, 1);
  const fx = (u - 0.5) / 0.075, fy = (t - 0.74) / 0.13;
  const fd = fx * fx + fy * fy;
  if (fd < 1) { const k = 1 - fd; setc(o, 255, 200 + 55 * k, 120 + 120 * k, 1, 1); }
}
function texWater(u, v, o) {
  const b = tfbm(tn[4], u, v, 4, 4, 3);
  setc(o, 40 + b * 30, 90 + b * 40, 150 + b * 40, 0.8, b);
}

const LAYER_GEN = [];
LAYER_GEN[L.STONE] = [texStone, 2.2];
LAYER_GEN[L.DIRT] = [texDirt, 2.0];
LAYER_GEN[L.GRASS_TOP] = [texGrassTop, 2.0];
LAYER_GEN[L.GRASS_SIDE] = [(u, v, o) => texGrassSide(u, v, o), 2.0];
LAYER_GEN[L.SAND] = [texSand, 1.2];
LAYER_GEN[L.GRAVEL] = [texGravel, 3.0];
LAYER_GEN[L.LOG_SIDE] = [(u, v, o) => texBark(u, v, o, [112, 84, 56]), 3.0];
LAYER_GEN[L.LOG_TOP] = [(u, v, o) => texLogTop(u, v, o, [112, 84, 56], [188, 150, 100]), 2.0];
LAYER_GEN[L.LEAVES] = [(u, v, o) => texLeaves(u, v, o, [40, 88, 28], [74, 124, 40], 21), 2.0];
LAYER_GEN[L.PLANKS] = [texPlanks, 2.4];
LAYER_GEN[L.COBBLE] = [texCobble, 3.2];
LAYER_GEN[L.GLASS] = [texGlass, 0.5];
LAYER_GEN[L.SNOW] = [texSnow, 1.0];
LAYER_GEN[L.SNOW_SIDE] = [(u, v, o) => texGrassSide(u, v, o, texSnow, 0.2, 0.02), 1.6];
LAYER_GEN[L.BEDROCK] = [texBedrock, 3.0];
LAYER_GEN[L.TALLGRASS] = [(u, v, o) => texBlades(u, v, o, 10, 77, [78, 128, 44], 0.95), 1.0];
LAYER_GEN[L.FLOWER_R] = [(u, v, o) => texFlower(u, v, o, [196, 36, 30], [40, 30, 20]), 1.0];
LAYER_GEN[L.FLOWER_Y] = [(u, v, o) => texFlower(u, v, o, [236, 196, 40], [190, 120, 30]), 1.0];
LAYER_GEN[L.COAL_ORE] = [(u, v, o) => texOre(u, v, o, [38, 36, 36], 91), 2.6];
LAYER_GEN[L.IRON_ORE] = [(u, v, o) => texOre(u, v, o, [200, 150, 112], 93), 2.6];
LAYER_GEN[L.CLAY] = [texClay, 1.0];
LAYER_GEN[L.BRICKS] = [texBricks, 3.0];
LAYER_GEN[L.SANDSTONE_TOP] = [texSandstoneTop, 1.2];
LAYER_GEN[L.SANDSTONE_SIDE] = [texSandstoneSide, 1.6];
LAYER_GEN[L.STONEBRICK] = [texStoneBrick, 3.0];
LAYER_GEN[L.TORCH] = [texTorch, 0.5];
LAYER_GEN[L.PINE_LOG] = [(u, v, o) => texBark(u, v, o, [86, 58, 42]), 3.2];
LAYER_GEN[L.PINE_LEAVES] = [texPineNeedles, 2.0];
LAYER_GEN[L.WATER] = [texWater, 0.5];
LAYER_GEN[L.FERN] = [texFern, 1.0];
LAYER_GEN[L.PINE_TOP] = [(u, v, o) => texLogTop(u, v, o, [86, 58, 42], [182, 140, 96]), 2.0];

// Generates all layers. Returns {albedo, normal, avg, canvases}.
async function generateTextures(progress) {
  const N = L.COUNT, P = TS * TS;
  const albedo = new Uint8Array(P * 4 * N), normal = new Uint8Array(P * 4 * N);
  const avg = [], canvases = [];
  const h = new Float32Array(P), o = [0, 0, 0, 0, 0];
  for (let l = 0; l < N; l++) {
    const [gen, bump] = LAYER_GEN[l];
    const base = l * P * 4;
    let ar = 0, ag = 0, ab = 0, an = 0;
    for (let y = 0; y < TS; y++) for (let x = 0; x < TS; x++) {
      gen((x + 0.5) / TS, (y + 0.5) / TS, o);
      const i = base + (y * TS + x) * 4;
      albedo[i] = clamp(o[0], 0, 255); albedo[i + 1] = clamp(o[1], 0, 255);
      albedo[i + 2] = clamp(o[2], 0, 255); albedo[i + 3] = clamp(o[3] * 255, 0, 255);
      h[y * TS + x] = o[4];
      if (o[3] > 0.5) { ar += albedo[i]; ag += albedo[i + 1]; ab += albedo[i + 2]; an++; }
    }
    an = Math.max(an, 1);
    const av = [ar / an, ag / an, ab / an];
    avg[l] = av;
    // Fill transparent texels with the average colour so mipmaps do not get dark fringes.
    for (let p = 0; p < P; p++) {
      const i = base + p * 4;
      if (albedo[i + 3] < 128) { albedo[i] = av[0]; albedo[i + 1] = av[1]; albedo[i + 2] = av[2]; }
    }
    for (let y = 0; y < TS; y++) for (let x = 0; x < TS; x++) {
      const hl = h[y * TS + ((x + TS - 1) % TS)], hr = h[y * TS + ((x + 1) % TS)];
      const hu = h[((y + TS - 1) % TS) * TS + x], hd = h[((y + 1) % TS) * TS + x];
      let nx = (hl - hr) * bump, ny = (hu - hd) * bump, nz = 1;
      const len = Math.hypot(nx, ny, nz); nx /= len; ny /= len; nz /= len;
      const i = base + (y * TS + x) * 4;
      normal[i] = (nx * 0.5 + 0.5) * 255; normal[i + 1] = (ny * 0.5 + 0.5) * 255;
      normal[i + 2] = (nz * 0.5 + 0.5) * 255; normal[i + 3] = 255;
    }
    const cv = document.createElement('canvas'); cv.width = cv.height = TS;
    const img = new ImageData(new Uint8ClampedArray(albedo.buffer, base, P * 4).slice(), TS, TS);
    // Restore real transparency for icons.
    for (let p = 0; p < P; p++) if (img.data[p * 4 + 3] < 128) img.data[p * 4 + 3] = 0;
    cv.getContext('2d').putImageData(img, 0, 0);
    canvases[l] = cv;
    if (progress) { progress((l + 1) / N); await new Promise(r => setTimeout(r, 0)); }
  }
  return { albedo, normal, avg, canvases };
}

// Inventory icons: an isometric cube for blocks, a flat sprite for plants.
function makeIcon(id, canvases, S) {
  const c = document.createElement('canvas'); c.width = c.height = S;
  const g = c.getContext('2d');
  g.imageSmoothingEnabled = true;
  if (id >= 100) { drawItemIcon(g, id, S); return c; }
  const b = BLOCKS[id];
  if (b.kind === K_PLANT || b.kind === K_TORCH) { g.drawImage(canvases[b.side], S * 0.08, S * 0.08, S * 0.84, S * 0.84); return c; }
  const face = (layer, ox, oy, ux, uy, vx, vy, shade) => {
    g.save(); g.setTransform(ux / TS, uy / TS, vx / TS, vy / TS, ox, oy);
    g.drawImage(canvases[layer], 0, 0);
    if (shade > 0) { g.fillStyle = `rgba(0,0,0,${shade})`; g.globalCompositeOperation = 'source-atop'; g.fillRect(0, 0, TS, TS); }
    g.restore();
  };
  const cx = S / 2, a = S * 0.07, t = S * 0.28, m = S * 0.5, bt = S * 0.94, r = S - a;
  face(b.top, a, t, cx - a, t - m, cx - a, m - t, 0);
  face(b.side, a, t, cx - a, m - t, 0, bt - m, 0.22);
  face(b.side, cx, m, r - cx, t - m, 0, bt - m, 0.4);
  return c;
}

function drawItemIcon(g, id, S) {
  const poly = (pts, fill) => { g.fillStyle = fill; g.beginPath(); pts.forEach(([x, y], i) => i ? g.lineTo(x * S, y * S) : g.moveTo(x * S, y * S)); g.closePath(); g.fill(); };
  const blob = (cx, cy, rx, ry, rot, fill) => { g.fillStyle = fill; g.beginPath(); g.ellipse(cx * S, cy * S, rx * S, ry * S, rot, 0, 7); g.fill(); };
  if (id === ITEM_COAL) {
    poly([[0.2, 0.55], [0.35, 0.25], [0.65, 0.2], [0.82, 0.45], [0.7, 0.8], [0.35, 0.82]], '#1d1c1b');
    poly([[0.38, 0.3], [0.62, 0.26], [0.55, 0.42]], 'rgba(255,255,255,0.18)');
  } else if (id === ITEM_MEAT || id === ITEM_COOKED) {
    const raw = id === ITEM_MEAT;
    blob(0.5, 0.52, 0.34, 0.24, -0.5, raw ? '#b8433b' : '#7a4524');
    blob(0.47, 0.5, 0.25, 0.15, -0.5, raw ? '#d9675c' : '#93582f');
    g.strokeStyle = raw ? '#f1d9c9' : '#c99a62'; g.lineWidth = S * 0.035; g.beginPath();
    g.ellipse(0.5 * S, 0.52 * S, 0.33 * S, 0.23 * S, -0.5, 2.2, 4.2); g.stroke();
    blob(0.78, 0.3, 0.07, 0.07, 0, '#eee6da'); blob(0.84, 0.24, 0.05, 0.05, 0, '#eee6da');
  } else if (id === ITEM_FISH || id === ITEM_COOKED_FISH) {
    const raw = id === ITEM_FISH;
    poly([[0.78, 0.5], [0.95, 0.32], [0.95, 0.68]], raw ? '#5f7470' : '#8a5a2c');
    blob(0.5, 0.5, 0.32, 0.16, 0, raw ? '#8fa39d' : '#a8703a');
    blob(0.48, 0.56, 0.26, 0.08, 0, raw ? '#dfe6e1' : '#c89154');
    blob(0.28, 0.46, 0.03, 0.03, 0, '#111');
  } else if (id === ITEM_SPEAR) {
    g.save(); g.translate(S * 0.5, S * 0.5); g.rotate(-Math.PI / 4);
    g.fillStyle = '#8a6440'; g.fillRect(-S * 0.42, -S * 0.035, S * 0.66, S * 0.07);
    g.fillStyle = '#c9b48a'; g.fillRect(S * 0.18, -S * 0.05, S * 0.07, S * 0.1);
    g.fillStyle = '#8d8d89'; g.beginPath(); g.moveTo(S * 0.24, -S * 0.09); g.lineTo(S * 0.46, 0); g.lineTo(S * 0.24, S * 0.09); g.closePath(); g.fill();
    g.fillStyle = '#b5b5b0'; g.beginPath(); g.moveTo(S * 0.26, -S * 0.04); g.lineTo(S * 0.42, 0); g.lineTo(S * 0.26, 0); g.closePath(); g.fill();
    g.restore();
  }
}
