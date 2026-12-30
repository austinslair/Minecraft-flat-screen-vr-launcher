import * as THREE from 'three';
import { V, Kit, G, L, mat, rng, fbm, noise3, clamp, smooth } from './util.js';
import { material, glowPoints } from './material.js';

// Destructible rock: a density field meshed with surface nets, rebuilt chunk by chunk as you dig.
const S = .5, X0 = 56, Y0 = -1, Z0 = -16, NX = 81, NY = 25, NZ = 65, C = 8;
export const RELIC = V(75, 1.5, 4.5), CHAMBER = V(86, 0, -4);
export class Dig {
  constructor() {
    this.group = new THREE.Group(); this.d = new Float32Array(NX * NY * NZ); this.mat = material('static'); this.chunks = new Map(); this.dirty = new Set();
    const r = rng(9); this.ores = [];
    const kit = new Kit(), glows = [];
    for (let i = 0; i < 46; i++) {
      const p = i < 7 ? V(64 + i * 1.7, 1 + r() * 2, i * .55 + (i & 1 ? 1.5 : -1.3)) : i < 14 ? V(76 + (i - 7) * 1.4, 1 + r() * 2.4, 3.6 - (i - 7) * 1.15 + (i & 1 ? 1.6 : -1.6)) : V(65 + r() * 28, .4 + r() * 6, -13 + r() * 26);
      if (i >= 7 && Math.hypot(p.x - 86, p.z + 4) < 5.6) continue; const start = kit.p.length / 3, teal = i % 3 !== 0, c = teal ? [.12, .85, .72] : [.65, .3, 1]; const ore = { p, c, pow: 1.1, start }; this.ores.push(ore);
      for (let j = 0; j < 5; j++) { const s = .12 + r() * .2; kit.add(G.crystal(), mat([p.x + (r() - .5) * .5, p.y + (r() - .5) * .5, p.z + (r() - .5) * .5], [r() * 6, r() * 6, r() * 6], [s * .55, s * 1.3, s * .55]), { c: teal ? 0x1fb8a6 : 0x7a3fe0, e: .9, r: .1 }); } ore.end = kit.p.length / 3;
    }
    this.ores.push({ p: RELIC.clone(), c: [1, .5, .15], pow: 2.6, relic: true }, { p: V(86, 5.2, -4), c: [.2, .9, .8], pow: 7 }, { p: V(83.5, 1, -7), c: [.65, .3, 1], pow: 3 });
    for (let j = 0; j < 9; j++) { const a = j * .7, s = .3 + r() * .5; kit.add(G.crystal(), mat([86 + Math.cos(a) * 3.6, s * .5, -4 + Math.sin(a) * 3.6], [Math.sin(a) * .4, a, -Math.cos(a) * .4], [s * .5, s * 1.3, s * .5]), { c: j & 1 ? 0x1fb8a6 : 0x7a3fe0, e: .8, r: .1 }); }
    const g = kit.geometry(), n = g.attributes.position.count; g.setAttribute('lamp', new THREE.BufferAttribute(new Uint8Array(n * 4).fill(30), 4, true)); this.gems = new THREE.Mesh(g, this.mat); this.group.add(this.gems);
    for (let i = 0; i < NX; i++) for (let j = 0; j < NY; j++) for (let k = 0; k < NZ; k++) {
      const x = X0 + i * S, y = Y0 + j * S, z = Z0 + k * S, face = 62.6 + fbm(y * .5, z * .5, 2, 3) * 1.6; let v = Math.max(-1, Math.min(1, x - face));
      if (x < 66.5 && !(Math.abs(z) < 3.7 && y < 5.2)) v = Math.abs(z) < 5 && y < 6.2 && x > 60.8 ? 1 : -1; if (x < 60.8) v = -1; if (y < -.01 && x > 60) v = 1;
      v = Math.min(v, y < -.01 ? 1 : (Math.hypot((x - 86) / 4.8, (y - 1) / 4.6, (z + 4) / 4.8) - 1) * 4, (Math.hypot(x - RELIC.x, y - RELIC.y, z - RELIC.z) - .95) * 1.5); this.d[this.id(i, j, k)] = v;
    }
    for (let a = 0; a < NX - 1; a += C) for (let b = 0; b < NZ - 1; b += C) this.mesh(a, b);
  }
  id(i, j, k) { return (i * NY + j) * NZ + k; }
  at(x, y, z) { // trilinear density, > 0 is rock
    const a = (x - X0) / S, b = (y - Y0) / S, c = (z - Z0) / S; if (a < 0) return -1; const i = Math.floor(a), j = Math.floor(b), k = Math.floor(c); if (i >= NX - 1 || k < 0 || k >= NZ - 1 || j < 0 || j >= NY - 1) return 1;
    const u = a - i, v = b - j, w = c - k, d = this.d; let s = 0; for (let q = 0; q < 8; q++) s += d[this.id(i + (q & 1), j + (q >> 1 & 1), k + (q >> 2))] * ((q & 1) ? u : 1 - u) * ((q >> 1 & 1) ? v : 1 - v) * ((q >> 2) ? w : 1 - w); return s;
  }
  carve(p, r, tall = 0) { // tall stretches the cut upright, so a hand-dug tunnel is always walkable
    let hit = 0; const lo = (v, o) => Math.floor((v - r - 1 - o) / S), hi = (v, o) => Math.ceil((v + r + 1 - o) / S);
    for (let i = Math.max(1, lo(p.x, X0)); i <= Math.min(NX - 4, hi(p.x, X0)); i++) for (let j = Math.max(3, lo(p.y - tall, Y0)); j <= Math.min(NY - 4, hi(p.y + tall, Y0)); j++) for (let k = Math.max(3, lo(p.z, Z0)); k <= Math.min(NZ - 4, hi(p.z, Z0)); k++) {
      const x = X0 + i * S, y = Y0 + j * S, z = Z0 + k * S; if (y < -.01 || (x < 68.5 && (Math.abs(z) > 3 || y > 4.4))) continue;
      const v = clamp(Math.hypot(x - p.x, Math.max(0, Math.abs(y - p.y) - tall), z - p.z) - r + noise3(x * 1.3, y * 1.3, z * 1.3) * .22, -1, 1), q = this.id(i, j, k);
      if (v < this.d[q]) { if (this.d[q] > 0 && v <= 0) hit++; this.d[q] = v; for (const a of [i, i - 1]) for (const b of [k, k - 1]) this.dirty.add(Math.floor(a / C) * C + ',' + Math.floor(b / C) * C); }
    }
    return hit;
  }
  // a crystal whose rock has been dug away breaks loose
  loose(p, r) { const out = []; for (const o of this.ores) if (o.end && !o.gone && o.p.distanceTo(p) < r + .4 && this.at(o.p.x, o.p.y, o.p.z) < -.25) { o.gone = true; const a = this.gems.geometry.attributes.position; for (let i = o.start; i < o.end; i++) a.setXYZ(i, 0, -50, 0); a.needsUpdate = true; o.pow = 0; out.push(o); } return out; }
  update() { let n = 0; for (const k of this.dirty) { this.dirty.delete(k); const [a, b] = k.split(',').map(Number); if (a >= 0 && b >= 0 && a < NX - 1 && b < NZ - 1) this.mesh(a, b); if (++n > 1) break; } }
  mesh(a, b) {
    const idx = new Map(), P = [], N = [], U = [], Cc = [], Sf = [], Lp = [], I = [], d = this.d, col = new THREE.Color(), bands = [0x7c6250, 0x5f5962, 0x8d7055, 0x515a66].map(h => new THREE.Color(h));
    const i1 = Math.min(NX - 2, a + C), k1 = Math.min(NZ - 2, b + C);
    for (let i = Math.max(0, a - 1); i <= i1; i++) for (let j = 0; j < NY - 1; j++) for (let k = Math.max(0, b - 1); k <= k1; k++) {
      let m = 0; const v = []; for (let q = 0; q < 8; q++) { const t = d[this.id(i + (q & 1), j + (q >> 1 & 1), k + (q >> 2))]; v.push(t); if (t > 0) m |= 1 << q; } if (m === 0 || m === 255) continue;
      let x = 0, y = 0, z = 0, n = 0; for (const [e, f] of EDGE) { const p = v[e], q = v[f]; if (p > 0 === q > 0) continue; const t = p / (p - q); x += (e & 1) + ((f & 1) - (e & 1)) * t; y += (e >> 1 & 1) + ((f >> 1 & 1) - (e >> 1 & 1)) * t; z += (e >> 2) + ((f >> 2) - (e >> 2)) * t; n++; }
      x = X0 + (i + x / n) * S; y = Y0 + (j + y / n) * S; z = Z0 + (k + z / n) * S; idx.set((i * NY + j) * NZ + k, P.length / 3); P.push(x, y, z);
      const h = .35; let nx = this.at(x - h, y, z) - this.at(x + h, y, z), ny = this.at(x, y - h, z) - this.at(x, y + h, z), nz = this.at(x, y, z - h) - this.at(x, y, z + h); const l = Math.hypot(nx, ny, nz) || 1; nx /= l; ny /= l; nz /= l; N.push(nx, ny, nz);
      const f = ((y * .5 + x * .12 + fbm(x * .2, y * .2, z * .2, 2) * 3) % 4 + 4) % 4; col.copy(bands[f | 0]).lerp(bands[((f | 0) + 1) % 4], smooth(.55, 1, f % 1)); const ao = clamp(.55 - this.at(x + nx * 1.1, y + ny * 1.1, z + nz * 1.1) * .6, .25, 1); Cc.push(col.r, col.g, col.b, ao); Sf.push(L.ROCK, 0, 0, 150);
      let r = 0, g = 0, bl = 0; for (const o of this.ores) { const dx = o.p.x - x, dy = o.p.y - y, dz = o.p.z - z, q = dx * dx + dy * dy + dz * dz; if (q > 60) continue; const e = o.pow * Math.pow(1 - q / 60, 2) / (q + .5) * Math.max(.12, (dx * nx + dy * ny + dz * nz) / Math.sqrt(q + .01)); r += e * o.c[0]; g += e * o.c[1]; bl += e * o.c[2]; }
      const w = 1.1 * Math.max(0, 1 - Math.max(0, x - 60) / 9) * .3; Lp.push(Math.sqrt(clamp((r + w) / 4)) * 255, Math.sqrt(clamp((g + w * .56) / 4)) * 255, Math.sqrt(clamp((bl + w * .22) / 4)) * 255, 60 * Math.exp(-Math.max(0, x - 60) / 6) + 22);
    }
    const quad = (s, a, b, c, d) => { if ([a, b, c, d].includes(undefined)) return; if (s) I.push(a, b, c, a, c, d); else I.push(a, c, b, a, d, c); }, g = (i, j, k) => idx.get((i * NY + j) * NZ + k);
    for (let i = a; i < i1 || (i1 === NX - 2 && i <= i1); i++) for (let j = 0; j < NY - 1; j++) for (let k = b; k < k1 || (k1 === NZ - 2 && k <= k1); k++) {
      const o = d[this.id(i, j, k)] > 0;
      if (j && k && o !== d[this.id(i + 1, j, k)] > 0) quad(o, g(i, j - 1, k - 1), g(i, j, k - 1), g(i, j, k), g(i, j - 1, k));
      if (i && k && o !== d[this.id(i, j + 1, k)] > 0) quad(o, g(i - 1, j, k - 1), g(i - 1, j, k), g(i, j, k), g(i, j, k - 1));
      if (i && j && o !== d[this.id(i, j, k + 1)] > 0) quad(o, g(i - 1, j - 1, k), g(i, j - 1, k), g(i, j, k), g(i - 1, j, k));
    }
    // choose the texture direction per face and split vertices there, so rock never smears
    const split = new Map(), J = []; const src = [[P, 3], [N, 3], [Cc, 4], [Sf, 4], [Lp, 4]], out = src.map(() => []);
    for (let t = 0; t < I.length; t += 3) { let x = 0, y = 0, z = 0; for (let q = 0; q < 3; q++) { const v = I[t + q] * 3; x += N[v]; y += N[v + 1]; z += N[v + 2]; } x = Math.abs(x); y = Math.abs(y); z = Math.abs(z); const ax = y > x && y > z ? 1 : x > z ? 0 : 2;
      for (let q = 0; q < 3; q++) { const v = I[t + q], k = v * 3 + ax; let n = split.get(k); if (n === undefined) { n = split.size; split.set(k, n); src.forEach(([a, s], m) => { for (let e = 0; e < s; e++) out[m].push(a[v * s + e]); }); const X = P[v * 3], Y = P[v * 3 + 1], Z = P[v * 3 + 2]; U.push((ax === 0 ? Z : X) * .32, (ax === 1 ? Z : Y) * .32); } J.push(n); } }
    const key = a + ',' + b; let me = this.chunks.get(key); if (!me) { me = new THREE.Mesh(new THREE.BufferGeometry(), this.mat); this.chunks.set(key, me); this.group.add(me); }
    const q = new THREE.BufferGeometry(); me.geometry.dispose(); me.visible = I.length > 0; if (!I.length) { me.geometry = q; return; }
    q.setAttribute('position', new THREE.Float32BufferAttribute(out[0], 3)); q.setAttribute('normal', new THREE.Float32BufferAttribute(out[1], 3)); q.setAttribute('uv', new THREE.Float32BufferAttribute(U, 2)); q.setAttribute('color', new THREE.Float32BufferAttribute(out[2], 4)); q.setAttribute('surf', new THREE.Uint8BufferAttribute(out[3], 4)); q.setAttribute('lamp', new THREE.Uint8BufferAttribute(out[4], 4, true)); q.setIndex(J); me.geometry = q;
  }
}
const EDGE = [[0, 1], [2, 3], [4, 5], [6, 7], [0, 2], [1, 3], [4, 6], [5, 7], [0, 4], [1, 5], [2, 6], [3, 7]];
