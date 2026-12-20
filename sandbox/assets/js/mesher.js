'use strict';
// Builds chunk meshes. The chunk and an 8-block border from its neighbours are
// copied into a padded region, where sky light and torch light are flood-filled.
// Every vertex then gets smooth light and ambient occlusion from the cells around it.
//
// Vertex (16 bytes): u16 x,y,z (1/16 block; x and z biased by 4 blocks), u16 texture layer;
// u8 u,v,tint,flags(face | kind<<3); u8 ao,sky,torch,extra.

const PAD = 8, RW = CS + 2 * PAD, RA = RW * RW, RSIZE = RA * CH;
const RB = new Uint8Array(RSIZE), RMETA = new Uint8Array(RSIZE);
const RSL = new Uint8Array(RSIZE), RBL = new Uint8Array(RSIZE);
const QN = RSIZE, RQ = new Int32Array(QN);
const EXTRA = new Uint8Array(256); EXTRA[B.WATER] = 1;

// Faces: +X -X +Y -Y +Z -Z. Corners in counter-clockwise order seen from outside.
const FACE_N = [[1, 0, 0], [-1, 0, 0], [0, 1, 0], [0, -1, 0], [0, 0, 1], [0, 0, -1]];
const FACE_C = [
  [[1, 0, 1], [1, 0, 0], [1, 1, 0], [1, 1, 1]],
  [[0, 0, 0], [0, 0, 1], [0, 1, 1], [0, 1, 0]],
  [[0, 1, 1], [1, 1, 1], [1, 1, 0], [0, 1, 0]],
  [[0, 0, 0], [1, 0, 0], [1, 0, 1], [0, 0, 1]],
  [[0, 0, 1], [1, 0, 1], [1, 1, 1], [0, 1, 1]],
  [[1, 0, 0], [0, 0, 0], [0, 1, 0], [1, 1, 0]],
];
const FACE_UV = [[0, 255], [255, 255], [255, 0], [0, 0]];
const rdelta = (dx, dy, dz) => dx + dz * RW + dy * RA;
// Per face and corner: region offsets of [normal cell, side1, side2, corner].
const FACE_AO = FACE_C.map((corners, f) => {
  const n = FACE_N[f], axis = n[0] ? 0 : n[1] ? 1 : 2;
  const others = [0, 1, 2].filter(a => a !== axis);
  return corners.map(c => {
    const e1 = [0, 0, 0], e2 = [0, 0, 0];
    e1[others[0]] = c[others[0]] ? 1 : -1; e2[others[1]] = c[others[1]] ? 1 : -1;
    return [rdelta(n[0], n[1], n[2]), rdelta(n[0] + e1[0], n[1] + e1[1], n[2] + e1[2]),
      rdelta(n[0] + e2[0], n[1] + e2[1], n[2] + e2[2]),
      rdelta(n[0] + e1[0] + e2[0], n[1] + e1[1] + e2[1], n[2] + e1[2] + e2[2])];
  });
});
const FACE_DN = FACE_N.map(n => rdelta(n[0], n[1], n[2]));

class MeshBuf {
  constructor(verts) { this.alloc(verts); this.n = 0; }
  alloc(verts) {
    const buf = new ArrayBuffer(verts * 16);
    const old = this.u8;
    this.u8 = new Uint8Array(buf); this.u16 = new Uint16Array(buf); this.cap = verts;
    if (old) this.u8.set(old.subarray(0, this.n * 16));
  }
  reserve(k) { if (this.n + k > this.cap) this.alloc(Math.max(this.cap * 2, this.n + k)); }
  v(x, y, z, layer, u, vv, tint, flags, ao, sky, blk, extra) {
    const i = this.n++, h = i * 8, b = i * 16;
    this.u16[h] = x + 64; this.u16[h + 1] = y; this.u16[h + 2] = z + 64; this.u16[h + 3] = layer;
    const u8 = this.u8;
    u8[b + 8] = u; u8[b + 9] = vv; u8[b + 10] = tint; u8[b + 11] = flags;
    u8[b + 12] = ao; u8[b + 13] = sky; u8[b + 14] = blk; u8[b + 15] = extra;
  }
  take() { return this.u8.slice(0, this.n * 16); }
}
const solidBuf = new MeshBuf(1 << 16), transBuf = new MeshBuf(1 << 14);

