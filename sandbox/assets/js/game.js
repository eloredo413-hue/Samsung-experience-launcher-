'use strict';
// Game loop, input, interface and saving.

const $ = id => document.getElementById(id);
const IS_TOUCH = matchMedia('(pointer: coarse)').matches || 'ontouchstart' in window;
const SETTINGS_KEY = 'stonewild.settings', SAVE_KEY = 'stonewild.world';
const DAY_LEN = 1200; // seconds per day
const loadJSON = k => { try { return JSON.parse(localStorage.getItem(k)) || null; } catch (e) { return null; } };

const settings = Object.assign({
  renderDist: IS_TOUCH ? 6 : 9, scale: IS_TOUCH ? 0.8 : 1, fov: 72, sens: 1,
  shadows: true, clouds: true, wind: true, autoJump: IS_TOUCH, sound: true, creative: false, debug: false, animals: true, predators: true,
}, loadJSON(SETTINGS_KEY) || {});

const G = {
  world: null, player: null, renderer: null, tex: null, icons: {},
  time: 0.3, clock: 0, spawn: [0, 80, 0], inv: {}, hotbar: [0, 0, 0, 0, 0, 0, 0, 0, 0], sel: 0,
  paused: true, started: false, target: null,
  breaking: false, breakT: 0, breakKey: null, digCD: 0, placeHeld: false, placeCD: 0, swing: 0,
  parts: [], partBuf: new Float32Array(7 * 1500), input: { fwd: 0, str: 0, jump: false, sneak: false, sprint: false },
  keys: {}, fovNow: 72, targetMob: null, atkCD: 0, eatCD: 0, spawnT: 0, lastHurtBy: null, lastHurtT: -99, saveT: 0, waterT: 0, fps: 0, sneakToggle: false, lastJumpTap: 0,
};

// ---------------------------------------------------------------------------
function setLoad(p, text) { $('lp').style.width = (p * 100).toFixed(0) + '%'; if (text) $('lt').textContent = text; }
const frame = () => new Promise(r => requestAnimationFrame(r));

async function boot() {
  try { G.renderer = new Renderer($('c')); }
  catch (e) { $('lt').textContent = 'This device cannot run Stonewild: ' + e.message; console.error(e); return; }
  setLoad(0, 'Painting textures…');
  G.tex = await generateTextures(p => setLoad(p * 0.45));
  G.renderer.uploadTextures(G.tex);
  for (const id of new Set(CREATIVE_LIST.concat(ITEM_IDS))) G.icons[id] = makeIcon(id, G.tex.canvases, 72).toDataURL();
  resize();
  G.env = computeEnv(G.time);
  bindMobs();
  newWorld(false);
  await preload(p => setLoad(0.45 + p * 0.55, 'Shaping the land…'));
  $('loading').classList.add('hidden');
  buildHotbar(); bindUI(); syncSettingsUI();
  openMenu();
  requestAnimationFrame(loop);
}

function newWorld(fresh) {
  const s = fresh ? null : loadJSON(SAVE_KEY);
  if (G.world) for (const c of G.world.chunks.values()) G.renderer.freeChunk(c);
  const qs = +new URLSearchParams(location.search).get('seed');
  const seed = s ? s.seed : qs || (Math.random() * 2147483647) | 0;
  const w = G.world = new World(seed, s ? s.edits : {});
  w.onLand = f => Sound.step(f.id);
  const p = G.player = new Player(w);
  p.creative = settings.creative; p.autoJump = settings.autoJump;
  G.parts.length = 0;
  Mobs.clear();
  if (s) {
    p.pos = s.player.pos; p.yaw = s.player.yaw; p.pitch = s.player.pitch; p.health = s.player.health;
    p.flying = !!s.player.flying && settings.creative;
    G.inv = s.inv || {}; G.hotbar = s.hotbar || G.hotbar; G.sel = s.sel || 0; G.time = s.time || 0.3; G.spawn = s.spawn;
    G.needSpawnFix = false;
  } else {
    G.spawn = findSpawn(w);
    p.pos = G.spawn.slice(); p.yaw = Math.PI * 0.75; p.pitch = -0.05;
    G.inv = {}; G.hotbar = settings.creative ? defaultCreativeBar() : [0, 0, 0, 0, 0, 0, 0, 0, 0];
    G.sel = 0; G.time = 0.3;
    G.needSpawnFix = true;
  }
  $('seed') && ($('seed').textContent = 'World seed ' + seed);
}
function defaultCreativeBar() { return [B.GRASS, B.DIRT, B.STONE, B.COBBLE, B.PLANKS, B.LOG, B.GLASS, B.BRICKS, B.TORCH]; }

function findSpawn(w) {
  const t = {};
  for (let r = 0; r < 60; r++) for (let k = 0; k < Math.max(1, r * 8); k++) {
    const a = k / Math.max(1, r * 8) * Math.PI * 2, x = Math.round(Math.cos(a) * r * 12), z = Math.round(Math.sin(a) * r * 12);
    w.column(x, z, t);
    if (t.h > SEA + 2 && t.h < SEA + 26 && t.biome !== BIOME.DESERT) return [x + 0.5, t.h + 1.01, z + 0.5];
  }
  w.column(0, 0, t); return [0.5, Math.max(t.h, SEA) + 1.01, 0.5];
}
function fixSpawn() {
  const p = G.player, w = G.world;
  const x = Math.floor(p.pos[0]), z = Math.floor(p.pos[2]);
  let y = w.surfaceY(x, z) + 1;
  while (y < CH - 2 && (SOLID[w.get(x, y, z)] || SOLID[w.get(x, y + 1, z)])) y++;
  p.pos[1] = y + 0.01; G.spawn = [p.pos[0], p.pos[1], p.pos[2]];
  G.needSpawnFix = false;
}

async function preload(progress) {
  const r = Math.min(settings.renderDist, 4);
  const pcx = Math.floor(G.player.pos[0] / 16), pcz = Math.floor(G.player.pos[2] / 16);
  const need = offsets(r + 1), w = G.world;
  let done = 0, t = performance.now();
  for (const [dx, dz] of need) {
    getOrGen(pcx + dx, pcz + dz);
    if (++done % 4 === 0) { progress(done / need.length * 0.6); await frame(); }
  }
  const inner = offsets(r);
  done = 0;
  for (const [dx, dz] of inner) {
    const c = w.chunks.get(ck(pcx + dx, pcz + dz));
    remesh(c);
    if (++done % 3 === 0) { progress(0.6 + done / inner.length * 0.4); await frame(); }
  }
  if (G.needSpawnFix) fixSpawn();
}

