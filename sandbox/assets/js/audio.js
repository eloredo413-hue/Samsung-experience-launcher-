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
