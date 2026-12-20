'use strict';
// Player movement: gravity, collision, swimming, sneaking at edges, sprinting,
// fall damage, drowning and head bob.

const GRAVITY = 20, JUMP_V = 7.3, HALF_W = 0.3;

class Player {
  constructor(world) {
    this.w = world;
    this.pos = [0, 90, 0]; this.vel = [0, 0, 0];
    this.yaw = 0; this.pitch = 0;
    this.onGround = false; this.inWater = false; this.eyeInWater = false;
    this.flying = false; this.sneak = false; this.sprint = false;
    this.health = 20; this.air = 10; this.dead = false;
    this.fallTop = null; this.hurtFlash = 0; this.regen = 0;
    this.bobPhase = 0; this.bobAmt = 0; this.eyeH = 1.62; this.lastStep = 0;
    this.height = 1.8;
    this.events = []; // 'step', 'land', 'hurt', 'splash'
    this.creative = false; this.autoJump = true;
  }
  solidBox(x0, y0, z0, x1, y1, z1) {
    for (let y = Math.floor(y0); y <= Math.floor(y1 - 1e-7); y++)
      for (let z = Math.floor(z0); z <= Math.floor(z1 - 1e-7); z++)
        for (let x = Math.floor(x0); x <= Math.floor(x1 - 1e-7); x++)
          if (this.w.solidAt(x, y, z)) return true;
    return false;
  }
  overlaps(p) {
    return this.solidBox(p[0] - HALF_W, p[1], p[2] - HALF_W, p[0] + HALF_W, p[1] + this.height, p[2] + HALF_W);
  }
  hasGroundUnder(x, z) {
    return this.solidBox(x - HALF_W, this.pos[1] - 0.08, z - HALF_W, x + HALF_W, this.pos[1] - 0.01, z + HALF_W);
  }
  moveAxis(a, d) {
    const p = this.pos, H = this.height;
    p[a] += d;
    if (!this.overlaps(p)) return false;
    if (a === 1) p[1] = d > 0 ? Math.floor(p[1] + H) - H - 1e-4 : Math.floor(p[1]) + 1 + 1e-4;
    else p[a] = d > 0 ? Math.floor(p[a] + HALF_W) - HALF_W - 1e-4 : Math.floor(p[a] - HALF_W) + 1 + HALF_W + 1e-4;
    if (this.overlaps(p)) p[a] -= d; // could not resolve: undo the move
    return true;
  }
  blockAt(dy) { return this.w.get(Math.floor(this.pos[0]), Math.floor(this.pos[1] + dy), Math.floor(this.pos[2])); }