// ---- chunks ---------------------------------------------------------------
const OFFS = {};
function offsets(r) {
  if (OFFS[r]) return OFFS[r];
  const o = [];
  for (let z = -r; z <= r; z++) for (let x = -r; x <= r; x++) if (x * x + z * z <= r * r + r) o.push([x, z]);
  o.sort((a, b) => (a[0] * a[0] + a[1] * a[1]) - (b[0] * b[0] + b[1] * b[1]));
  return OFFS[r] = o;
}
function getOrGen(cx, cz) {
  const w = G.world, k = ck(cx, cz);
  let c = w.chunks.get(k);
  if (!c) { c = new Chunk(cx, cz); w.chunks.set(k, c); w.generate(c); }
  return c;
}
function remesh(c) {
  const md = meshChunk(G.world, c);
  if (!md) return false;
  G.renderer.setChunkMesh(c, md);
  c.dirty = false; c.urgent = false;
  return true;
}
function manageChunks(budget) {
  const w = G.world, p = G.player, R = settings.renderDist;
  const pcx = Math.floor(p.pos[0] / 16), pcz = Math.floor(p.pos[2] / 16);
  const t0 = performance.now();
  // Edited chunks first, so changes show at once.
  let urgent = 0;
  for (const c of w.chunks.values()) if (c.urgent && c.generated) { remesh(c); if (++urgent >= 3) break; }
  for (const [dx, dz] of offsets(R + 1)) {
    if (!w.chunks.has(ck(pcx + dx, pcz + dz))) { getOrGen(pcx + dx, pcz + dz); if (performance.now() - t0 > budget * 0.5) break; }
  }
  for (const [dx, dz] of offsets(R)) {
    if (performance.now() - t0 > budget) break;
    const c = w.chunks.get(ck(pcx + dx, pcz + dz));
    if (c && c.dirty) remesh(c);
  }
  if ((G.clock * 2 | 0) !== G._lastPrune) {
    G._lastPrune = G.clock * 2 | 0;
    for (const [k, c] of w.chunks) {
      const dx = c.cx - pcx, dz = c.cz - pcz;
      if (dx * dx + dz * dz > (R + 3) * (R + 3)) { G.renderer.freeChunk(c); w.chunks.delete(k); }
    }
  }
}

// ---- environment ------------------------------------------------------------
const mix3 = (a, b, t) => [lerp(a[0], b[0], t), lerp(a[1], b[1], t), lerp(a[2], b[2], t)];
function computeEnv(t) {
  const a = (t - 0.25) * Math.PI * 2;
  let sd = [Math.cos(a), Math.sin(a), 0.32];
  const l = Math.hypot(...sd); sd = sd.map(v => v / l);
  const e = sd[1];
  const day = smoothstep(-0.1, 0.22, e), night = 1 - smoothstep(-0.22, 0.02, e);
  const ss = Math.exp(-Math.pow((e - 0.03) / 0.14, 2));
  let zenith = mix3([0.0015, 0.003, 0.009], [0.07, 0.2, 0.58], day);
  zenith = mix3(zenith, [0.14, 0.14, 0.3], ss * 0.55);
  let horizon = mix3([0.007, 0.01, 0.02], [0.46, 0.62, 0.86], day);
  horizon = mix3(horizon, [0.95, 0.46, 0.2], ss * 0.75);
  const glow = [1.1 * ss + 0.22 * day, 0.55 * ss + 0.2 * day, 0.22 * ss + 0.16 * day];
  const sunUp = smoothstep(-0.03, 0.07, e), warm = smoothstep(0.0, 0.4, e);
  let sunCol = mix3([1.0, 0.52, 0.24], [1.0, 0.93, 0.84], warm).map(c => c * 2.5 * sunUp);
  let lightDir = sd;
  if (e < -0.03) {
    lightDir = sd.map(v => -v);
    const mu = smoothstep(0.03, 0.15, -e);
    sunCol = [0.15, 0.19, 0.3].map(c => c * mu);
  }
  let ambient = mix3([0.03, 0.04, 0.075], [0.34, 0.42, 0.6], day);
  ambient = mix3(ambient, [0.42, 0.3, 0.26], ss * 0.35 * day);
  const exposure = lerp(0.86, 2.4, night);
  const sunDisk = mix3([14, 5, 1.5], [16, 14, 11], warm).map(c => c * sunUp);
  const fogCol = [0.012, 0.05, 0.065].map(c => c * (0.15 + 0.85 * day));
  return { sunDir: new Float32Array(sd), lightDir: new Float32Array(lightDir), sunCol: new Float32Array(sunCol),
    zenith: new Float32Array(zenith), horizon: new Float32Array(horizon), glow: new Float32Array(glow),
    ambient: new Float32Array(ambient), night, day, exposure, sunDisk: new Float32Array(sunDisk), fogCol: new Float32Array(fogCol) };
}

// ---- matrices for the held item -----------------------------------------
function mTrans(x, y, z) { const m = M4.ident(); m[12] = x; m[13] = y; m[14] = z; return m; }
function mScale(s) { const m = M4.ident(); m[0] = m[5] = m[10] = s; return m; }
function mRotY(a) { const m = M4.ident(), c = Math.cos(a), s = Math.sin(a); m[0] = c; m[2] = -s; m[8] = s; m[10] = c; return m; }
function mRotX(a) { const m = M4.ident(), c = Math.cos(a), s = Math.sin(a); m[5] = c; m[6] = s; m[9] = -s; m[10] = c; return m; }

// ---- inventory --------------------------------------------------------------
function count(id) { return settings.creative ? Infinity : (G.inv[id] || 0); }
function addItem(id, n) {
  if (settings.creative || !id) return;
  G.inv[id] = (G.inv[id] || 0) + n;
  if (!G.hotbar.includes(id)) { const e = G.hotbar.indexOf(0); if (e >= 0) G.hotbar[e] = id; }
  refreshHotbar();
}
function takeItem(id, n) {
  if (settings.creative) return true;
  if ((G.inv[id] || 0) < n) return false;
  G.inv[id] -= n;
  if (!G.inv[id]) { delete G.inv[id]; const i = G.hotbar.indexOf(id); if (i >= 0) G.hotbar[i] = 0; }
  refreshHotbar();
  return true;
}
function selected() { return G.hotbar[G.sel] || 0; }

