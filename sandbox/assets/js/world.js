'use strict';
// Chunked voxel world: terrain generation, block access, saved edits,
// flowing water and falling sand/gravel.

const CS = 16, CH = 128, SEA = 48;
const ck = (cx, cz) => (cx + 32768) * 65536 + (cz + 32768);
const bidx = (x, y, z) => (y << 8) | (z << 4) | x;
const BIOME = { PLAINS: 0, FOREST: 1, DESERT: 2, SNOWY: 3 };

class Chunk {
  constructor(cx, cz) {
    this.cx = cx; this.cz = cz;
    this.blocks = new Uint8Array(CS * CS * CH);
    this.meta = new Uint8Array(CS * CS * CH);
    this.light = new Uint8Array(CS * CS * CH).fill(0xF0);
    this.tint = new Uint8Array(CS * CS);
    this.top = 0;
    this.generated = false;
    this.dirty = true; this.urgent = false;
    this.mesh = null;
  }
}

class World {
  constructor(seed, edits) {
    this.seed = seed | 0;
    this.edits = edits || {};
    this.chunks = new Map();
    const S = k => new Simplex(this.seed * 31 + k);
    this.n = { w1: S(1), w2: S(2), c: S(3), e: S(4), d: S(5), r: S(6), rv: S(7), t: S(8), m: S(9),
      cave1: S(10), cave2: S(11), cave3: S(12), tree: S(13), clay: S(14) };
    this.waterQ = new Set();
    this.falling = [];
    this.onBlockChange = null;
  }

  // ---- terrain shape ----------------------------------------------------
  column(x, z, out) {
    const n = this.n;
    const wx = x + n.w1.noise2(x * 0.0035, z * 0.0035) * 30;
    const wz = z + n.w2.noise2(x * 0.0035, z * 0.0035) * 30;
    const cont = n.c.fbm2(wx * 0.0011, wz * 0.0011, 4) * 1.5 + 0.16;
    const ero = n.e.fbm2(wx * 0.0016, wz * 0.0016, 3) * 1.4;
    const det = n.d.fbm2(wx * 0.011, wz * 0.011, 4);
    const rg = 1 - Math.abs(n.r.fbm2(wx * 0.0042, wz * 0.0042, 5) * 1.3);
    const land = smoothstep(-0.16, 0.08, cont);
    const ocean = SEA - 16 + cont * 18 + det * 3;
    const hills = SEA + 3 + (cont - 0.08) * 14 + det * 5 + n.d.noise2(wx * 0.004, wz * 0.004) * 6;
    const mm = smoothstep(0.08, 0.55, ero);
    const mount = Math.pow(clamp(rg, 0, 1), 2.3) * 58 * mm + mm * 5;
    let h = lerp(ocean, hills + mount, land);
    const rv = Math.abs(n.rv.fbm2(wx * 0.0013, wz * 0.0013, 3));
    const rmask = land * (1 - mm * 0.9);
    let river = false;
    if (rmask > 0.01) {
      const rw = smoothstep(0.012, 0.055, rv);
      const target = lerp(h, SEA - 3 + det * 1.5, rmask);
      h = lerp(target, h, rw);
      river = rw < 0.5 && rmask > 0.4;
    }
    h = clamp(h, 6, CH - 12);
    const temp = n.t.fbm2(x * 0.0009, z * 0.0009, 3) * 1.6 - Math.max(0, h - SEA - 22) * 0.012;
    const moist = n.m.fbm2(x * 0.0011 + 40, z * 0.0011, 3) * 1.6;
    let biome = BIOME.PLAINS;
    if (temp < -0.42) biome = BIOME.SNOWY;
    else if (temp > 0.38 && moist < 0.05) biome = BIOME.DESERT;
    else if (moist > 0.12) biome = BIOME.FOREST;
    out.h = Math.round(h); out.temp = temp; out.moist = moist; out.biome = biome; out.river = river;
    out.dry = clamp(0.45 + temp * 0.45 - moist * 0.45, 0, 1);
    return out;
  }

