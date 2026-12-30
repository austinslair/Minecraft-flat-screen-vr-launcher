import * as THREE from 'three';
export const V = (x = 0, y = 0, z = 0) => new THREE.Vector3(x, y, z);
export const clamp = (x, a = 0, b = 1) => Math.min(b, Math.max(a, x));
export const lerp = (a, b, t) => a + (b - a) * t;
export const smooth = (a, b, x) => { const t = clamp((x - a) / (b - a)); return t * t * (3 - 2 * t); };
export const angDiff = (a, b) => Math.atan2(Math.sin(a - b), Math.cos(a - b));
export function rng(seed) {
  return () => { seed = (seed + 0x6D2B79F5) | 0; let t = Math.imul(seed ^ (seed >>> 15), 1 | seed); t = (t + Math.imul(t ^ (t >>> 7), 61 | t)) ^ t; return ((t ^ (t >>> 14)) >>> 0) / 4294967296; };
}
const h3 = (x, y, z) => { let n = Math.imul(x, 374761393) + Math.imul(y, 668265263) + Math.imul(z, 1440662683); n = Math.imul(n ^ (n >>> 13), 1274126177); return ((n ^ (n >>> 16)) >>> 0) / 4294967296; };
export function noise3(x, y, z) {
  const X = Math.floor(x), Y = Math.floor(y), Z = Math.floor(z);
  let u = x - X, v = y - Y, w = z - Z; u = u * u * (3 - 2 * u); v = v * v * (3 - 2 * v); w = w * w * (3 - 2 * w);
  return lerp(lerp(lerp(h3(X, Y, Z), h3(X + 1, Y, Z), u), lerp(h3(X, Y + 1, Z), h3(X + 1, Y + 1, Z), u), v),
    lerp(lerp(h3(X, Y, Z + 1), h3(X + 1, Y, Z + 1), u), lerp(h3(X, Y + 1, Z + 1), h3(X + 1, Y + 1, Z + 1), u), v), w) * 2 - 1;
}
export const fbm = (x, y, z, o = 4) => { let s = 0, a = .5; for (let i = 0; i < o; i++) { s += a * noise3(x, y, z); x *= 2.03; y *= 2.03; z *= 2.03; a *= .5; } return s; };

// Surface layers in the shared texture array.
export const L = { ROCK: 0, DIRT: 1, WOOD: 2, METAL: 3, CLAY: 4, CLOTH: 5, TILE: 6, SMOOTH: 7 };
const SCALE = [.3, .55, .7, .45, .5, 1.1, .8, .5];