// ---- block actions --------------------------------------------------------
function breakTime(b, y) {
  if (settings.creative) return y === 0 ? Infinity : 0.14;
  const h = BLOCKS[b].hard;
  return h < 0 ? Infinity : Math.max(0.05, h * 0.75);
}
function linColor(layer) { return G.tex.avg[layer].map(c => Math.pow(c / 255, 2.2)); }
function lightTint(x, y, z) {
  const [sky, blk] = G.world.lightAt(x, y, z), env = G.env;
  const s = sky / 15, b = blk / 15, open = s > 0.8 ? 0.55 : 0;
  return [0, 1, 2].map(i => env.sunCol[i] * open + env.ambient[i] * s * s + [1, 0.58, 0.28][i] * b * b * 1.8 + 0.006);
}
function spawnParticles(x, y, z, id, n) {
  const def = BLOCKS[id], col = linColor(def.side), lt = lightTint(x, y + 1, z);
  for (let i = 0; i < n && G.parts.length < 1400; i++) {
    const v = 0.7 + Math.random() * 0.6;
    G.parts.push({ p: [x + 0.15 + Math.random() * 0.7, y + 0.15 + Math.random() * 0.7, z + 0.15 + Math.random() * 0.7],
      v: [(Math.random() - 0.5) * 3, Math.random() * 3.5, (Math.random() - 0.5) * 3], life: 0.5 + Math.random() * 0.7,
      size: 0.05 + Math.random() * 0.07, c: [col[0] * lt[0] * v, col[1] * lt[1] * v, col[2] * lt[2] * v] });
  }
}
function buzz(ms) {
  try { if (window.AndroidHost) AndroidHost.vibrate(ms); else if (navigator.vibrate) navigator.vibrate(ms); } catch (e) {}
}
function breakBlock(t) {
  const w = G.world, b = w.get(t.x, t.y, t.z);
  if (!b || b === B.WATER) return;
  buzz(14);
  w.set(t.x, t.y, t.z, B.AIR, 0);
  Sound.breakBlock(b);
  spawnParticles(t.x, t.y, t.z, b, BLOCKS[b].kind === K_PLANT ? 8 : 26);
  if (!settings.creative) {
    let d = BLOCKS[b].drop;
        if (d) { addItem(d, 1); Sound.pop(); }
  }
  // Plants and torches resting on it pop off.
  const above = w.get(t.x, t.y + 1, t.z);
  if (KIND[above] === K_PLANT || KIND[above] === K_TORCH) {
    w.set(t.x, t.y + 1, t.z, B.AIR, 0);
    spawnParticles(t.x, t.y + 1, t.z, above, 6);
    if (!settings.creative && (above === B.TORCH || above === B.FLOWER_R || above === B.FLOWER_Y)) addItem(above, 1);
  }
  // Water next to the hole flows in.
  G.swing = 1;
}
function canPlaceAt(id, x, y, z) {
  const w = G.world, cur = w.get(x, y, z);
  if (!REPLACEABLE[cur] || y < 1 || y >= CH) return false;
  const below = w.get(x, y - 1, z), kind = BLOCKS[id].kind;
  if (kind === K_PLANT) return below === B.GRASS || below === B.DIRT;
  if (kind === K_TORCH) return OPAQUE[below] === 1;
  if (SOLID[id]) {
    const p = G.player.pos;
    if (x + 1 > p[0] - HALF_W && x < p[0] + HALF_W && z + 1 > p[2] - HALF_W && z < p[2] + HALF_W && y + 1 > p[1] && y < p[1] + G.player.height) return false;
  }
  return true;
}
function placeBlock(t) {
  const id = selected();
  if (!isPlaceable(id) || count(id) < 1) return false;
  let x = t.px, y = t.py, z = t.pz;
  if (REPLACEABLE[t.b] && t.b !== B.WATER) { x = t.x; y = t.y; z = t.z; }
  if (!canPlaceAt(id, x, y, z)) return false;
  G.world.set(x, y, z, id, 0);
  takeItem(id, 1);
  Sound.place(id);
  G.swing = 1;
  return true;
}
// ---- creatures, combat and food ----------------------------------------------
function bindMobs() {
  Mobs.onSound = (kind, pos) => Sound.voice(kind, pos, G.player.eye(), G.player.yaw);
  Mobs.onAttackPlayer = (m, dmg, k) => {
    const p = G.player;
    if (p.dead || settings.creative) return;
    p.hurt(dmg);
    p.vel[0] += k[0] * 7; p.vel[2] += k[1] * 7; p.vel[1] = Math.max(p.vel[1], 4.2); p.onGround = false;
    G.lastHurtBy = m.type; G.lastHurtT = G.clock;
  };
  Mobs.onDeath = m => {
    const d = m.d, pal = m.palette, c = pal.fur || pal.scale || [0.5, 0.5, 0.5];
    for (let i = 0; i < 14; i++) {
      G.parts.push({ p: [m.pos[0] + (Math.random() - 0.5) * d.hw * 2, m.pos[1] + Math.random() * d.h * 0.6, m.pos[2] + (Math.random() - 0.5) * d.hw * 2],
        v: [(Math.random() - 0.5) * 1.5, 1 + Math.random() * 2, (Math.random() - 0.5) * 1.5], life: 0.5 + Math.random() * 0.5,
        size: 0.06 + Math.random() * 0.06, c: [0.5 + c[0] * 0.3, 0.5 + c[1] * 0.3, 0.5 + c[2] * 0.3].map(v => v * (m.light[0] / 15 * 0.9 + 0.1)) });
    }
  };
}
function mobDied(m) {
  if (!m.killedByPlayer || settings.creative) return;
  const got = [];
  for (const [id, n] of m.d.drops) { addItem(id, n); got.push(n + ' ' + itemName(id)); }
  if (got.length) { Sound.pop(); toast('+ ' + got.join(', ')); }
}
function attackMob(m) {
  if (G.atkCD > 0) return;
  const spear = selected() === ITEM_SPEAR;
  G.atkCD = spear ? 0.55 : 0.42;
  const dmg = spear ? ITEMS[ITEM_SPEAR].damage : 2;
  Mobs.hurt(m, dmg, G.player.pos, true);
  if (m.deadT === 0) mobDied(m);
  Sound.hit(); buzz(22);
  G.swing = 1;
  const c = m.palette.fur || m.palette.scale || [0.5, 0.5, 0.5], lt = m.light[0] / 15 * 0.9 + 0.1;
  for (let i = 0; i < 5; i++) G.parts.push({ p: [m.pos[0], m.pos[1] + m.d.h * 0.6, m.pos[2]],
    v: [(Math.random() - 0.5) * 2.5, Math.random() * 2.5, (Math.random() - 0.5) * 2.5], life: 0.3 + Math.random() * 0.3,
    size: 0.04 + Math.random() * 0.03, c: [c[0] * lt, c[1] * lt, c[2] * lt] });
}
function tryEat() {
  const id = selected(), it = ITEMS[id];
  if (!it || !it.heal || count(id) < 1 || G.eatCD > 0) return false;
  const p = G.player;
  if (p.health >= 20 && !settings.creative) { toast('You are not hungry'); G.eatCD = 0.8; return true; }
  G.eatCD = 0.9;
  p.health = Math.min(20, p.health + it.heal);
  takeItem(id, 1);
  Sound.eat(); G.swing = 1;
  toast(id === ITEM_MEAT || id === ITEM_FISH ? 'Raw… better cooked with coal' : 'Tasty');
  return true;
}
// A tap or right click: strike an animal in reach, eat what's in hand, or place a block.
function useAction() {
  if (G.targetMob) { attackMob(G.targetMob); return; }
  if (tryEat()) return;
  if (G.target) placeBlock(G.target);
}
function pickBlock() {
  const t = G.target;
  if (!t || !settings.creative) return;
  const i = G.hotbar.indexOf(t.b);
  if (i >= 0) G.sel = i; else G.hotbar[G.sel] = t.b;
  refreshHotbar(); toast(itemName(t.b));
}

