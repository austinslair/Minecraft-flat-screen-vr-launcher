// Everything you hear is synthesised here; there are no sound files.
let A, out, noise, drillG, drillO, drillF, amb, music = 0, next = 0, step = 0;
export function startAudio() {
  if (A) { A.resume(); return; } try { A = new (window.AudioContext || window.webkitAudioContext)(); } catch { return; }
  out = A.createDynamicsCompressor(); const g = A.createGain(); g.gain.value = .7; out.connect(g).connect(A.destination);
  noise = A.createBuffer(1, A.sampleRate * 2, A.sampleRate); const d = noise.getChannelData(0); for (let i = 0; i < d.length; i++) d[i] = Math.random() * 2 - 1;
  amb = src(true, 'lowpass', 180, .1); drillG = A.createGain(); drillG.gain.value = 0; drillG.connect(out); drillO = A.createOscillator(); drillO.type = 'sawtooth'; drillO.frequency.value = 70; const f = A.createBiquadFilter(); f.type = 'lowpass'; f.frequency.value = 900; drillO.connect(f).connect(drillG); drillO.start();
  const n = A.createBufferSource(); n.buffer = noise; n.loop = true; drillF = A.createBiquadFilter(); drillF.type = 'bandpass'; drillF.frequency.value = 1400; n.connect(drillF).connect(drillG); n.start();
}
function src(loop, type, freq, vol) { const s = A.createBufferSource(), f = A.createBiquadFilter(), g = A.createGain(); s.buffer = noise; s.loop = loop; f.type = type; f.frequency.value = freq; g.gain.value = vol; s.connect(f).connect(g).connect(out); s.start(); return { s, f, g }; }
export function drillSound(v, pitch = 1) { if (!A) return; drillG.gain.setTargetAtTime(v * .13, A.currentTime, .05); drillO.frequency.setTargetAtTime((60 + v * 60) * pitch, A.currentTime, .08); drillF.frequency.setTargetAtTime(1400 * pitch, A.currentTime, .1); }
export function hit(freq = 120, len = .3, vol = .5) { if (!A) return; const t = A.currentTime, h = src(false, 'lowpass', freq * 9, vol); h.g.gain.exponentialRampToValueAtTime(.001, t + len); h.s.stop(t + len); tone(freq, len, vol, 'sine', freq * .4); }
export function tone(f, len, vol = .2, type = 'triangle', to, at = 0) { if (!A) return; const t = A.currentTime + at, o = A.createOscillator(), g = A.createGain(); o.type = type; o.frequency.setValueAtTime(f, t); if (to) o.frequency.exponentialRampToValueAtTime(to, t + len); g.gain.setValueAtTime(.0001, t); g.gain.linearRampToValueAtTime(vol, t + .012); g.gain.exponentialRampToValueAtTime(.0008, t + len); o.connect(g).connect(out); o.start(t); o.stop(t + len + .02); }
export const chime = (b = 440) => [0, 5, 9, 14].forEach((s, i) => tone(b * 2 ** (s / 12), .7, .13, 'triangle', 0, i * .09));
export const setMusic = v => { music = v; };
const BASS = [0, 0, 7, 0, 5, 5, 3, 0, -2, -2, 5, -2, 3, 3, 7, 10], LEAD = [12, null, 15, 17, null, 19, null, 15, 22, null, 19, 17, null, 15, 14, null], CALM = [0, 7, 10, 14, 15, 10, 7, 3];
export function tickMusic() {
  if (!A) return; const t = A.currentTime; if (next < t) next = t + .02; if (next > t + .1) return; const at = next - t, h = s => 73.4 * 2 ** (s / 12);
  if (music) { const s = step % 16, bar = (step >> 4) % 4; if (s % 4 === 0) tone(110, .16, .34, 'sine', 40, at); if (s % 8 === 4) { const n = src(false, 'highpass', 1500, .0001); n.g.gain.setValueAtTime(.13, next); n.g.gain.exponentialRampToValueAtTime(.001, next + .14); n.s.stop(next + .15); } if (s % 2 === 0) tone(h(BASS[(s + bar * 4) % 16]), .17, .13, 'sawtooth', 0, at); const l = LEAD[(s + bar * 6) % 16]; if (l !== null && bar) tone(h(l + 12), .2, .055, 'square', 0, at); next += .115; }
  else { if (Math.random() < .55) tone(h(CALM[(step * 3) % 8] + 12), 2.6, .035, 'sine', 0, at); next += .62; } step++;
}