  update(dt, inp) {
    if (this.dead) return;
    const w = this.w, v = this.vel;
    this.inWater = this.blockAt(0.1) === B.WATER || this.blockAt(0.8) === B.WATER;
    const eyeY = this.pos[1] + this.eyeH;
    const eb = w.get(Math.floor(this.pos[0]), Math.floor(eyeY), Math.floor(this.pos[2]));
    this.eyeInWater = eb === B.WATER && (eyeY - Math.floor(eyeY)) < 0.88;
    this.sneak = inp.sneak && !this.flying && !this.inWater;
    this.sprint = inp.sprint && inp.fwd > 0.5 && !this.sneak;
    // Desired horizontal velocity.
    const sy = Math.sin(this.yaw), cy = Math.cos(this.yaw);
    let wx = -sy * inp.fwd + cy * inp.str, wz = -cy * inp.fwd - sy * inp.str;
    const len = Math.hypot(wx, wz); if (len > 1) { wx /= len; wz /= len; }
    let speed = this.flying ? (this.sprint ? 21 : 10.5) : this.inWater ? (this.sprint ? 3.4 : 2.4)
      : this.sneak ? 1.35 : this.sprint ? 5.9 : 4.3;
    const accel = this.flying ? 6 : this.onGround ? 13 : this.inWater ? 4 : 2.0;
    const k = Math.min(1, accel * dt);
    v[0] += (wx * speed - v[0]) * k; v[2] += (wz * speed - v[2]) * k;
    if (this.flying) {
      const ty = (inp.jump ? 8 : 0) - (inp.sneak ? 8 : 0);
      v[1] += (ty - v[1]) * Math.min(1, 8 * dt);
    } else if (this.inWater) {
      v[1] -= 7 * dt; v[1] *= 1 - Math.min(1, 2.6 * dt);
      if (inp.jump) v[1] = Math.min(v[1] + 24 * dt, 3.3);
      v[0] *= 1 - Math.min(1, 1.5 * dt); v[2] *= 1 - Math.min(1, 1.5 * dt);
    } else {
      v[1] = Math.max(v[1] - GRAVITY * dt, -54);
      if (inp.jump && this.onGround) { v[1] = JUMP_V; this.onGround = false; }
    }
    // Move with collision, in small steps.
    const steps = Math.max(1, Math.ceil(Math.max(Math.abs(v[0]), Math.abs(v[1]), Math.abs(v[2])) * dt / 0.35));
    const sdt = dt / steps;
    const wasGround = this.onGround;
    let hitH = false, landed = false;
    for (let s = 0; s < steps; s++) {
      const guard = this.sneak && wasGround;
      const dx = v[0] * sdt, dz = v[2] * sdt;
      if (guard && !this.hasGroundUnder(this.pos[0] + dx, this.pos[2])) v[0] = 0;
      else if (this.moveAxis(0, dx)) { hitH = true; v[0] = 0; }
      if (guard && !this.hasGroundUnder(this.pos[0], this.pos[2] + dz)) v[2] = 0;
      else if (this.moveAxis(2, dz)) { hitH = true; v[2] = 0; }
      const dy = v[1] * sdt;
      if (this.moveAxis(1, dy)) {
        if (dy < 0) { this.onGround = true; landed = true; }
        v[1] = 0;
      } else if (dy !== 0) this.onGround = false;
    }
    if (!this.onGround && !this.flying) this.onGround = this.hasGroundUnder(this.pos[0], this.pos[2]) && v[1] <= 0;
    if (this.flying && this.onGround && !this.creative) this.flying = false;
    // Step up a single block when walking into it.
    if (hitH && this.onGround && this.autoJump && !this.flying && (Math.abs(inp.fwd) + Math.abs(inp.str)) > 0.3) {
      const fx = this.pos[0] + wx * 0.6, fz = this.pos[2] + wz * 0.6, fy = Math.floor(this.pos[1] + 0.01);
      if (w.solidAt(Math.floor(fx), fy, Math.floor(fz)) && !w.solidAt(Math.floor(fx), fy + 1, Math.floor(fz)) &&
          !w.solidAt(Math.floor(fx), fy + 2, Math.floor(fz)) && !w.solidAt(Math.floor(this.pos[0]), fy + 2, Math.floor(this.pos[2]))) {
        v[1] = JUMP_V; this.onGround = false;
      }
    }
    // Climb out of water onto a ledge.
    if (this.inWater && hitH && inp.jump) v[1] = Math.max(v[1], 5.5);
    // Fall damage.
    if (this.flying || this.inWater) this.fallTop = null;
    else if (!this.onGround) this.fallTop = this.fallTop === null ? this.pos[1] : Math.max(this.fallTop, this.pos[1]);
    if (this.onGround && !wasGround) {
      const dist = this.fallTop === null ? 0 : this.fallTop - this.pos[1];
      this.fallTop = null;
      if (dist > 0.6) this.events.push(['land', dist]);
      if (dist > 3.6 && !this.creative) this.hurt(Math.floor(dist - 3));
    }
    if (this.inWater && !this._wasInWater && Math.abs(v[1]) > 3) this.events.push(['splash']);
    this._wasInWater = this.inWater;
    // Air and drowning.
    if (this.eyeInWater && !this.creative) {
      this.air -= dt;
      if (this.air < 0) { this.air += 1; this.hurt(2); }
    } else this.air = Math.min(10, this.air + dt * 4);
    if (!this.creative && this.health < 20) { this.regen += dt; if (this.regen > 4) { this.regen = 0; this.health++; } }
    if (this.pos[1] < -20) this.hurt(100);
    // Head bob and footsteps.
    const hs = Math.hypot(v[0], v[2]);
    const walking = this.onGround && hs > 0.6 && !this.flying;
    this.bobAmt += ((walking ? Math.min(1, hs / 4.3) : 0) - this.bobAmt) * Math.min(1, dt * 8);
    if (walking) {
      this.bobPhase += hs * dt * 1.85;
      const st = Math.floor(this.bobPhase / Math.PI);
      if (st !== this.lastStep) { this.lastStep = st; this.events.push(['step', this.blockAt(-0.2)]); }
    } else if (this.inWater && hs > 0.8) {
      this.bobPhase += hs * dt * 1.2;
      const st = Math.floor(this.bobPhase / Math.PI);
      if (st !== this.lastStep) { this.lastStep = st; this.events.push(['swim']); }
    }
    const targetEye = this.sneak ? 1.46 : 1.62;
    this.eyeH += (targetEye - this.eyeH) * Math.min(1, dt * 12);
    this.hurtFlash = Math.max(0, this.hurtFlash - dt * 2);
  }
  hurt(n) {
    if (this.creative || this.dead) return;
    this.health -= n; this.hurtFlash = 1; this.events.push(['hurt']);
    if (this.health <= 0) { this.health = 0; this.dead = true; }
  }
  eye() {
    const b = this.bobAmt;
    const s = Math.sin(this.bobPhase), c = Math.cos(this.yaw);
    const side = s * 0.035 * b, up = (Math.abs(Math.cos(this.bobPhase)) - 0.6) * 0.06 * b;
    return [this.pos[0] + c * side, this.pos[1] + this.eyeH + up, this.pos[2] - Math.sin(this.yaw) * side];
  }
  dir() {
    const cp = Math.cos(this.pitch);
    return [-Math.sin(this.yaw) * cp, Math.sin(this.pitch), -Math.cos(this.yaw) * cp];
  }
}