  // ---- generation -------------------------------------------------------
  generate(c) {
    const P = 3, W = CS + 2 * P;
    const ox = c.cx * CS, oz = c.cz * CS;
    const colH = new Int16Array(W * W), colB = new Uint8Array(W * W), colR = new Uint8Array(W * W);
    const tmp = {};
    for (let dz = 0; dz < W; dz++) for (let dx = 0; dx < W; dx++) {
      this.column(ox + dx - P, oz + dz - P, tmp);
      const i = dz * W + dx;
      colH[i] = tmp.h; colB[i] = tmp.biome; colR[i] = tmp.river ? 1 : 0;
      if (dx >= P && dx < P + CS && dz >= P && dz < P + CS) c.tint[(dz - P) * CS + dx - P] = tmp.dry * 255;
    }
    const hAt = (dx, dz) => colH[(dz + P) * W + dx + P];
    const slopeAt = (dx, dz) => {
      const h = hAt(dx, dz);
      return Math.max(Math.abs(h - hAt(dx - 1, dz)), Math.abs(h - hAt(dx + 1, dz)), Math.abs(h - hAt(dx, dz - 1)), Math.abs(h - hAt(dx, dz + 1)));
    };
    const bl = c.blocks, seed = this.seed;
    let top = 0;
    for (let z = 0; z < CS; z++) for (let x = 0; x < CS; x++) {
      const wx = ox + x, wz = oz + z, ci = (z + P) * W + x + P;
      const h = colH[ci], biome = colB[ci], slope = slopeAt(x, z);
      let topB = B.GRASS, fill = B.DIRT, depth = 3 + (ihash(wx, wz, 1, seed) * 2 | 0), under = B.STONE;
      if (biome === BIOME.DESERT) { topB = B.SAND; fill = B.SAND; depth = 4; under = B.SANDSTONE; }
      if (biome === BIOME.SNOWY) topB = B.SNOW;
      if (h <= SEA + 1 && h >= SEA - 2) { topB = biome === BIOME.SNOWY ? B.GRAVEL : B.SAND; fill = B.SAND; }
      if (h < SEA - 1) {
        const dep = SEA - h;
        topB = dep < 9 ? B.SAND : B.GRAVEL; fill = topB;
        if (dep < 7 && this.n.clay.noise2(wx * 0.06, wz * 0.06) > 0.55) topB = fill = B.CLAY;
        if (colR[ci]) topB = fill = (ihash(wx, wz, 5, seed) < 0.6 ? B.GRAVEL : B.SAND);
      }
      if (slope >= 4 && h > SEA + 2) { topB = biome === BIOME.DESERT ? B.SANDSTONE : B.STONE; fill = topB; }
      else if (h > SEA + 40 && slope >= 2) { topB = B.STONE; fill = B.STONE; }
      if (h > SEA + 54 + ihash(wx, wz, 6, seed) * 4) { topB = B.SNOW; fill = slope >= 3 ? B.STONE : B.DIRT; }
      for (let y = 0; y <= h; y++) {
        let b;
        if (y === 0 || (y < 3 && ihash(wx, y, wz, seed + 9) < 0.5)) b = B.BEDROCK;
        else if (y < h - depth) b = under === B.SANDSTONE && y < h - depth - 4 ? B.STONE : under;
        else if (y < h) b = fill;
        else b = topB;
        bl[bidx(x, y, z)] = b;
      }
      for (let y = h + 1; y <= SEA; y++) bl[bidx(x, y, z)] = B.WATER;
      top = Math.max(top, h, SEA);
    }
    this.carveCaves(c, colH, colR, P, W, slopeAt);
    this.addOres(c);
    this.addPlants(c, colH, colB, P, W, slopeAt);
    // Saved player edits.
    const e = this.edits[ck(c.cx, c.cz)];
    if (e) for (const k in e) {
      const i = +k, v = e[k];
      bl[i] = v & 255; c.meta[i] = v >> 8;
      top = Math.max(top, i >> 8);
    }
    for (let y = CH - 1; y > top; y--) { let any = false; for (let i = y << 8, e2 = i + 256; i < e2; i++) if (bl[i]) { any = true; break; } if (any) { top = y; break; } }
    c.top = top;
    c.generated = true;
  }

