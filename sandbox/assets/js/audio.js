'use strict';
// Synthesised sound: filtered noise for footsteps, digging and breaking,
// a low thump for placing, wind and the odd bird call.

const Sound = {
  ctx: null, master: null, noise: null, on: true, wind: null, windGain: null, nextBird: 4,
  init() {
    if (this.ctx) { if (this.ctx.state === 'suspended') this.ctx.resume(); return; }
    const AC = window.AudioContext || window.webkitAudioContext;
    if (!AC) return;
    const ctx = this.ctx = new AC();
    this.master = ctx.createGain(); this.master.gain.value = 0.8; this.master.connect(ctx.destination);
    const len = ctx.sampleRate * 2, buf = ctx.createBuffer(1, len, ctx.sampleRate), d = buf.getChannelData(0);
    for (let i = 0; i < len; i++) d[i] = Math.random() * 2 - 1;
    this.noise = buf;
    // Brown-ish noise loop for wind.
    const wb = ctx.createBuffer(1, len, ctx.sampleRate), wd = wb.getChannelData(0);
    let last = 0;
    for (let i = 0; i < len; i++) { last = (last + 0.02 * (Math.random() * 2 - 1)) / 1.02; wd[i] = last * 3.5; }
    const src = ctx.createBufferSource(); src.buffer = wb; src.loop = true;
    const lp = ctx.createBiquadFilter(); lp.type = 'lowpass'; lp.frequency.value = 500;
    this.windGain = ctx.createGain(); this.windGain.gain.value = 0;
    src.connect(lp); lp.connect(this.windGain); this.windGain.connect(this.master);
    src.start(); this.windFilter = lp;
  },
  setEnabled(on) { this.on = on; if (this.master) this.master.gain.value = on ? 0.8 : 0; },
  burst(freq, q, dur, vol, type, attack, pitchJitter) {
    if (!this.ctx || !this.on) return;
    const ctx = this.ctx, t = ctx.currentTime;
    const src = ctx.createBufferSource(); src.buffer = this.noise;
    src.playbackRate.value = 1 + (Math.random() - 0.5) * (pitchJitter || 0.3);
    const f = ctx.createBiquadFilter(); f.type = type || 'bandpass'; f.frequency.value = freq * (0.85 + Math.random() * 0.3); f.Q.value = q;
    const g = ctx.createGain();
    g.gain.setValueAtTime(0.0001, t);
    g.gain.exponentialRampToValueAtTime(vol, t + (attack || 0.005));
    g.gain.exponentialRampToValueAtTime(0.0001, t + dur);
    src.connect(f); f.connect(g); g.connect(this.master);
    src.start(t, Math.random() * 1.5); src.stop(t + dur + 0.05);
  },
  tone(freq, dur, vol, type, endFreq) {
    if (!this.ctx || !this.on) return;
    const ctx = this.ctx, t = ctx.currentTime;
    const o = ctx.createOscillator(); o.type = type || 'sine'; o.frequency.setValueAtTime(freq, t);
    if (endFreq) o.frequency.exponentialRampToValueAtTime(endFreq, t + dur);
    const g = ctx.createGain(); g.gain.setValueAtTime(0.0001, t);
    g.gain.exponentialRampToValueAtTime(vol, t + 0.01); g.gain.exponentialRampToValueAtTime(0.0001, t + dur);
    o.connect(g); g.connect(this.master); o.start(t); o.stop(t + dur + 0.05);
  },
  material(id) { return id ? BLOCKS[id].sound : 'stone'; },
  step(id) {
    const m = this.material(id);
    switch (m) {
      case 'grass': case 'leaves': this.burst(2600, 0.7, 0.11, 0.16, 'bandpass', 0.01); break;
      case 'dirt': this.burst(900, 0.8, 0.1, 0.2); break;
      case 'sand': this.burst(4200, 0.5, 0.13, 0.1, 'highpass', 0.02); break;
      case 'gravel': this.burst(1500, 1.2, 0.12, 0.22); this.burst(2500, 1.5, 0.08, 0.1); break;
      case 'snow': this.burst(1800, 0.6, 0.14, 0.14, 'lowpass', 0.02); break;
      case 'wood': this.burst(500, 1.4, 0.08, 0.3); this.tone(140, 0.07, 0.08); break;
      case 'glass': case 'stone': default: this.burst(1900, 1.8, 0.06, 0.22); break;
    }
  },
  dig(id) {
    const m = this.material(id);
    if (m === 'stone') this.burst(1400, 2.5, 0.07, 0.25);
    else if (m === 'wood') { this.burst(420, 2, 0.08, 0.35); this.tone(110, 0.06, 0.08); }
    else if (m === 'glass') this.burst(3200, 3, 0.05, 0.15);
    else this.step(id);
  },
  breakBlock(id) {
    const m = this.material(id);
    if (m === 'glass') { for (let i = 0; i < 5; i++) setTimeout(() => this.tone(2200 + Math.random() * 3000, 0.25, 0.05, 'triangle'), i * 25); this.burst(5000, 0.8, 0.3, 0.2, 'highpass'); return; }
    if (m === 'stone') { this.burst(900, 1.2, 0.22, 0.35); this.burst(2400, 1.5, 0.12, 0.2); return; }
    if (m === 'wood') { this.burst(350, 1.5, 0.2, 0.4); this.tone(90, 0.15, 0.15); return; }
    this.burst(1100, 0.7, 0.2, 0.28); this.step(id);
  },
  place(id) { this.tone(160, 0.09, 0.22, 'sine', 80); this.step(id); },
  splash(big) { this.burst(900, 0.5, big ? 0.6 : 0.3, big ? 0.35 : 0.18, 'lowpass', 0.02); this.burst(2400, 0.6, 0.25, 0.1, 'bandpass', 0.02); },
  swim() { this.burst(700, 0.6, 0.35, 0.08, 'lowpass', 0.08); },
  hurt() { this.tone(180, 0.18, 0.3, 'triangle', 90); this.burst(500, 1, 0.12, 0.25); },
  land(dist) { this.burst(300, 0.7, 0.15, Math.min(0.5, 0.1 + dist * 0.05), 'lowpass'); },
  pop() { this.tone(700, 0.06, 0.08, 'sine', 1200); },
  click() { this.tone(900, 0.03, 0.06, 'square'); },
  hit() { this.burst(300, 0.8, 0.12, 0.35, 'lowpass'); this.burst(1600, 1, 0.05, 0.12); },
  eat() { for (let i = 0; i < 4; i++) setTimeout(() => this.burst(1300 + Math.random() * 900, 1.2, 0.07, 0.14), i * 140); },
  // Positional output: distance falls off, far calls lose their highs, left/right by heading.
  spatial(pos, ear, yaw) {
    const ctx = this.ctx;
    const dx = pos[0] - ear[0], dy = pos[1] - ear[1], dz = pos[2] - ear[2], d = Math.hypot(dx, dy, dz);
    if (d > 70) return null;
    const g = ctx.createGain(); g.gain.value = 1 / (1 + d * 0.09 + d * d * 0.004);
    const lp = ctx.createBiquadFilter(); lp.type = 'lowpass'; lp.frequency.value = 9000 / (1 + d * 0.08);
    g.connect(lp);
    let last = lp;
    if (ctx.createStereoPanner) {
      const pn = ctx.createStereoPanner();
      pn.pan.value = clamp(((dx * Math.cos(yaw) - dz * Math.sin(yaw)) / (d || 1)) * 0.85, -1, 1);
      lp.connect(pn); last = pn;
    }
    last.connect(this.master);
    return g;
  },
  // A voiced call: oscillator following a pitch contour, shaped by a formant filter.
  cry(out, t0, o) {
    const ctx = this.ctx, t = ctx.currentTime + t0;
    const osc = ctx.createOscillator(); osc.type = o.type || 'sawtooth';
    const pts = o.pitch;
    osc.frequency.setValueAtTime(pts[0][1], t);
    for (let i = 1; i < pts.length; i++) osc.frequency.linearRampToValueAtTime(pts[i][1], t + pts[i][0]);
    const dur = pts[pts.length - 1][0];
    if (o.vib) {
      const lfo = ctx.createOscillator(), lg = ctx.createGain();
      lfo.frequency.value = o.vibRate || 6; lg.gain.value = o.vib;
      lfo.connect(lg); lg.connect(osc.frequency); lfo.start(t); lfo.stop(t + dur + 0.1);
    }
    const f = ctx.createBiquadFilter(); f.type = 'bandpass'; f.frequency.value = o.formant || 1000; f.Q.value = o.q || 1.5;
    const g = ctx.createGain(), v = o.vol || 0.3, a = o.attack || 0.03;
    g.gain.setValueAtTime(0.0001, t);
    g.gain.exponentialRampToValueAtTime(v, t + a);
    g.gain.setValueAtTime(v, t + Math.max(a, dur - (o.release || 0.15)));
    g.gain.exponentialRampToValueAtTime(0.0001, t + dur);
    osc.connect(f); f.connect(g); g.connect(out);
    osc.start(t); osc.stop(t + dur + 0.05);
  },
  hiss(out, t0, freq, q, dur, vol, type) {
    const ctx = this.ctx, t = ctx.currentTime + t0;
    const src = ctx.createBufferSource(); src.buffer = this.noise;
    const f = ctx.createBiquadFilter(); f.type = type || 'bandpass'; f.frequency.value = freq; f.Q.value = q;
    const g = ctx.createGain(); g.gain.setValueAtTime(0.0001, t);
    g.gain.exponentialRampToValueAtTime(vol, t + 0.02); g.gain.exponentialRampToValueAtTime(0.0001, t + dur);
    src.connect(f); f.connect(g); g.connect(out); src.start(t, Math.random() * 1.5); src.stop(t + dur + 0.05);
  },
  voice(kind, pos, ear, yaw) {
    if (!this.ctx || !this.on) return;
    const out = this.spatial(pos, ear, yaw);
    if (!out) return;
    const j = 0.9 + Math.random() * 0.2;
    const [what, type] = kind.includes('_') ? kind.split('_') : ['call', kind];
    const animal = what === 'call' ? type : (what === 'hurt' || what === 'die') ? type : what;
    const sub = what === 'call' ? 'call' : (what === 'hurt' || what === 'die') ? what : type;
    const hurt = sub === 'hurt' ? 1.25 : 1, die = sub === 'die';
    switch (animal) {
      case 'deer':
        if (sub === 'call') { this.hiss(out, 0, 700, 0.8, 0.25, 0.25); this.cry(out, 0.02, { pitch: [[0, 620 * j], [0.08, 700 * j], [0.3, 430 * j]], formant: 1300, q: 2, vol: 0.18 }); }
        else this.cry(out, 0, { pitch: [[0, 760 * j], [0.1, 820 * j], [die ? 0.7 : 0.32, 380 * j]], formant: 1500, q: 2, vol: 0.3, vib: 15, vibRate: 11 });
        break;
      case 'goat':
        this.cry(out, 0, { pitch: [[0, 430 * j * hurt], [0.15, 470 * j * hurt], [die ? 0.9 : 0.6, 380 * j * hurt]], formant: 1600, q: 2.2, vol: 0.28, vib: 45, vibRate: 21 });
        break;
      case 'boar':
        for (let i = 0; i < (sub === 'call' ? 3 : die ? 5 : 2); i++) {
          const t0 = i * 0.16 + Math.random() * 0.03;
          this.cry(out, t0, { pitch: [[0, 105 * j * hurt], [0.11, 75 * j * hurt]], formant: 380, q: 1.2, vol: 0.5, attack: 0.01, release: 0.05 });
          this.hiss(out, t0, 500, 1, 0.1, 0.18);
        }
        break;
      case 'rabbit':
        if (sub !== 'call') this.cry(out, 0, { type: 'triangle', pitch: [[0, 1600 * j], [0.06, 2300 * j], [die ? 0.3 : 0.14, 1700 * j]], formant: 2200, q: 1, vol: 0.2, attack: 0.01, release: 0.05 });
        else this.hiss(out, 0, 3000, 1, 0.06, 0.05);
        break;
      case 'wolf':
        if (sub === 'howl') {
          this.cry(out, 0, { type: 'triangle', pitch: [[0, 330 * j], [0.5, 560 * j], [1.8, 600 * j], [2.6, 420 * j], [3.0, 300 * j]], formant: 700, q: 0.6, vol: 0.42, vib: 6, vibRate: 5, attack: 0.25, release: 0.5 });
          this.cry(out, 0, { type: 'sine', pitch: [[0, 660 * j], [0.5, 1120 * j], [1.8, 1200 * j], [2.6, 840 * j], [3.0, 600 * j]], formant: 1300, q: 0.8, vol: 0.12, vib: 10, vibRate: 5, attack: 0.25, release: 0.5 });
        } else if (sub === 'growl') {
          this.cry(out, 0, { pitch: [[0, 85 * j], [0.4, 95 * j], [0.9, 80 * j]], formant: 420, q: 1.5, vol: 0.45, vib: 18, vibRate: 31, attack: 0.08, release: 0.2 });
          this.hiss(out, 0, 380, 1, 0.9, 0.12, 'lowpass');
        } else if (sub === 'bite') {
          this.hiss(out, 0, 1800, 1.2, 0.08, 0.5); this.cry(out, 0, { pitch: [[0, 260], [0.12, 160]], formant: 600, vol: 0.3, attack: 0.005, release: 0.05 });
        } else this.cry(out, 0, { type: 'triangle', pitch: [[0, 900 * j], [0.12, 1150 * j], [die ? 0.8 : 0.3, 600 * j]], formant: 1200, q: 1, vol: 0.35, vib: 30, vibRate: 13 });
        break;
      case 'bear': {
        const L = sub === 'call' ? 1.4 : die ? 1.6 : 0.6;
        this.cry(out, 0, { pitch: [[0, 120 * j * hurt], [0.25, 150 * j * hurt], [L, 80 * j * hurt]], formant: 520, q: 1.1, vol: 0.6, vib: 22, vibRate: 27, attack: 0.1, release: 0.35 });
        this.cry(out, 0, { pitch: [[0, 241 * j * hurt], [0.25, 302 * j * hurt], [L, 162 * j * hurt]], formant: 900, q: 1.5, vol: 0.18, vib: 30, vibRate: 23, attack: 0.1, release: 0.35 });
        this.hiss(out, 0, 650, 0.8, L, 0.22, 'lowpass');
        break;
      }
      case 'fish':
        this.hiss(out, 0, 1200, 0.8, 0.15, 0.15, 'lowpass');
        break;
    }
  },
  // Called every frame: wind louder in the open and high up, birds in daytime.
  ambient(dt, open, height, day, underwater) {
    if (!this.ctx || !this.windGain) return;
    const target = underwater ? 0.25 : open * (0.05 + clamp((height - SEA) / 60, 0, 1) * 0.18);
    const g = this.windGain.gain;
    g.value += (target - g.value) * Math.min(1, dt * 0.8);
    this.windFilter.frequency.value = underwater ? 220 : 380 + Math.sin(performance.now() * 0.0003) * 150;
    this.nextBird -= dt;
    if (this.nextBird < 0) {
      this.nextBird = 3 + Math.random() * 9;
      if (day > 0.6 && open > 0.6 && !underwater && this.on) {
        const base = 2200 + Math.random() * 1800, n = 2 + (Math.random() * 4 | 0);
        for (let i = 0; i < n; i++) setTimeout(() => this.tone(base * (1 + Math.random() * 0.2), 0.09, 0.025, 'sine', base * 1.35), i * 120);
      }
    }
  },
};