// ---- update ----------------------------------------------------------------
function readInput() {
  const k = G.keys, inp = G.input;
  let fwd = (k.KeyW || k.ArrowUp ? 1 : 0) - (k.KeyS || k.ArrowDown ? 1 : 0);
  let str = (k.KeyD || k.ArrowRight ? 1 : 0) - (k.KeyA || k.ArrowLeft ? 1 : 0);
  let sprint = !!(k.ControlLeft || k.ControlRight || G.dblW);
  if (Touch.joy) { fwd = -Touch.joy.y; str = Touch.joy.x; sprint = sprint || Touch.joy.mag > 0.93; }
  inp.fwd = fwd; inp.str = str; inp.sprint = sprint;
  inp.jump = !!(k.Space || Touch.jump);
  inp.sneak = !!(k.ShiftLeft || k.ShiftRight || (G.player.flying ? Touch.sneakHeld : G.sneakToggle));
}
function update(dt) {
  const p = G.player, w = G.world;
  G.clock += dt;
  G.time = (G.time + dt / DAY_LEN) % 1;
  if (!w.chunks.get(ck(Math.floor(p.pos[0] / 16), Math.floor(p.pos[2] / 16)))?.mesh) return; // wait for the ground
  readInput();
  p.update(dt, G.input);
  for (const [ev, a] of p.events) {
    if (ev === 'step') Sound.step(a);
    else if (ev === 'land') Sound.land(a);
    else if (ev === 'hurt') { Sound.hurt(); buzz(60); }
    else if (ev === 'splash') Sound.splash(true);
    else if (ev === 'swim') Sound.swim();
  }
  p.events.length = 0;
  if (p.dead) { showDeath(); return; }
  w.updateFalling(dt);
  Mobs.enabled = settings.animals; Mobs.hostile = settings.predators;
  G.spawnT -= dt;
  if (G.spawnT <= 0) { G.spawnT = 0.7; const d = p.dir(); Mobs.spawnTick(w, p, G.env, settings.renderDist, [d[0], 0, d[2]]); }
  Mobs.update(dt, w, p, G.env, settings.creative);
  G.atkCD -= dt; G.eatCD -= dt;
  G.waterT += dt;
  if (G.waterT > 0.3) { G.waterT = 0; w.waterTick(300); }
  // Aim.
  const eye = p.eye(), dir = p.dir();
  G.target = raycast(w, eye, dir, settings.creative ? 7 : 5);
  const mh = Mobs.raycast(eye, dir, selected() === ITEM_SPEAR ? 4.6 : 3.6);
  G.targetMob = null;
  if (mh && (!G.target || mh.t < G.target.t)) { G.targetMob = mh.mob; G.target = null; }
  const t = G.target;
  if (G.breaking && G.targetMob) attackMob(G.targetMob);
  if (G.breaking && t) {
    const key = t.x + ',' + t.y + ',' + t.z;
    if (key !== G.breakKey) { G.breakKey = key; G.breakT = 0; }
    const bt = breakTime(t.b, t.y);
    G.breakT += dt / bt;
    G.digCD -= dt;
    if (G.digCD <= 0 && bt > 0.2) { G.digCD = 0.24; Sound.dig(t.b); G.swing = Math.max(G.swing, 0.6); if (Math.random() < 0.5) spawnParticles(t.x, t.y, t.z, t.b, 2); }
    if (G.breakT >= 1) { breakBlock(t); G.breakT = settings.creative ? -1.2 : 0; G.breakKey = null; }
  } else { G.breakT = 0; G.breakKey = null; }
  if (G.placeHeld) { G.placeCD -= dt; if (G.placeCD <= 0) { useAction(); G.placeCD = 0.25; } }
  G.swing = Math.max(0, G.swing - dt * 4);
  // Particles.
  const ps = G.parts;
  for (let i = ps.length - 1; i >= 0; i--) {
    const q = ps[i];
    q.life -= dt;
    if (q.life <= 0) { ps.splice(i, 1); continue; }
    q.v[1] -= 16 * dt;
    const nx = q.p[0] + q.v[0] * dt, ny = q.p[1] + q.v[1] * dt, nz = q.p[2] + q.v[2] * dt;
    if (SOLID[w.get(Math.floor(nx), Math.floor(ny), Math.floor(nz))]) { q.v[0] *= 0.4; q.v[2] *= 0.4; q.v[1] = 0; }
    else { q.p[0] = nx; q.p[1] = ny; q.p[2] = nz; }
  }
  for (const f of w.falling) f.light = w.lightAt(f.x, Math.floor(f.fy + 0.5), f.z);
  // Sound environment.
  const [sky] = w.lightAt(Math.floor(eye[0]), Math.floor(eye[1]), Math.floor(eye[2]));
  Sound.ambient(dt, sky / 15, eye[1], G.env ? G.env.day : 1, p.eyeInWater);
  G.saveT += dt;
  if (G.saveT > 20) { G.saveT = 0; save(); }
  updateHUD();
}