  carveCaves(c, colH, colR, P, W, slopeAt) {
    const n = this.n, ox = c.cx * CS, oz = c.cz * CS, bl = c.blocks;
    let hmax = 0; for (let i = 0; i < colH.length; i++) hmax = Math.max(hmax, colH[i]);
    const NY = Math.min(CH, hmax + 4) / 4 + 1 | 0;
    const worm = new Float32Array(5 * 5 * NY), cav = new Float32Array(5 * 5 * NY);
    for (let gy = 0; gy < NY; gy++) for (let gz = 0; gz < 5; gz++) for (let gx = 0; gx < 5; gx++) {
      const x = ox + gx * 4, y = gy * 4, z = oz + gz * 4, i = (gy * 5 + gz) * 5 + gx;
      const a = n.cave1.noise3(x * 0.016, y * 0.028, z * 0.016), b = n.cave2.noise3(x * 0.016, y * 0.028, z * 0.016);
      worm[i] = a * a + b * b;
      cav[i] = n.cave3.noise3(x * 0.009, y * 0.017, z * 0.009);
    }
    const tri = (g, x, y, z) => {
      const gx = x >> 2, gy = y >> 2, gz = z >> 2, fx = (x & 3) / 4, fy = (y & 3) / 4, fz = (z & 3) / 4;
      const i = (gy * 5 + gz) * 5 + gx;
      const a = g[i] + (g[i + 1] - g[i]) * fx, b = g[i + 5] + (g[i + 6] - g[i + 5]) * fx;
      const cc = g[i + 25] + (g[i + 26] - g[i + 25]) * fx, d = g[i + 30] + (g[i + 31] - g[i + 30]) * fx;
      const e = a + (b - a) * fz, f = cc + (d - cc) * fz;
      return e + (f - e) * fy;
    };
    for (let z = 0; z < CS; z++) for (let x = 0; x < CS; x++) {
      const h = colH[(z + P) * W + x + P];
      if (h < SEA + 1 || colR[(z + P) * W + x + P]) continue; // keep sea and river beds sealed
      const steep = slopeAt(x, z) >= 2;
      const ymax = steep ? h : h - 5;
      for (let y = 4; y <= ymax; y++) {
        const w = tri(worm, x, y, z);
        const open = w < 0.0105 || (y < 38 && tri(cav, x, y, z) > 0.58);
        if (open) {
          const i = bidx(x, y, z);
          if (bl[i] !== B.BEDROCK && bl[i] !== B.WATER) bl[i] = B.AIR;
        }
      }
    }
  }

  addOres(c) {
    const r = mulberry32((c.cx * 73856093) ^ (c.cz * 19349663) ^ this.seed);
    const bl = c.blocks;
    for (const [id, count, maxY, size] of [[B.COAL_ORE, 14, 96, 9], [B.IRON_ORE, 8, 58, 6], [B.GRAVEL, 3, 70, 16], [B.DIRT, 3, 80, 18]]) {
      for (let k = 0; k < count; k++) {
        let x = r() * 16 | 0, y = 2 + r() * maxY | 0, z = r() * 16 | 0;
        for (let s = 0; s < size; s++) {
          if (x >= 0 && x < 16 && z >= 0 && z < 16 && y > 0 && y < CH) {
            const i = bidx(x, y, z);
            if (bl[i] === B.STONE) bl[i] = id;
          }
          const d = r() * 6 | 0;
          if (d === 0) x++; else if (d === 1) x--; else if (d === 2) z++; else if (d === 3) z--; else if (d === 4) y++; else y--;
        }
      }
    }
  }