function fillRegion(world, c) {
  let top = 0;
  const ns = [];
  for (let dz = -1; dz <= 1; dz++) for (let dx = -1; dx <= 1; dx++) {
    const n = world.chunks.get(ck(c.cx + dx, c.cz + dz));
    if (!n || !n.generated) return -1;
    ns.push([n, dx, dz]); top = Math.max(top, n.top);
  }
  const ymax = Math.min(CH, top + 3);
  RB.fill(0, 0, RA * ymax);
  for (const [n, dx, dz] of ns) {
    const bx = PAD + dx * CS, bz = PAD + dz * CS;
    const rx0 = Math.max(0, bx), rx1 = Math.min(RW, bx + CS), rz0 = Math.max(0, bz), rz1 = Math.min(RW, bz + CS);
    const lx0 = rx0 - bx, len = rx1 - rx0;
    const own = dx === 0 && dz === 0;
    for (let y = 0; y < ymax; y++) for (let rz = rz0; rz < rz1; rz++) {
      const src = (y << 8) | ((rz - bz) << 4) | lx0, dst = y * RA + rz * RW + rx0;
      RB.set(n.blocks.subarray(src, src + len), dst);
      if (own) RMETA.set(n.meta.subarray(src, src + len), dst);
    }
  }
  return ymax;
}

function propagate(Lr, qh, qt, ymax) {
  while (qh !== qt) {
    const i = RQ[qh]; qh = qh + 1 === QN ? 0 : qh + 1;
    const l = Lr[i];
    if (l <= 1) continue;
    const x = i % RW, z = ((i / RW) | 0) % RW, y = (i / RA) | 0;
    for (let k = 0; k < 6; k++) {
      let j;
      if (k === 0) { if (x === RW - 1) continue; j = i + 1; }
      else if (k === 1) { if (x === 0) continue; j = i - 1; }
      else if (k === 2) { if (z === RW - 1) continue; j = i + RW; }
      else if (k === 3) { if (z === 0) continue; j = i - RW; }
      else if (k === 4) { if (y === ymax - 1) continue; j = i + RA; }
      else { if (y === 0) continue; j = i - RA; }
      const b = RB[j];
      if (OPAQUE[b]) continue;
      const nl = l - 1 - EXTRA[b];
      if (nl > Lr[j]) { Lr[j] = nl; RQ[qt] = j; qt = qt + 1 === QN ? 0 : qt + 1; }
    }
  }
}

function computeLight(ymax) {
  const n = RA * ymax;
  RSL.fill(0, 0, n); RBL.fill(0, 0, n);
  for (let z = 0; z < RW; z++) for (let x = 0; x < RW; x++) {
    let l = 15;
    for (let y = ymax - 1; y >= 0; y--) {
      const i = y * RA + z * RW + x, b = RB[i];
      if (OPAQUE[b]) break;
      l -= ATTEN[b];
      if (l <= 0) break;
      RSL[i] = l;
    }
  }
  let qt = 0;
  for (let y = 0; y < ymax; y++) for (let z = 0; z < RW; z++) for (let x = 0; x < RW; x++) {
    const i = y * RA + z * RW + x, l = RSL[i];
    if (l < 2) continue;
    if ((x > 0 && RSL[i - 1] < l - 1 && !OPAQUE[RB[i - 1]]) || (x < RW - 1 && RSL[i + 1] < l - 1 && !OPAQUE[RB[i + 1]]) ||
        (z > 0 && RSL[i - RW] < l - 1 && !OPAQUE[RB[i - RW]]) || (z < RW - 1 && RSL[i + RW] < l - 1 && !OPAQUE[RB[i + RW]]) ||
        (y > 0 && RSL[i - RA] < l - 1 && !OPAQUE[RB[i - RA]])) {
      RQ[qt++] = i; if (qt === QN) qt = 0;
    }
  }
  propagate(RSL, 0, qt, ymax);
  qt = 0;
  for (let i = 0; i < n; i++) { const e = EMIT[RB[i]]; if (e) { RBL[i] = e; RQ[qt++] = i; } }
  if (qt) propagate(RBL, 0, qt, ymax);
}