// ---- draw ------------------------------------------------------------------
function draw(dt) {
  const r = G.renderer, p = G.player, cv = r.canvas;
  G.env = computeEnv(G.time);
  if (!G.started) p.yaw += dt * 0.04; // slow pan behind the title screen
  const eye = p.eye(), dir = p.dir();
  const fovT = settings.fov + (p.sprint && Math.hypot(p.vel[0], p.vel[2]) > 4.5 ? 8 : 0) - (p.eyeInWater ? 6 : 0);
  G.fovNow += (fovT - G.fovNow) * Math.min(1, dt * 8);
  const far = settings.renderDist * 16 + 40;
  const proj = M4.persp(G.fovNow * Math.PI / 180, cv.width / cv.height, 0.05, far + 200);
  const view = M4.lookAt(eye, [eye[0] + dir[0], eye[1] + dir[1], eye[2] + dir[2]], [0, 1, 0]);
  const vp = M4.mul(proj, view);
  const ps = G.parts, pb = G.partBuf;
  let n = 0;
  for (const q of ps) {
    if (n >= 1500) break;
    const o = n * 7;
    pb[o] = q.p[0]; pb[o + 1] = q.p[1]; pb[o + 2] = q.p[2]; pb[o + 3] = q.size * Math.min(1, q.life * 3);
    pb[o + 4] = q.c[0]; pb[o + 5] = q.c[1]; pb[o + 6] = q.c[2]; n++;
  }
  let hand = null, handItems = null;
  const id = selected();
  if (G.started && id >= 100 && ITEM_MODELS[id]) {
    const s = G.swing, sw = Math.sin(s * Math.PI), bob = p.bobAmt, ph = p.bobPhase;
    const spear = id === ITEM_SPEAR;
    const local = spear
      ? M4.mul(M4.mul(M4.mul(mTrans(0.36 + Math.sin(ph) * 0.02 * bob, -0.36 - Math.abs(Math.cos(ph)) * 0.025 * bob, -0.62 - sw * 0.4), mRotY(0.14)), mRotX(0.12 - sw * 0.12)), mScale(0.6))
      : M4.mul(M4.mul(M4.mul(mTrans(0.44 + Math.sin(ph) * 0.02 * bob, -0.33 - Math.abs(Math.cos(ph)) * 0.025 * bob - sw * 0.1, -0.85 + sw * 0.2), mRotY(0.55)), mRotX(0.45 - sw * 0.6)), mScale(0.8));
    const lt = G.world.lightAt(Math.floor(eye[0]), Math.floor(eye[1]), Math.floor(eye[2]));
    const mdl = ITEM_MODELS[id];
    const nI = writeParts(Mobs.handInst, 0, 16, M4.mul(M4.invert(view), local), mdl.parts, mdl.palette, null, [lt[0] / 15, lt[1] / 15, 0]);
    handItems = { data: Mobs.handInst, n: nI };
  }
  if (G.started && id && id < 100) {
    const s = G.swing, sw = Math.sin(s * Math.PI);
    const bob = p.bobAmt, ph = p.bobPhase;
    const local = M4.mul(M4.mul(M4.mul(
      mTrans(0.5 + Math.sin(ph) * 0.02 * bob, -0.48 - Math.abs(Math.cos(ph)) * 0.025 * bob - sw * 0.12, -0.82 - sw * 0.1),
      mRotY(0.72 - sw * 0.3)), mRotX(-0.1 - sw * 0.6)), mScale(BLOCKS[id].kind === K_PLANT || BLOCKS[id].kind === K_TORCH ? 0.5 : 0.36));
    const lt = G.world.lightAt(Math.floor(eye[0]), Math.floor(eye[1]), Math.floor(eye[2]));
    hand = { id, model: M4.mul(M4.invert(view), local), light: lt };
  }
  const flick = 0.92 + 0.05 * Math.sin(G.clock * 13.1) + 0.03 * Math.sin(G.clock * 29.7);
  r.render({
    cam: eye, view, proj, vp, env: G.env, time: G.clock, chunks: Array.from(G.world.chunks.values()),
    shadows: settings.shadows, clouds: settings.clouds, wind: settings.wind,
    underwater: p.eyeInWater, fogDensity: p.eyeInWater ? 0.075 : 0.0032, fogEnd: p.eyeInWater ? 1e9 : settings.renderDist * 16,
    flicker: flick, falling: G.world.falling, particles: { data: pb, n },
    target: G.started && G.target ? [G.target.x, G.target.y, G.target.z] : null,
    breakProgress: Math.max(0, G.breakT), hand, handItems,
    mobs: { data: Mobs.inst, n: Mobs.instances(eye, far) },
  });
  $('fx-water').style.opacity = p.eyeInWater ? 1 : 0;
  $('fx-hurt').style.opacity = p.hurtFlash * 0.9;
}

let lastT = 0, fpsAcc = 0, fpsN = 0;
function loop(now) {
  const dt = Math.min(0.05, Math.max(0.001, (now - lastT) / 1000 || 0.016));
  lastT = now;
  if (!G.paused) update(dt);
  manageChunks(G.paused ? 14 : 6);
  draw(dt);
  fpsAcc += dt; fpsN++;
  if (fpsAcc > 0.5) { G.fps = fpsN / fpsAcc; fpsAcc = 0; fpsN = 0; if (settings.debug) updateDebug(); }
  requestAnimationFrame(loop);
}