  addPlants(c, colH, colB, P, W, slopeAt) {
    const ox = c.cx * CS, oz = c.cz * CS, bl = c.blocks, seed = this.seed, n = this.n;
    const put = (x, y, z, id, over) => {
      if (x < 0 || x >= CS || z < 0 || z >= CS || y < 1 || y >= CH) return;
      const i = bidx(x, y, z), cur = bl[i];
      if (cur === B.AIR || cur === B.TALLGRASS || cur === B.FERN || (over && (cur === B.LEAVES || cur === B.PINE_LEAVES))) bl[i] = id;
    };
    for (let dz = -2; dz < CS + 2; dz++) for (let dx = -2; dx < CS + 2; dx++) {
      const ci = (dz + P) * W + dx + P, h = colH[ci], biome = colB[ci];
      if (h <= SEA + 1 || biome === BIOME.DESERT || h > SEA + 52) continue;
      if (slopeAt(dx, dz) > 1) continue;
      const wx = ox + dx, wz = oz + dz;
      let dens = biome === BIOME.FOREST ? 0.05 : biome === BIOME.SNOWY ? 0.018 : 0.0035;
      dens *= clamp(0.4 + n.tree.noise2(wx * 0.015, wz * 0.015) * 1.2, 0, 1.6);
      if (ihash(wx, wz, 0, seed) >= dens) continue;
      const pine = biome === BIOME.SNOWY || h > SEA + 30 || ihash(wx, wz, 1, seed) < (biome === BIOME.FOREST ? 0.25 : 0.1);
      const hr = ihash(wx, wz, 2, seed);
      if (!pine) {
        const th = 4 + (hr * 3 | 0);
        for (let ly = th - 2; ly <= th + 1; ly++) {
          const r = ly < th ? 2 : 1;
          for (let lz = -r; lz <= r; lz++) for (let lx = -r; lx <= r; lx++) {
            const corner = Math.abs(lx) === r && Math.abs(lz) === r;
            if (corner && (r === 1 ? ly === th + 1 : ihash(wx + lx, wz + lz, ly, seed) < 0.55)) continue;
            put(dx + lx, h + ly, dz + lz, B.LEAVES, false);
          }
        }
        for (let y = 1; y <= th; y++) put(dx, h + y, dz, B.LOG, true);
      } else {
        const th = 6 + (hr * 4 | 0), topY = th + 1;
        for (let ly = 3; ly <= topY; ly++) {
          const k = topY - ly;
          const r = k === 0 ? 0 : k <= 2 ? 1 : (k % 2 === 1 ? 2 : 1);
          for (let lz = -r; lz <= r; lz++) for (let lx = -r; lx <= r; lx++) {
            if (Math.abs(lx) + Math.abs(lz) > r + (r === 2 ? 1 : 0)) continue;
            put(dx + lx, h + ly, dz + lz, B.PINE_LEAVES, false);
          }
        }
        for (let y = 1; y <= th; y++) put(dx, h + y, dz, B.PINE_LOG, true);
      }
    }
    for (let z = 0; z < CS; z++) for (let x = 0; x < CS; x++) {
      const ci = (z + P) * W + x + P, h = colH[ci], biome = colB[ci];
      if (h + 1 >= CH) continue;
      const below = bl[bidx(x, h, z)], i = bidx(x, h + 1, z);
      if (below !== B.GRASS || bl[i] !== B.AIR) continue;
      const wx = ox + x, wz = oz + z, r = ihash(wx, wz, 3, seed);
      const g = n.tree.noise2(wx * 0.05 + 9, wz * 0.05) * 0.5 + 0.5;
      if (biome === BIOME.FOREST) {
        if (r < 0.12 * g + 0.04) bl[i] = B.FERN; else if (r < 0.3 * g + 0.1) bl[i] = B.TALLGRASS;
      } else if (biome === BIOME.PLAINS) {
        if (r < 0.45 * g) bl[i] = B.TALLGRASS;
        else if (r < 0.45 * g + 0.018) bl[i] = ihash(wx >> 3, wz >> 3, 4, seed) < 0.5 ? B.FLOWER_R : B.FLOWER_Y;
      }
    }
  }