// Voxel ray cast (DDA). Returns the first non-air, non-water block.
function raycast(world, o, d, maxD) {
  let x = Math.floor(o[0]), y = Math.floor(o[1]), z = Math.floor(o[2]);
  const sx = d[0] > 0 ? 1 : -1, sy = d[1] > 0 ? 1 : -1, sz = d[2] > 0 ? 1 : -1;
  const tdx = Math.abs(1 / d[0]), tdy = Math.abs(1 / d[1]), tdz = Math.abs(1 / d[2]);
  let tx = (d[0] > 0 ? x + 1 - o[0] : o[0] - x) * tdx;
  let ty = (d[1] > 0 ? y + 1 - o[1] : o[1] - y) * tdy;
  let tz = (d[2] > 0 ? z + 1 - o[2] : o[2] - z) * tdz;
  let n = [0, 0, 0], t = 0;
  for (let i = 0; i < 64; i++) {
    const b = world.get(x, y, z);
    if (b !== B.AIR && b !== B.WATER) {
      return { x, y, z, b, n, px: x + n[0], py: y + n[1], pz: z + n[2], t };
    }
    if (tx < ty && tx < tz) { t = tx; x += sx; tx += tdx; n = [-sx, 0, 0]; }
    else if (ty < tz) { t = ty; y += sy; ty += tdy; n = [0, -sy, 0]; }
    else { t = tz; z += sz; tz += tdz; n = [0, 0, -sz]; }
    if (t > maxD) break;
  }
  return null;
}