function emitCube(buf, i, rx, y, rz, f, layer, kind, tint, yTop, smoothAO) {
  const corners = FACE_C[f], ao4 = FACE_AO[f];
  const aos = [0, 0, 0, 0], sk = [0, 0, 0, 0], bk = [0, 0, 0, 0];
  for (let c = 0; c < 4; c++) {
    const d = ao4[c];
    const n0 = i + d[0], n1 = i + d[1], n2 = i + d[2], n3 = i + d[3];
    const s1 = AOCC[RB[n1]], s2 = AOCC[RB[n2]], cc = AOCC[RB[n3]];
    aos[c] = smoothAO ? ((s1 && s2) ? 0 : 3 - s1 - s2 - cc) : 3;
    let ls = RSL[n0], lb = RBL[n0], cnt = 1;
    if (!OPAQUE[RB[n1]]) { ls += RSL[n1]; lb += RBL[n1]; cnt++; }
    if (!OPAQUE[RB[n2]]) { ls += RSL[n2]; lb += RBL[n2]; cnt++; }
    if (!OPAQUE[RB[n3]] && !(s1 && s2)) { ls += RSL[n3]; lb += RBL[n3]; cnt++; }
    sk[c] = Math.round(ls * 17 / cnt); bk[c] = Math.round(lb * 17 / cnt);
  }
  const flip = aos[0] + aos[2] < aos[1] + aos[3];
  buf.reserve(4);
  const x0 = (rx - PAD) * 16, y0 = y * 16, z0 = (rz - PAD) * 16, flags = f | (kind << 3);
  for (let k = 0; k < 4; k++) {
    const c = flip ? (k + 1) & 3 : k, p = corners[c];
    const py = p[1] ? (yTop >= 0 ? y0 + yTop : y0 + 16) : y0;
    let vv = FACE_UV[c][1];
    if (yTop >= 0 && f !== 2 && f !== 3 && p[1]) vv = 255 - Math.round(yTop * 255 / 16);
    buf.v(x0 + p[0] * 16, py, z0 + p[2] * 16, layer, FACE_UV[c][0], vv, tint, flags, aos[c] * 85, sk[c], bk[c], 0);
  }
}

function emitCross(buf, i, rx, y, rz, wx, wz, layer, kind, tint, size) {
  const jx = kind === K_TORCH ? 0 : Math.round((ihash(wx, wz, 11, 5) - 0.5) * 5);
  const jz = kind === K_TORCH ? 0 : Math.round((ihash(wx, wz, 12, 5) - 0.5) * 5);
  const x0 = (rx - PAD) * 16 + jx, z0 = (rz - PAD) * 16 + jz, y0 = y * 16;
  const sky = RSL[i] * 17, blk = RBL[i] * 17, flags = 2 | (kind << 3);
  const lo = 8 - size / 2, hi = 8 + size / 2, ht = 16;
  const planes = [[lo, lo, hi, hi], [lo, hi, hi, lo]];
  buf.reserve(16);
  for (const [ax, az, bx, bz] of planes) {
    buf.v(x0 + ax, y0, z0 + az, layer, 0, 255, tint, flags, 120, sky, blk, 0);
    buf.v(x0 + bx, y0, z0 + bz, layer, 255, 255, tint, flags, 120, sky, blk, 0);
    buf.v(x0 + bx, y0 + ht, z0 + bz, layer, 255, 0, tint, flags, 255, sky, blk, 0);
    buf.v(x0 + ax, y0 + ht, z0 + az, layer, 0, 0, tint, flags, 255, sky, blk, 0);
    buf.v(x0 + bx, y0, z0 + bz, layer, 255, 255, tint, flags, 120, sky, blk, 0);
    buf.v(x0 + ax, y0, z0 + az, layer, 0, 255, tint, flags, 120, sky, blk, 0);
    buf.v(x0 + ax, y0 + ht, z0 + az, layer, 0, 0, tint, flags, 255, sky, blk, 0);
    buf.v(x0 + bx, y0 + ht, z0 + bz, layer, 255, 0, tint, flags, 255, sky, blk, 0);
  }
}