  // ---- access ---------------------------------------------------------
  chunkAt(x, z) { return this.chunks.get(ck(x >> 4, z >> 4)); }
  get(x, y, z) {
    if (y < 0) return B.BEDROCK; if (y >= CH) return B.AIR;
    const c = this.chunks.get(ck(x >> 4, z >> 4));
    return c && c.generated ? c.blocks[bidx(x & 15, y, z & 15)] : B.AIR;
  }
  getMeta(x, y, z) {
    if (y < 0 || y >= CH) return 0;
    const c = this.chunks.get(ck(x >> 4, z >> 4));
    return c && c.generated ? c.meta[bidx(x & 15, y, z & 15)] : 0;
  }
  // Unloaded space counts as solid so the player cannot fall out of the world.
  solidAt(x, y, z) {
    if (y < 0) return true; if (y >= CH) return false;
    const c = this.chunks.get(ck(x >> 4, z >> 4));
    if (!c || !c.generated) return true;
    return SOLID[c.blocks[bidx(x & 15, y, z & 15)]] === 1;
  }
  lightAt(x, y, z) {
    if (y >= CH) return [15, 0]; if (y < 0) return [0, 0];
    const c = this.chunks.get(ck(x >> 4, z >> 4));
    if (!c) return [15, 0];
    const v = c.light[bidx(x & 15, y, z & 15)];
    return [v >> 4, v & 15];
  }
  tintAt(x, z) { const c = this.chunkAt(x, z); return c ? c.tint[(z & 15) * 16 + (x & 15)] : 100; }
  surfaceY(x, z) {
    for (let y = CH - 1; y > 0; y--) { const b = this.get(x, y, z); if (SOLID[b] || b === B.WATER) return y; }
    return 0;
  }

  set(x, y, z, id, meta, record) {
    if (y < 1 || y >= CH) return false;
    const c = this.chunks.get(ck(x >> 4, z >> 4));
    if (!c || !c.generated) return false;
    const i = bidx(x & 15, y, z & 15);
    const old = c.blocks[i];
    c.blocks[i] = id; c.meta[i] = meta || 0;
    if (id && y > c.top) c.top = y;
    if (record !== false) {
      const key = ck(c.cx, c.cz);
      (this.edits[key] || (this.edits[key] = {}))[i] = id | ((meta || 0) << 8);
    }
    this.markDirty(x, z);
    // Wake up nearby water and unsupported sand/gravel.
    for (const [dx, dy, dz] of NB6) { const b = this.get(x + dx, y + dy, z + dz); if (b === B.WATER) this.waterQ.add(wkey(x + dx, y + dy, z + dz)); }
    if (id === B.WATER) this.waterQ.add(wkey(x, y, z));
    this.checkFall(x, y + 1, z);
    if (BLOCKS[id].falls) this.checkFall(x, y, z);
    if (old !== id && this.onBlockChange) this.onBlockChange(x, y, z, old, id);
    return true;
  }
  markDirty(x, z) {
    const cx = x >> 4, cz = z >> 4;
    for (let dz = -1; dz <= 1; dz++) for (let dx = -1; dx <= 1; dx++) {
      const c = this.chunks.get(ck(cx + dx, cz + dz));
      if (!c) continue;
      const lx = x - (cx + dx) * 16, lz = z - (cz + dz) * 16;
      if (lx >= -8 && lx < 24 && lz >= -8 && lz < 24) { c.dirty = true; c.urgent = true; }
    }
  }

  // ---- falling blocks ---------------------------------------------------
  checkFall(x, y, z) {
    const b = this.get(x, y, z);
    if (!BLOCKS[b].falls) return;
    const below = this.get(x, y - 1, z);
    if (SOLID[below] || y <= 1) return;
    if (!this.chunkAt(x, z)) return;
    this.set(x, y, z, B.AIR, 0);
    this.falling.push({ id: b, x, y, z, fy: y, vy: 0 });
  }
  updateFalling(dt) {
    for (let k = this.falling.length - 1; k >= 0; k--) {
      const f = this.falling[k];
      f.vy = Math.max(f.vy - 22 * dt, -40);
      const ny = f.fy + f.vy * dt;
      const cell = Math.floor(f.fy);
      if (ny < cell) {
        const below = this.get(f.x, cell - 1, f.z);
        if (SOLID[below] || cell - 1 < 1) {
          let ty = cell;
          while (SOLID[this.get(f.x, ty, f.z)] && ty < CH - 1) ty++;
          this.set(f.x, ty, f.z, f.id, 0);
          this.falling.splice(k, 1);
          if (this.onLand) this.onLand(f);
          continue;
        }
      }
      f.fy = ny;
    }
  }