const _m = new THREE.Matrix4(), _n = new THREE.Matrix3(), _q = new THREE.Quaternion(), _e = new THREE.Euler();
const _c = new THREE.Color();
export function mat(p, r, s = 1) {
  p = p || [0, 0, 0]; r = r || [0, 0, 0];
  const S = Array.isArray(s) ? s : [s, s, s];
  return new THREE.Matrix4().compose(V(...p), _q.setFromEuler(_e.set(...r, 'YXZ')).clone(), V(...S));
}
// Collects many small shapes into one mesh, so a whole district or robot is a single draw call.
export class Kit {
  constructor() { this.p = []; this.n = []; this.u = []; this.c = []; this.s = []; this.b = []; this.i = []; this.f = []; this.fine = .34; this.bone = 0; this.stack = [new THREE.Matrix4()]; }
  push(m) { this.stack.push(this.top().clone().multiply(m)); return this; }
  pop() { this.stack.pop(); return this; }
  top() { return this.stack[this.stack.length - 1]; }
  add(geo, m, o = {}) {
    const P = geo.attributes.position, N = geo.attributes.normal, I = geo.index, vc = geo.attributes.color;
    _m.copy(this.top()); if (m) _m.multiply(m); _n.getNormalMatrix(_m);
    const flip = _m.determinant() < 0;
    const count = I ? I.count : P.count, map = new Map(), a = V(), b = V(), c = V(), f = V(), t = [a, b, c];
    _c.set(o.c ?? 0xffffff); const cr = _c.r, cg = _c.g, cb = _c.b;
    const layer = o.l ?? L.SMOOTH, sc = (o.uv ?? 1) * SCALE[layer], bone = o.bone ?? this.bone, ao = o.ao ?? 1;
    const id = k => I ? I.getX(k) : k, i0 = this.i.length, v0 = this.p.length;
    for (let k = 0; k < count; k += 3) {
      for (let j = 0; j < 3; j++) t[j].fromBufferAttribute(P, id(k + j)).applyMatrix4(_m);
      f.copy(b).sub(a).cross(V().copy(c).sub(a));
      const ax = Math.abs(f.x), ay = Math.abs(f.y), az = Math.abs(f.z), axis = ax > ay && ax > az ? 0 : ay > az ? 1 : 2;
      const out = [];
      for (let j = 0; j < 3; j++) {
        const oi = id(k + j), key = oi * 3 + axis; let v = map.get(key);
        if (v === undefined) {
          v = this.p.length / 3; map.set(key, v); const q = t[j];
          this.p.push(q.x, q.y, q.z);
          f.fromBufferAttribute(N, oi).applyMatrix3(_n).normalize(); if (flip) f.negate(); this.n.push(f.x, f.y, f.z);
          if (axis === 0) this.u.push(q.z * sc, q.y * sc); else if (axis === 1) this.u.push(q.x * sc, q.z * sc); else this.u.push(q.x * sc, q.y * sc);
          const g = vc ? vc.getX(oi) : 1; this.c.push(cr * g, cg * g, cb * g, ao);
          this.s.push(layer, (o.m ?? 0) * 255, (o.e ?? 0) * 25, (o.r ?? .5) * 255); this.b.push(bone);
        }
        out.push(v);
      }
      if (flip) this.i.push(out[0], out[2], out[1]); else this.i.push(...out);
    }
    const lo = [1e9, 1e9, 1e9], hi = [-1e9, -1e9, -1e9]; for (let q = v0; q < this.p.length; q++) { const j = (q - v0) % 3, v = this.p[q]; if (v < lo[j]) lo[j] = v; if (v > hi[j]) hi[j] = v; }
    const small = Math.hypot(hi[0] - lo[0], hi[1] - lo[1], hi[2] - lo[2]) / 2 < this.fine && !(o.e > 1); for (let q = i0; q < this.i.length; q += 3) this.f.push(small);
    return this;
  }
  box(w, h, d, p, r, o) { return Math.min(w, h, d) < .13 ? this.add(UNIT, mat(p, r, [w, h, d]), o) : this.add(G.box(w, h, d), mat(p, r), o); }
  cyl(r1, r2, h, p, r, o, seg = 12) { return this.add(G.cyl(r1, r2, h, seg), mat(p, r), o); }
  ball(rad, p, s, o, seg = 14) { return this.add(G.ball(seg), mat(p, o?.rot ?? [0, 0, 0], (Array.isArray(s) ? s : [1, 1, 1]).map(k => k * rad)), o); }
  ring(R, r, p, rot, o, a = 20, b = 7) { return this.add(new THREE.TorusGeometry(R, r, Math.min(b, R > 2 ? 5 : 4), Math.max(8, Math.round(a * .65)), o?.arc ?? Math.PI * 2), mat(p, rot), o); }
  lathe(pts, p, r, o, seg = 24) { return this.add(new THREE.LatheGeometry(pts.map(q => new THREE.Vector2(...q)), seg), mat(p, r), o); }
  tube(pts, r, o, seg = 16, rs = 6) { return this.add(new THREE.TubeGeometry(new THREE.CatmullRomCurve3(pts.map(q => V(...q))), Math.ceil(seg * .7), r, Math.min(rs, r < .1 ? 4 : 6)), null, o); }
  rod(a, b, r, o, seg = 7) { const A = V(...a), B = V(...b), d = B.clone().sub(A); seg = r < .1 ? Math.min(seg, 5) : seg; const q = new THREE.Quaternion().setFromUnitVectors(V(0, 1, 0), d.clone().normalize()); return this.add(G.cyl(r, r, 1, seg), new THREE.Matrix4().compose(A.add(B).multiplyScalar(.5), q, V(1, d.length(), 1)), o); }
  geometry(skinned) {
    const g = new THREE.BufferGeometry(), n = this.p.length / 3;
    g.setAttribute('position', new THREE.Float32BufferAttribute(this.p, 3));
    g.setAttribute('normal', new THREE.Int8BufferAttribute(this.n.map(x => x * 127), 3, true));
    g.setAttribute('uv', new THREE.Float32BufferAttribute(this.u, 2));
    g.setAttribute('color', new THREE.Uint8BufferAttribute(this.c.map(x => clamp(x) * 255), 4, true));
    g.setAttribute('surf', new THREE.Uint8BufferAttribute(this.s.map(x => clamp(x, 0, 255)), 4, false));
    if (skinned) {
      const si = new Uint8Array(n * 4), sw = new Uint8Array(n * 4);
      for (let i = 0; i < n; i++) { si[i * 4] = this.b[i]; sw[i * 4] = 255; }
      g.setAttribute('skinIndex', new THREE.BufferAttribute(si, 4)); g.setAttribute('skinWeight', new THREE.BufferAttribute(sw, 4, true));
    }
    const a = [], b = []; this.f.forEach((s, t) => (s ? b : a).push(this.i[t * 3], this.i[t * 3 + 1], this.i[t * 3 + 2])); const all = a.concat(b);
    g.setIndex(n > 65535 ? new THREE.Uint32BufferAttribute(all, 1) : new THREE.Uint16BufferAttribute(all, 1)); g.userData.coarse = a.length;
    return g;
  }
}
const UNIT = new THREE.BoxGeometry(1, 1, 1);
const cache = new Map(), memo = (k, f) => { if (!cache.has(k)) cache.set(k, f()); return cache.get(k); };
export const G = {
  // Box with bevelled edges: they catch the light and stop everything looking like blocks.
  box: (w, h, d) => memo(`b${w},${h},${d}`, () => bevel(w, h, d)),
  cyl: (a, b, h, s) => memo(`c${a},${b},${h},${s}`, () => new THREE.CylinderGeometry(a, b, h, s)),
  ball: s => memo(`s${s}`, () => new THREE.SphereGeometry(1, s, Math.max(6, Math.round(s * .65)))),
  rock: s => memo(`r${s}`, () => {
    const g = new THREE.IcosahedronGeometry(1, 1), p = g.attributes.position;
    for (let i = 0; i < p.count; i++) { const v = V().fromBufferAttribute(p, i), k = 1 + fbm(v.x * 1.4 + s * 9, v.y * 1.4, v.z * 1.4, 3) * .55; p.setXYZ(i, v.x * k, v.y * k, v.z * k); }
    g.computeVertexNormals(); return g;
  }),
  crystal: () => memo('cr', () => { const g = new THREE.CylinderGeometry(.55, .8, 2, 6, 1).toNonIndexed(), t = new THREE.ConeGeometry(.55, .9, 6, 1).toNonIndexed(); t.translate(0, 1.45, 0); const p = [...g.attributes.position.array, ...t.attributes.position.array]; const r = new THREE.BufferGeometry(); r.setAttribute('position', new THREE.Float32BufferAttribute(p, 3)); r.computeVertexNormals(); return r; }),
  // Fluted auger: helical blades wrapped around a tapering core.
  drill: (r, h, turns = 3, depth = .32, seg = r < .3 ? 10 : r < .7 ? 14 : 20, rows = r < .3 ? 12 : r < .7 ? 18 : 28) => memo(`d${r},${h},${turns},${depth},${seg}`, () => {
    const p = [], c = [], ix = [];
    for (let j = 0; j <= rows; j++) for (let i = 0; i <= seg; i++) {
      const u = j / rows, a = i / seg * Math.PI * 2, ph = ((a / Math.PI + u * turns * 2) % 1 + 1) % 1, blade = Math.pow(ph, 2.2);
      const R = r * Math.pow(1 - u, .82) * (1 - depth + depth * 1.5 * blade) + .001; p.push(Math.cos(a) * R, u * h, Math.sin(a) * R); c.push(.55 + .45 * blade, 1, 1);
      if (j < rows && i < seg) { const k = j * (seg + 1) + i; ix.push(k, k + seg + 1, k + 1, k + 1, k + seg + 1, k + seg + 2); }
    }
    const g = new THREE.BufferGeometry(); g.setAttribute('position', new THREE.Float32BufferAttribute(p, 3)); g.setAttribute('color', new THREE.Float32BufferAttribute(c, 3)); g.setIndex(ix); g.computeVertexNormals(); return g;
  }),
};
function bevel(w, h, d) {
  const e = Math.min(w, h, d) * .16, p = [], n = [], X = w / 2, Y = h / 2, Z = d / 2, hs = [X, Y, Z];
  const quad = (a, b, c, q, nn) => { const u = V(...b).sub(V(...a)), v = V(...c).sub(V(...a)); const f = u.cross(v).dot(V(...nn)) > 0; for (const t of f ? [a, b, c, a, c, q] : [a, c, b, a, q, c]) { p.push(...t); n.push(...V(...nn).normalize().toArray()); } };
  for (let a = 0; a < 3; a++) for (const s of [-1, 1]) {
    const b = (a + 1) % 3, c = (a + 2) % 3, f = (x, y) => { const v = [0, 0, 0]; v[a] = s * hs[a]; v[b] = x * (hs[b] - e); v[c] = y * (hs[c] - e); return v; }, nn = [0, 0, 0]; nn[a] = s;
    quad(f(-1, -1), f(1, -1), f(1, 1), f(-1, 1), nn);
    for (const t of [-1, 1]) { // edge between axis a and b, running along c
      const g = (k, z) => { const v = [0, 0, 0]; v[a] = s * (hs[a] - (k ? e : 0)); v[b] = t * (hs[b] - (k ? 0 : e)); v[c] = z * (hs[c] - e); return v; }, m = [0, 0, 0]; m[a] = s; m[b] = t;
      quad(g(0, -1), g(1, -1), g(1, 1), g(0, 1), m);
    }
  }
  for (const x of [-1, 1]) for (const y of [-1, 1]) for (const z of [-1, 1]) { const a = [x * X, y * (Y - e), z * (Z - e)], b = [x * (X - e), y * Y, z * (Z - e)], c = [x * (X - e), y * (Y - e), z * Z], nn = V(x, y, z).normalize().toArray(); const f = V(...b).sub(V(...a)).cross(V(...c).sub(V(...a))).dot(V(...nn)) > 0; for (const t of f ? [a, b, c] : [a, c, b]) { p.push(...t); n.push(...nn); } }
  const g = new THREE.BufferGeometry(); g.setAttribute('position', new THREE.Float32BufferAttribute(p, 3)); g.setAttribute('normal', new THREE.Float32BufferAttribute(n, 3)); return g;
}