function waterTop(i) {
  if (RB[i + RA] === B.WATER) return 16;
  const m = RMETA[i];
  if (m === 0) return 14;
  if (m === 8) return 15;
  return Math.max(2, Math.round(14 - m * 1.6));
}

// Returns {solid, trans} vertex data, or null if neighbours are missing.
function meshChunk(world, c) {
  const ymax = fillRegion(world, c);
  if (ymax < 0) return null;
  computeLight(ymax);
  solidBuf.n = 0; transBuf.n = 0;
  const yEnd = Math.min(ymax - 2, c.top + 1);
  const ox = c.cx * CS, oz = c.cz * CS;
  for (let y = 1; y <= yEnd; y++) for (let lz = 0; lz < CS; lz++) {
    const rz = lz + PAD;
    for (let lx = 0; lx < CS; lx++) {
      const rx = lx + PAD, i = y * RA + rz * RW + rx, b = RB[i];
      if (!b) continue;
      const def = BLOCKS[b], kind = def.kind;
      const tint = def.tint ? Math.max(1, c.tint[lz * 16 + lx]) : 0;
      if (kind === K_PLANT || kind === K_TORCH) {
        emitCross(solidBuf, i, rx, y, rz, ox + lx, oz + lz, def.side, kind, tint, kind === K_TORCH ? 16 : 15);
        continue;
      }
      if (kind === K_WATER) {
        const top = waterTop(i);
        for (let f = 0; f < 6; f++) {
          const nb = RB[i + FACE_DN[f]];
          if (nb === B.WATER || (OPAQUE[nb] && f !== 2)) continue;
          if (f === 2 && top === 16) continue;
          emitCube(transBuf, i, rx, y, rz, f, L.WATER, K_WATER, 0, top, false);
        }
        continue;
      }
      if (kind === K_GLASS) {
        for (let f = 0; f < 6; f++) {
          const nb = RB[i + FACE_DN[f]];
          if (nb === B.GLASS || OPAQUE[nb]) continue;
          emitCube(transBuf, i, rx, y, rz, f, L.GLASS, K_GLASS, 0, -1, false);
        }
        continue;
      }
      for (let f = 0; f < 6; f++) {
        const nb = RB[i + FACE_DN[f]];
        if (OPAQUE[nb]) continue;
        const layer = f === 2 ? def.top : f === 3 ? def.bottom : def.side;
        emitCube(solidBuf, i, rx, y, rz, f, layer, kind, tint, -1, true);
      }
    }
  }
  // Keep the light of this chunk's own cells for entities and the held item.
  for (let y = 0; y < ymax; y++) for (let lz = 0; lz < CS; lz++) {
    const ri = y * RA + (lz + PAD) * RW + PAD, li = (y << 8) | (lz << 4);
    for (let lx = 0; lx < CS; lx++) c.light[li + lx] = (RSL[ri + lx] << 4) | RBL[ri + lx];
  }
  c.light.fill(0xF0, ymax << 8);
  return { solid: solidBuf.take(), solidN: solidBuf.n, trans: transBuf.take(), transN: transBuf.n };
}

// A single block at the origin, fully lit, for falling blocks and the held item.
function meshSingle(id) {
  const buf = new MeshBuf(64), def = BLOCKS[id];
  RB.fill(0, 0, RA * 3); RSL.fill(15, 0, RA * 3); RBL.fill(0, 0, RA * 3);
  const rx = PAD, rz = PAD, y = 1, i = y * RA + rz * RW + rx;
  RB[i] = id;
  if (def.kind === K_PLANT || def.kind === K_TORCH) {
    emitCross(buf, i, rx, y, rz, 0, 0, def.side, def.kind, def.tint ? 90 : 0, 16);
  } else {
    for (let f = 0; f < 6; f++) {
      const layer = f === 2 ? def.top : f === 3 ? def.bottom : def.side;
      emitCube(buf, i, rx, y, rz, f, layer, def.kind === K_GLASS ? K_GLASS : def.kind, def.tint ? 90 : 0, -1, false);
    }
  }
  RB[i] = 0;
  // Shift down by one block so the mesh spans 0..1.
  for (let k = 0; k < buf.n; k++) buf.u16[k * 8 + 1] -= 16;
  return { data: buf.take(), n: buf.n };
}