  // ---- water ----------------------------------------------------------
  // meta: 0 source, 1..7 flowing (higher = thinner), 8 falling.
  waterTick(maxUpdates) {
    if (!this.waterQ.size) return;
    const list = Array.from(this.waterQ).slice(0, maxUpdates);
    for (const k of list) this.waterQ.delete(k);
    for (const k of list) { const [x, y, z] = unkey(k); this.waterUpdate(x, y, z); }
  }
  waterUpdate(x, y, z) {
    if (this.get(x, y, z) !== B.WATER) return;
    if (!this.chunkAt(x, z)) return;
    const lvl = this.getMeta(x, y, z);
    const above = this.get(x, y + 1, z) === B.WATER;
    const eff = (wx, wy, wz) => { const m = this.getMeta(wx, wy, wz); return m === 8 ? 0 : m; };
    if (lvl !== 0) {
      let supported = false;
      if (lvl === 8) supported = above;
      else {
        for (const [dx, dz] of NB4) if (this.get(x + dx, y, z + dz) === B.WATER && eff(x + dx, y, z + dz) < lvl) { supported = true; break; }
        if (above) supported = true;
      }
      if (!supported) { this.set(x, y, z, B.AIR, 0); return; }
      if (above && lvl !== 8) { this.set(x, y, z, B.WATER, 8); return; }
      // Two neighbouring sources make a new source.
      if (lvl !== 8) {
        let src = 0;
        for (const [dx, dz] of NB4) if (this.get(x + dx, y, z + dz) === B.WATER && this.getMeta(x + dx, y, z + dz) === 0) src++;
        const below = this.get(x, y - 1, z);
        if (src >= 2 && (SOLID[below] || (below === B.WATER && this.getMeta(x, y - 1, z) === 0))) { this.set(x, y, z, B.WATER, 0); return; }
      }
    }
    const below = this.get(x, y - 1, z);
    if (REPLACEABLE[below] && below !== B.WATER) { this.set(x, y - 1, z, B.WATER, 8); return; }
    if (below === B.WATER) { if (this.getMeta(x, y - 1, z) !== 0 && this.getMeta(x, y - 1, z) !== 8) this.set(x, y - 1, z, B.WATER, 8); return; }
    const e = lvl === 8 ? 0 : lvl;
    const nl = e + 1;
    if (nl > 7) return;
    for (const [dx, dz] of NB4) {
      const nx = x + dx, nz = z + dz, nb = this.get(nx, y, nz);
      if (!this.chunkAt(nx, nz)) continue;
      if (REPLACEABLE[nb] && nb !== B.WATER) this.set(nx, y, nz, B.WATER, nl);
      else if (nb === B.WATER) { const m = this.getMeta(nx, y, nz); if (m !== 0 && m !== 8 && m > nl) this.set(nx, y, nz, B.WATER, nl); }
    }
  }
}
const NB6 = [[1, 0, 0], [-1, 0, 0], [0, 1, 0], [0, -1, 0], [0, 0, 1], [0, 0, -1]];
const NB4 = [[1, 0], [-1, 0], [0, 1], [0, -1]];
const wkey = (x, y, z) => ((x + 1048576) * 2097152 + (z + 1048576)) * 128 + y;
const unkey = k => { const y = k % 128, r = (k - y) / 128, z = r % 2097152 - 1048576, x = Math.floor(r / 2097152) - 1048576; return [x, y, z]; };