// ---- interface -------------------------------------------------------------
function resize() {
  const cv = $('c'), dpr = Math.min(window.devicePixelRatio || 1, 2) * settings.scale;
  cv.width = Math.round(innerWidth * dpr); cv.height = Math.round(innerHeight * dpr);
}
let toastTimer = 0;
function toast(msg) {
  const t = $('toast'); t.textContent = msg; t.style.opacity = 1;
  clearTimeout(toastTimer); toastTimer = setTimeout(() => t.style.opacity = 0, 1400);
}
function buildHotbar() {
  const hb = $('hotbar'); hb.innerHTML = '';
  for (let i = 0; i < 9; i++) {
    const s = document.createElement('div'); s.className = 'slot';
    s.innerHTML = '<img alt=""><b></b>';
    s.addEventListener('pointerdown', e => { e.stopPropagation(); selectSlot(i); });
    hb.appendChild(s);
  }
  refreshHotbar();
}
function refreshHotbar() {
  const slots = $('hotbar').children;
  for (let i = 0; i < 9; i++) {
    const id = G.hotbar[i], s = slots[i];
    if (!s) continue;
    s.classList.toggle('sel', i === G.sel);
    const img = s.firstChild;
    if (id) { if (img.dataset.id != id) { img.src = G.icons[id]; img.dataset.id = id; } img.style.display = ''; }
    else img.style.display = 'none';
    s.lastChild.textContent = id && !settings.creative ? (G.inv[id] || 0) : '';
  }
}
function selectSlot(i) {
  G.sel = (i + 9) % 9; refreshHotbar();
  const id = selected(); if (id) toast(itemName(id));
}
function updateHUD() {
  const p = G.player;
  $('bars').style.display = settings.creative ? 'none' : '';
  $('hp').querySelector('i').style.width = (p.health / 20 * 100) + '%';
  $('o2').style.display = p.air < 9.95 ? '' : 'none';
  $('o2').querySelector('i').style.width = (Math.max(0, p.air) / 10 * 100) + '%';
  $('bFly').style.display = settings.creative ? '' : 'none';
  $('bFly').classList.toggle('on', p.flying);
  $('bSneak').classList.toggle('on', G.sneakToggle && !p.flying);
}
function updateDebug() {
  const p = G.player, r = G.renderer;
  $('debug').textContent = `${G.fps.toFixed(0)} fps\n${p.pos.map(v => v.toFixed(1)).join(' ')}\n` +
    `chunks ${r.stats.chunks}/${G.world.chunks.size}  tris ${(r.stats.tris / 1000).toFixed(0)}k\n` +
    `time ${(G.time * 24).toFixed(1)}h  water ${G.world.waterQ.size}  creatures ${Mobs.list.length}`;
}

function openMenu() {
  G.paused = true;
  $('menu').classList.remove('hidden');
  $('hud').classList.add('hidden'); $('touch').classList.add('hidden');
  $('mPlay').textContent = G.started ? 'Resume' : 'Play';
  if (document.pointerLockElement) document.exitPointerLock();
  G.breaking = false; G.placeHeld = false; G.keys = {}; Touch.reset();
  syncSettingsUI();
}
function closeMenu() {
  Sound.init(); Sound.setEnabled(settings.sound);
  $('menu').classList.add('hidden');
  $('hud').classList.remove('hidden');
  if (IS_TOUCH) $('touch').classList.remove('hidden');
  if (!G.started) { G.started = true; if (!loadJSON(SAVE_KEY)) G.player.yaw = Math.PI * 0.75; }
  G.paused = false;
  if (!IS_TOUCH) lockPointer();
  if (IS_TOUCH && document.documentElement.requestFullscreen && !document.fullscreenElement && !window.AndroidHost) document.documentElement.requestFullscreen().catch(() => {});
  saveSettings();
}
function lockPointer() { const c = $('c'); if (c.requestPointerLock) { try { const r = c.requestPointerLock(); if (r && r.catch) r.catch(() => {}); } catch (e) {} } }

function openInventory() {
  G.paused = true; G.breaking = false; G.placeHeld = false; Touch.reset();
  if (document.pointerLockElement) { G.invFromLock = true; document.exitPointerLock(); }
  $('inv').classList.remove('hidden');
  buildInventory();
}
function closeInventory() {
  $('inv').classList.add('hidden');
  G.paused = false;
  if (!IS_TOUCH) lockPointer();
  saveSoon();
}
function buildInventory() {
  const grid = $('invGrid'); grid.innerHTML = '';
  const ids = settings.creative ? CREATIVE_LIST : Object.keys(G.inv).map(Number).filter(id => G.inv[id] > 0);
  $('invTitle').textContent = settings.creative ? 'All blocks' : 'Backpack';
  if (!ids.length) grid.innerHTML = '<p class="hint">Empty. Hold on a block to dig it up; what you dig goes here.</p>';
  for (const id of ids) {
    const d = document.createElement('div'); d.className = 'item';
    d.innerHTML = `<img src="${G.icons[id]}" alt=""><span>${itemName(id)}</span>` + (settings.creative ? '' : `<b>${G.inv[id]}</b>`);
    d.addEventListener('click', () => {
      const j = G.hotbar.indexOf(id); if (j >= 0 && j !== G.sel) G.hotbar[j] = G.hotbar[G.sel];
      G.hotbar[G.sel] = id; refreshHotbar(); toast(itemName(id)); Sound.click();
    });
    grid.appendChild(d);
  }
  $('craftBox').style.display = settings.creative ? 'none' : '';
  const cr = $('craft'); cr.innerHTML = '';
  for (const r of RECIPES) {
    const ok = r.need.every(([id, n]) => (G.inv[id] || 0) >= n);
    const d = document.createElement('div'); d.className = 'recipe';
    d.innerHTML = r.need.map(([id, n]) => `<img src="${G.icons[id]}" title="${itemName(id)}">${n}`).join(' + ') +
      ` &rarr; <img src="${G.icons[r.out]}">${r.n} ${itemName(r.out)} `;
    const b = document.createElement('button'); b.textContent = 'Make'; b.disabled = !ok;
    b.addEventListener('click', () => {
      if (!r.need.every(([id, n]) => (G.inv[id] || 0) >= n)) return;
      for (const [id, n] of r.need) takeItem(id, n);
      addItem(r.out, r.n); Sound.pop(); buildInventory();
    });
    d.appendChild(b); cr.appendChild(d);
  }
}
function showDeath() {
  if (!$('dead').classList.contains('hidden')) return;
  G.paused = true; G.breaking = false; Touch.reset();
  if (document.pointerLockElement) document.exitPointerLock();
  const by = G.clock - G.lastHurtT < 4 ? G.lastHurtBy : null;
  $('deadWhy').textContent = by === 'wolf' ? 'The wolf pack caught you.' : by === 'bear' ? 'A bear mauled you in the dark.' : by === 'boar' ? 'A boar gored you.'
    : G.player.air <= 0.5 ? 'You ran out of air.' : G.player.pos[1] < -10 ? 'You fell out of the world.' : 'That was a long way down.';
  $('dead').classList.remove('hidden');
}
function respawn() {
  const p = G.player;
  p.dead = false; p.health = 20; p.air = 10; p.vel = [0, 0, 0]; p.pos = G.spawn.slice(); p.fallTop = null;
  $('dead').classList.add('hidden');
  G.lastHurtBy = null;
  for (const m of Mobs.list) if (m.d.ai === 'predator' || m.provoked > 0) m.pos[1] = -999; // shoo hunters away
  Mobs.list = Mobs.list.filter(m => m.pos[1] > -900);
  G.paused = false;
  if (!IS_TOUCH) lockPointer();
}