// Cut a big mesh into tiles so whatever is behind you (or outside the shadow) is never drawn.
export function tiles(g, size, from = 0, to = g.index.count) {
  const P = g.attributes.position, I = g.index.array.subarray(from, to), cells = new Map(), out = [];
  for (let k = 0; k < I.length; k += 3) { const key = Math.floor(P.getX(I[k]) / size + .5) + ',' + Math.floor(P.getZ(I[k]) / size + .5); let c = cells.get(key); if (!c) cells.set(key, c = []); c.push(I[k], I[k + 1], I[k + 2]); }
  for (const c of cells.values()) {
    const map = new Map(), idx = c.map(v => { let n = map.get(v); if (n === undefined) map.set(v, n = map.size); return n; }), q = new THREE.BufferGeometry();
    for (const [name, a] of Object.entries(g.attributes)) { const arr = new a.array.constructor(map.size * a.itemSize); let o = 0; for (const v of map.keys()) for (let j = 0; j < a.itemSize; j++) arr[o++] = a.array[v * a.itemSize + j]; q.setAttribute(name, new THREE.BufferAttribute(arr, a.itemSize, a.normalized)); }
    q.setIndex(map.size > 65535 ? new THREE.Uint32BufferAttribute(idx, 1) : new THREE.Uint16BufferAttribute(idx, 1)); out.push(q);
  }
  return out;
}