function syncSettingsUI() {
  const s = settings;
  $('sDist').value = s.renderDist; $('vDist').textContent = s.renderDist + ' chunks';
  $('sScale').value = s.scale; $('vScale').textContent = Math.round(s.scale * 100) + '%';
  $('sFov').value = s.fov; $('vFov').textContent = s.fov + '°';
  $('sSens').value = s.sens; $('vSens').textContent = s.sens.toFixed(2);
  $('sTime').value = G.time; $('vTime').textContent = clockText(G.time);
  $('lTime').style.display = s.creative ? '' : 'none';
  $('tShadows').checked = s.shadows; $('tClouds').checked = s.clouds; $('tWind').checked = s.wind;
  $('tAuto').checked = s.autoJump; $('tSound').checked = s.sound; $('tCreative').checked = s.creative; $('tDebug').checked = s.debug;
  $('tAnimals').checked = s.animals; $('tPredators').checked = s.predators;
  $('debug').style.display = s.debug ? '' : 'none';
  $('help').textContent = IS_TOUCH
    ? 'Left thumb: walk (push to the edge to run). Drag elsewhere to look.\nTap to place a block, hold to dig. Tap an animal to strike it; tap with food in hand to eat.\nUp arrow: jump or swim; down arrow: crouch.'
    : 'WASD move, Space jump/swim, Shift crouch, Ctrl or double-tap W to run.\nLeft mouse dig or strike, right mouse place or eat, wheel or 1–9 pick, E backpack, F fly (creative).';
}
function clockText(t) { const h = (t * 24 + 0) % 24; return String(Math.floor(h)).padStart(2, '0') + ':' + String(Math.floor((h % 1) * 60)).padStart(2, '0'); }
function saveSettings() { try { localStorage.setItem(SETTINGS_KEY, JSON.stringify(settings)); } catch (e) {} }

function save() {
  const p = G.player;
  try {
    localStorage.setItem(SAVE_KEY, JSON.stringify({
      v: 1, seed: G.world.seed, edits: G.world.edits, time: G.time, spawn: G.spawn,
      player: { pos: p.pos, yaw: p.yaw, pitch: p.pitch, health: p.health, flying: p.flying },
      inv: G.inv, hotbar: G.hotbar, sel: G.sel,
    }));
  } catch (e) { toast('Could not save: storage is full'); }
}
let saveTimer = 0;
function saveSoon() { clearTimeout(saveTimer); saveTimer = setTimeout(save, 500); }

// ---- touch controls ---------------------------------------------------------
const Touch = {
  joy: null, joyId: null, joyOrigin: null, lookId: null, jump: false, sneakHeld: false, lastLook: null,
  reset() {
    this.joy = null; this.joyId = null; this.lookId = null; this.jump = false; this.sneakHeld = false;
    clearTimeout(this.holdTimer); G.breaking = false;
    const j = $('joy'); j.style.left = ''; j.style.bottom = ''; j.style.top = ''; $('knob').style.transform = '';
  },
};
function bindTouch() {
  const cv = $('c');
  cv.addEventListener('pointerdown', e => {
    if (e.pointerType !== 'touch' || G.paused) return;
    e.preventDefault();
    if (e.clientX < innerWidth * 0.4 && Touch.joyId === null) {
      Touch.joyId = e.pointerId; Touch.joyOrigin = [e.clientX, e.clientY]; Touch.joy = { x: 0, y: 0, mag: 0 };
      const j = $('joy'); j.style.left = (e.clientX - 65) + 'px'; j.style.top = (e.clientY - 65) + 'px'; j.style.bottom = 'auto';
      j.style.opacity = 0.9;
    } else if (Touch.lookId === null) {
      Touch.lookId = e.pointerId; Touch.lastLook = [e.clientX, e.clientY]; Touch.start = e.timeStamp; Touch.moved = 0;
      clearTimeout(Touch.holdTimer);
      Touch.holdTimer = setTimeout(() => { if (Touch.lookId !== null && Touch.moved < 14) G.breaking = true; }, 260);
    }
  });
  window.addEventListener('pointermove', e => {
    if (e.pointerType !== 'touch') return;
    if (e.pointerId === Touch.joyId) {
      const R = 58;
      let dx = e.clientX - Touch.joyOrigin[0], dy = e.clientY - Touch.joyOrigin[1];
      const m = Math.hypot(dx, dy); if (m > R) { dx *= R / m; dy *= R / m; }
      Touch.joy = { x: dx / R, y: dy / R, mag: Math.min(1, m / R) };
      $('knob').style.transform = `translate(${dx}px,${dy}px)`;
    } else if (e.pointerId === Touch.lookId) {
      const dx = e.clientX - Touch.lastLook[0], dy = e.clientY - Touch.lastLook[1];
      Touch.lastLook = [e.clientX, e.clientY]; Touch.moved += Math.abs(dx) + Math.abs(dy);
      const k = 0.0048 * settings.sens;
      G.player.yaw -= dx * k; G.player.pitch = clamp(G.player.pitch - dy * k, -1.55, 1.55);
    }
  });
  const up = e => {
    if (e.pointerType !== 'touch') return;
    if (e.pointerId === Touch.joyId) {
      Touch.joyId = null; Touch.joy = null; $('knob').style.transform = ''; $('joy').style.opacity = 0.55;
    } else if (e.pointerId === Touch.lookId) {
      clearTimeout(Touch.holdTimer);
      const quick = e.timeStamp - Touch.start < 280 && Touch.moved < 14;
      if (quick && !G.paused) { G.breaking = false; G.breakT = 0; useAction(); }
      Touch.lookId = null; G.breaking = false;
    }
  };
  window.addEventListener('pointerup', up); window.addEventListener('pointercancel', up);
  const hold = (id, on, off) => {
    const b = $(id);
    b.addEventListener('pointerdown', e => { e.preventDefault(); e.stopPropagation(); try { b.setPointerCapture(e.pointerId); } catch (err) {} on(); });
    b.addEventListener('pointerup', e => { e.preventDefault(); off && off(); });
    b.addEventListener('pointercancel', () => off && off());
  };
  hold('bJump', () => {
    const now = performance.now();
    if (settings.creative && now - G.lastJumpTap < 300) { G.player.flying = !G.player.flying; G.player.vel[1] = 0; }
    G.lastJumpTap = now; Touch.jump = true;
  }, () => Touch.jump = false);
  hold('bSneak', () => { Touch.sneakHeld = true; if (!G.player.flying) G.sneakToggle = !G.sneakToggle; }, () => Touch.sneakHeld = false);
  hold('bFly', () => { if (settings.creative) { G.player.flying = !G.player.flying; G.player.vel[1] = 0; } });
  hold('bInv', () => openInventory());
  hold('bMenu', () => openMenu());
}

// ---- keyboard and mouse -------------------------------------------------------
function bindDesktop() {
  const cv = $('c');
  window.addEventListener('keydown', e => {
    if (e.code === 'Escape') return;
    if (!$('inv').classList.contains('hidden')) { if (e.code === 'KeyE') closeInventory(); return; }
    if (G.paused) return;
    if (e.code === 'KeyW' && !e.repeat) { const now = performance.now(); G.dblW = now - (G.lastW || 0) < 280; G.lastW = now; }
    G.keys[e.code] = true;
    if (e.code.startsWith('Digit')) { const d = +e.code.slice(5); if (d >= 1 && d <= 9) selectSlot(d - 1); }
    if (e.code === 'KeyE') openInventory();
    if (e.code === 'KeyF' && settings.creative) { G.player.flying = !G.player.flying; G.player.vel[1] = 0; }
    if (e.code === 'Space' && !e.repeat) {
      const now = performance.now();
      if (settings.creative && now - G.lastJumpTap < 280) { G.player.flying = !G.player.flying; G.player.vel[1] = 0; }
      G.lastJumpTap = now;
    }
    if (e.code === 'F3') { settings.debug = !settings.debug; syncSettingsUI(); e.preventDefault(); }
    if (['Space', 'ArrowUp', 'ArrowDown', 'Tab'].includes(e.code)) e.preventDefault();
  });
  window.addEventListener('keyup', e => { G.keys[e.code] = false; if (e.code === 'KeyW') G.dblW = false; });
  cv.addEventListener('mousedown', e => {
    if (G.paused) return;
    if (!document.pointerLockElement) { lockPointer(); return; }
    if (e.button === 0) G.breaking = true;
    if (e.button === 2) { G.placeHeld = true; G.placeCD = 0; }
    if (e.button === 1) { pickBlock(); e.preventDefault(); }
  });
  window.addEventListener('mouseup', e => { if (e.button === 0) G.breaking = false; if (e.button === 2) G.placeHeld = false; });
  cv.addEventListener('contextmenu', e => e.preventDefault());
  window.addEventListener('mousemove', e => {
    if (document.pointerLockElement !== cv || G.paused) return;
    const k = 0.0022 * settings.sens;
    G.player.yaw -= e.movementX * k; G.player.pitch = clamp(G.player.pitch - e.movementY * k, -1.55, 1.55);
  });
  window.addEventListener('wheel', e => { if (!G.paused) selectSlot(G.sel + (e.deltaY > 0 ? 1 : -1)); }, { passive: true });
  document.addEventListener('pointerlockchange', () => {
    if (!document.pointerLockElement && !G.paused && G.started && $('inv').classList.contains('hidden') && $('dead').classList.contains('hidden')) openMenu();
  });
  window.addEventListener('keydown', e => {
    if (e.code !== 'Escape') return;
    if (!$('inv').classList.contains('hidden')) closeInventory();
    else if (!$('menu').classList.contains('hidden') && G.started) closeMenu();
  });
}

function bindUI() {
  bindTouch(); bindDesktop();
  $('mPlay').addEventListener('click', closeMenu);
  $('mNew').addEventListener('click', async () => {
    const b = $('mNew');
    if (b.dataset.armed !== '1') { b.dataset.armed = '1'; b.textContent = 'Tap again to replace this world'; setTimeout(() => { b.dataset.armed = ''; b.textContent = 'New world'; }, 3000); return; }
    b.dataset.armed = ''; b.textContent = 'New world';
    try { localStorage.removeItem(SAVE_KEY); } catch (e) {}
    $('loading').classList.remove('hidden'); setLoad(0, 'Shaping the land…');
    newWorld(true); G.started = false;
    await preload(p => setLoad(p));
    $('loading').classList.add('hidden');
    refreshHotbar(); save(); syncSettingsUI();
  });
  $('invClose').addEventListener('click', closeInventory);
  $('bRespawn').addEventListener('click', respawn);
  const range = (id, key, fn) => $(id).addEventListener('input', e => { settings[key] = parseFloat(e.target.value); fn && fn(); syncSettingsUI(); saveSettings(); });
  range('sDist', 'renderDist');
  range('sScale', 'scale', resize);
  range('sFov', 'fov');
  range('sSens', 'sens');
  $('sTime').addEventListener('input', e => { G.time = parseFloat(e.target.value); syncSettingsUI(); });
  const tog = (id, key, fn) => $(id).addEventListener('change', e => { settings[key] = e.target.checked; fn && fn(); syncSettingsUI(); saveSettings(); });
  tog('tShadows', 'shadows'); tog('tClouds', 'clouds'); tog('tWind', 'wind');
  tog('tAuto', 'autoJump', () => G.player.autoJump = settings.autoJump);
  tog('tSound', 'sound', () => Sound.setEnabled(settings.sound));
  tog('tDebug', 'debug');
  tog('tAnimals', 'animals'); tog('tPredators', 'predators', () => { if (!settings.predators) Mobs.list = Mobs.list.filter(m => m.d.ai !== 'predator'); });
  tog('tCreative', 'creative', () => {
    G.player.creative = settings.creative;
    if (!settings.creative) { G.player.flying = false; G.hotbar = G.hotbar.map(id => (G.inv[id] ? id : 0)); }
    else if (!G.hotbar.some(Boolean)) G.hotbar = defaultCreativeBar();
    refreshHotbar();
  });
  window.addEventListener('resize', resize);
  document.addEventListener('visibilitychange', () => { if (document.hidden) { save(); if (G.started && !G.paused) openMenu(); } });
  window.addEventListener('pagehide', save);
  // The Android wrapper calls these.
  window.onAndroidBack = () => {
    if (!$('inv').classList.contains('hidden')) closeInventory();
    else if (!$('dead').classList.contains('hidden')) respawn();
    else if ($('menu').classList.contains('hidden')) openMenu();
    else if (G.started) closeMenu();
    else return false; // title screen: let the app close
    return true;
  };
  window.onAndroidPause = () => { save(); if (G.started && !G.paused) openMenu(); };
}

boot();
