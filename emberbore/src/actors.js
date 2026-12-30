import * as THREE from 'three';
import { V, Kit, G, L, mat, clamp, lerp, smooth } from './util.js';
const PI = Math.PI;

// A character is one rigidly skinned mesh: many moving parts, a single draw call.
class Rig {
  constructor(bones) { // name: [parent, x, y, z] in model space
    this.b = {}; this.list = []; this.at = {}; this.kit = new Kit(); this.root = new THREE.Group();
    for (const [n, [p, ...pos]] of Object.entries(bones)) { const b = new THREE.Bone(); this.b[n] = b; this.list.push(b); this.at[n] = pos; const q = p ? this.at[p] : [0, 0, 0]; b.position.set(pos[0] - q[0], pos[1] - q[1], pos[2] - q[2]); b.userData.home = b.position.clone(); if (p) this.b[p].add(b); }
  }
  on(n, f) { this.kit.bone = this.list.indexOf(this.b[n]); this.kit.push(mat(this.at[n])); f(this.kit); this.kit.pop(); return this; }
  finish(m, radius, cy) {
    const g = this.kit.geometry(true), me = new THREE.SkinnedMesh(g, m); me.castShadow = me.receiveShadow = true; for (const b of this.list) if (!b.parent) me.add(b); me.updateMatrixWorld(true);
    me.bind(new THREE.Skeleton(this.list)); me.boundingSphere = new THREE.Sphere(V(0, cy, 0), radius); g.boundingSphere = me.boundingSphere.clone(); this.mesh = me; this.root.add(me); this.kit = null; return this;
  }
}
const metal = (c, r = .4, m = .7) => ({ c, l: L.METAL, m, r }), paint = (c, r = .35) => ({ c, l: L.SMOOTH, m: .25, r }), glow = (c, e = 4) => ({ c, e }), cloth = c => ({ c, l: L.CLOTH, uv: 4 });
const BRASS = metal(0xc89244, .3, .9), STEEL = metal(0x6a727c, .4), DARK = metal(0x33373d, .5);

// ---------- villagers ----------
export function villager(m, o) {
  const s = o.size ?? 1, sk = { c: o.skin, l: L.SMOOTH, r: .75 }, R = new Rig({ hip: [null, 0, .86, 0], chest: ['hip', 0, 1.05, 0], head: ['chest', 0, 1.5, 0], aL: ['chest', .25, 1.4, 0], fL: ['aL', .29, 1.12, 0], aR: ['chest', -.25, 1.4, 0], fR: ['aR', -.29, 1.12, 0], lL: ['hip', .11, .84, 0], sL: ['lL', .11, .45, 0], lR: ['hip', -.11, .84, 0], sR: ['lR', -.11, .45, 0] });
  R.kit.fine = .1; const coat = cloth(o.coat), under = cloth(o.under), trim = cloth(o.trim ?? 0xe3cf9c), boot = { c: 0x4a3022, l: L.CLOTH, r: .4 };
  R.on('hip', k => k.lathe([[.001, -.12], [.17, -.1], [.2, .05], [.17, .2]], 0, 0, under, 16).ring(.185, .03, [0, .12, 0], [PI / 2, 0, 0], boot, 18, 6).box(.09, .07, .03, [0, .12, .19], 0, BRASS).box(.12, .14, .08, [.17, .04, .1], [0, .6, 0], boot));
  R.on('chest', k => {
    k.lathe([[.17, -.12], [.2, .02], [.23, .2], [.215, .33], [.12, .41], [.07, .45]], 0, 0, under, 18);
    k.lathe([[.29, -.4], [.255, -.25], [.21, -.08], [.235, .15], [.245, .25], [.225, .34], [.13, .42]], 0, 0, { ...coat, arc: 1 }, 18).lathe([[.295, -.42], [.3, -.37], [.27, -.33]], 0, 0, trim, 18);
    k.box(.1, .7, .03, [0, -.02, .235], [.02, 0, 0], trim); for (let i = 0; i < 3; i++) k.ball(.018, [.0, .22 - i * .13, .262], 1, BRASS, 6);
    k.ring(.135, .055, [0, .4, 0], [PI / 2, 0, 0], cloth(o.scarf ?? o.trim ?? 0xc98a2b), 16, 7); if (o.pack) k.box(.32, .38, .16, [0, .14, -.28], 0, cloth(0x6d5335)).cyl(.07, .07, .4, [0, .38, -.28], [0, 0, PI / 2], trim, 10);
  });
  R.on('head', k => {
    k.cyl(.055, .065, .12, [0, .0, 0], 0, sk, 10).ball(.155, [0, .16, .005], [.92, 1.08, .98], sk, 20).ball(.07, [0, .065, .06], [1.15, .75, 1], sk, 10).ball(.026, [0, .135, .16], [.85, 1, 1.1], sk, 8);
    for (const x of [-1, 1]) k.ball(.03, [x * .056, .175, .131], [1, 1.15, .55], { c: 0xf4efe6, r: .1 }, 9).ball(.0165, [x * .056, .175, .147], [1, 1.2, .5], { c: o.eye ?? 0x3a2a1c, r: .05 }, 8).ball(.0055, [x * .05, .183, .1555], 1, { c: 0xffffff, e: .4 }, 5).box(.055, .012, .02, [x * .056, .222, .142], [0, 0, x * -.12], { c: o.hair }).ball(.034, [x * .142, .16, 0], [.45, 1, .75], sk, 8);
    k.box(.06, .009, .01, [0, .088, .147], 0, { c: 0x8a4a3c });
    const h = { c: o.hair, l: L.CLOTH, r: .3 }; k.ball(.168, [0, .2, -.022], [.97, .98, .97], h, 16);
    if (o.style === 0) for (let i = 0; i < 9; i++) k.ball(.06, [Math.sin(i * .75 - 3) * .1, .26 + (i % 3) * .035, Math.cos(i * .75 - 3) * .1 + .015], [1, 1, 1], h, 7);
    if (o.style === 1) k.ball(.085, [0, .34, -.08], 1, h, 10).ring(.05, .015, [0, .29, -.06], [PI / 2 - .4, 0, 0], cloth(o.coat), 10, 5);
    if (o.style === 2) { for (const x of [-1, 1]) for (let i = 0; i < 4; i++) k.ball(.045 - i * .004, [x * (.15 + i * .012), .1 - i * .07, -.02], 1, h, 7); }
    if (o.beard) k.ball(.11, [0, .05, .075], [1.05, 1.15, .75], h, 12).ball(.07, [0, -.07, .08], [.8, 1.4, .6], h, 9);
    if (o.hat) k.lathe([[.175, .2], [.27, .19], [.275, .21], [.175, .235], [.165, .31], [.1, .37], [.001, .385]], 0, 0, { c: o.hat, l: L.METAL, m: .4, r: .5 }, 20).cyl(.045, .04, .06, [0, .285, .175], [PI / 2, 0, 0], BRASS, 10).cyl(.034, .034, .02, [0, .285, .21], [PI / 2, 0, 0], glow(0xffd28a, 5), 10);
    if (o.goggles) for (const x of [-1, 1]) k.ring(.042, .013, [x * .056, .27, .14], [-.35, 0, 0], BRASS, 12, 5).cyl(.038, .038, .015, [x * .056, .27, .14], [PI / 2 - .35, 0, 0], { c: 0x2f7d78, r: .05, m: .3 }, 12);
  });
  for (const [a, f, x] of [['aL', 'fL', 1], ['aR', 'fR', -1]]) {
    R.on(a, k => k.ball(.085, [0, -.01, 0], 1, coat, 10).cyl(.068, .06, .27, [x * .02, -.14, 0], [0, 0, x * .13], coat, 10));
    R.on(f, k => k.cyl(.062, .07, .16, [0, -.05, 0], 0, coat, 10).cyl(.074, .074, .035, [0, -.13, 0], 0, trim, 10).cyl(.036, .034, .1, [0, -.18, 0], 0, sk, 8).ball(.046, [0, -.25, .005], [.75, 1.1, 1], sk, 9).ball(.018, [-x * .03, -.235, .035], [1, 1.7, 1], sk, 6));
  }
  for (const [l, q] of [['lL', 'sL'], ['lR', 'sR']]) { R.on(l, k => k.cyl(.1, .078, .4, [0, -.2, 0], 0, under, 10)); R.on(q, k => k.cyl(.076, .062, .26, [0, -.1, 0], 0, under, 10).cyl(.082, .076, .2, [0, -.27, 0], 0, boot, 10).box(.13, .1, .27, [0, -.4, .05], 0, boot).ring(.083, .012, [0, -.19, 0], [PI / 2, 0, 0], BRASS, 12, 4)); }
  R.finish(m, 1.3, 1); R.root.scale.setScalar(s); return R;
}
export const detail = (R, near) => { const g = R.mesh.geometry; g.setDrawRange(0, near ? Infinity : g.userData.coarse); };
export function animVillager(R, t, walk, talk) {
  const b = R.b, s = Math.sin(t * 7) * walk; b.lL.rotation.x = -s * .7; b.lR.rotation.x = s * .7; b.sL.rotation.x = Math.max(0, Math.cos(t * 7)) * walk * .8; b.sR.rotation.x = Math.max(0, -Math.cos(t * 7)) * walk * .8;
  b.aL.rotation.x = s * .6; b.aR.rotation.x = -s * .6 - talk * (.7 + .35 * Math.sin(t * 5)); b.fR.rotation.x = -talk * (.7 + .3 * Math.sin(t * 6.3)); b.fL.rotation.x = -.15 - walk * .3; b.aL.rotation.z = .07; b.aR.rotation.z = -.07;
  b.hip.position.y = R.at.hip[1] + Math.abs(Math.cos(t * 7)) * .04 * walk; b.chest.rotation.x = Math.sin(t * 1.6) * .015 + walk * .05; b.head.rotation.x = talk * Math.sin(t * 4) * .06;
}

// ---------- Pebble: a lantern-backed burrowing beetle you ride ----------
const SHELL = 0xe9dcc0, SEA = 0x1f8f8a, PLUM = 0x6b3f78;
export function pebble(m) {
  const R = new Rig({ body: [null, 0, 1.55, 0], wL: ['body', .12, 2.2, -.35], wR: ['body', -.12, 2.2, -.35], bore: ['body', 0, 1.3, 1.15], aL: ['body', .85, 1.55, .45], dL: ['aL', .98, 1.0, .75], aR: ['body', -.85, 1.55, .45], dR: ['aR', -.98, 1.0, .75], hL: ['body', .6, 1.25, -.1], kL: ['hL', .78, .8, .38], tL: ['kL', .78, .28, -.12], hR: ['body', -.6, 1.25, -.1], kR: ['hR', -.78, .8, .38], tR: ['kR', -.78, .28, -.12], ant: ['body', 0, 2.3, .55], key: ['body', 0, 1.7, -1.25] });
  const sea = paint(SEA), shell = paint(SHELL), plum = paint(PLUM);
  R.on('body', k => {
    k.ball(1, [0, 0, 0], [.9, .72, 1.12], shell, 30).ring(.93, .07, [0, -.05, 0], [PI / 2, 0, 0], BRASS, 40, 7).lathe([[.001, -.75], [.5, -.7], [.8, -.42], [.9, -.1]], 0, 0, DARK, 28);
    k.ball(.6, [0, .42, .48], [1, .82, .95], { c: 0x123c44, r: .02, m: .4 }, 26); for (const a of [-.62, 0, .62]) k.ring(.6, .035, [0, .42, .48], [0, a + PI / 2, 0], BRASS, 30, 5); k.ring(.59, .05, [0, .4, .48], [PI / 2, 0, 0], BRASS, 32, 6);
    for (const x of [-1, 1]) { k.cyl(.17, .2, .16, [x * .58, .0, .94], [PI / 2 - .1, x * .45, 0], BRASS, 16).ball(.14, [x * .61, .01, 1.01], [1, 1, .55], glow(0xffd489, 4.5), 12); for (let i = 0; i < 4; i++) k.ball(.045, [x * .87, .05 + i * .03, .4 - i * .28], 1, BRASS, 6); k.tube([[x * .5, -.3, -.75], [x * .75, -.1, -1.0], [x * .72, .4, -1.05]], .07, metal(0xb0633c, .3, .8), 10, 7).cyl(.11, .08, .14, [x * .72, .45, -1.05], 0, DARK, 9); }
    k.ring(.3, .06, [0, .15, -1.12], [0, 0, 0], BRASS, 22, 6).cyl(.27, .27, .1, [0, .15, -1.1], [PI / 2, 0, 0], glow(0xff8a3c, 1.4), 18);
  });
  for (const [w, x] of [['wL', 1], ['wR', -1]]) R.on(w, k => { k.push(mat([x * .33, -.38, -.28], [0, 0, 0])); k.ball(1, [0, 0, 0], [.5, .5, .85], sea, 20).ball(.13, [x * .28, .32, .3], [1, .6, 1.2], glow(0xffb25a, 2), 10).ball(.1, [x * .33, .27, -.15], [1, .6, 1.2], glow(0xffb25a, 2), 10).ball(.075, [x * .33, .2, -.5], [1, .6, 1.2], glow(0xffb25a, 2), 9).tube([[-x * .2, .43, .55], [-x * .22, .5, 0], [-x * .2, .36, -.65]], .035, BRASS, 12, 5); k.pop(); });
  R.on('bore', k => k.cyl(.36, .42, .3, [0, 0, -.1], [PI / 2, 0, 0], DARK, 20).ring(.38, .06, [0, 0, .05], 0, BRASS, 22, 6).add(G.drill(.36, 1.05, 3), mat([0, 0, .06], [PI / 2, 0, 0]), metal(0xd8c08a, .2, .9)));
  R.on('ant', k => { for (const x of [-1, 1]) k.tube([[x * .15, 0, 0], [x * .3, .4, .1], [x * .5, .62, .4]], .025, DARK, 10, 5).ball(.07, [x * .5, .62, .4], 1, glow(0xffb25a, 5), 9); });
  R.on('key', k => k.cyl(.05, .05, .35, [0, 0, -.1], [PI / 2, 0, 0], BRASS, 8).ring(.16, .04, [0, .15, -.28], [0, 0, 0], BRASS, 16, 6).ring(.16, .04, [0, -.15, -.28], 0, BRASS, 16, 6));
  for (const [a, d, x] of [['aL', 'dL', 1], ['aR', 'dR', -1]]) { R.on(a, k => k.ball(.2, [0, 0, 0], 1, BRASS, 12).rod([0, 0, 0], [x * .13, -.55, .3], .1, DARK).ball(.24, [x * .06, -.22, .12], [.8, 1.2, .9], plum, 12)); R.on(d, k => k.ball(.17, [0, 0, 0], 1, BRASS, 10).cyl(.15, .18, .3, [0, 0, .15], [PI / 2, 0, 0], sea, 14).add(G.drill(.17, .5, 3), mat([0, 0, .28], [PI / 2, 0, 0]), metal(0xd8c08a, .2, .9))); }
  for (const [h, kn, t, x] of [['hL', 'kL', 'tL', 1], ['hR', 'kR', 'tR', -1]]) {
    R.on(h, k => k.ball(.25, [0, 0, 0], 1, BRASS, 14).rod([0, 0, 0], [x * .18, -.45, .48], .13, DARK).ball(.3, [x * .1, -.2, .22], [.7, .95, 1.1], sea, 14));
    R.on(kn, k => k.ball(.17, [0, 0, 0], 1, BRASS, 12).rod([0, 0, 0], [0, -.52, -.5], .09, STEEL).rod([.08, .05, -.1], [.08, -.4, -.5], .035, BRASS));
    R.on(t, k => { k.ball(.14, [0, 0, 0], 1, BRASS, 10); for (const a of [-.6, 0, .6, PI]) k.push(mat([0, -.1, 0], [0, a, 0])).box(.17, .15, .42, [0, -.08, .25], [.12, 0, 0], shell).box(.12, .1, .14, [0, -.12, .48], [.3, 0, 0], DARK).pop(); });
  }
  R.finish(m, 2.8, 1.5); return R;
}
export function animPebble(R, t, walk, drill, awake) {
  const b = R.b, p = t * 9, s = Math.sin(p) * walk, c = Math.cos(p) * walk; b.hL.rotation.x = -s * .55; b.hR.rotation.x = s * .55; b.kL.rotation.x = Math.max(0, c) * .7; b.kR.rotation.x = Math.max(0, -c) * .7; b.tL.rotation.x = s * .4 - Math.max(0, c) * .5; b.tR.rotation.x = -s * .4 - Math.max(0, -c) * .5;
  b.body.position.y = lerp(1.2, 1.55, awake) + Math.abs(s) * .09 + Math.sin(t * 2) * .02 * awake; b.body.rotation.z = c * .05; if (awake < .9) { b.kL.rotation.x = b.kR.rotation.x = .6 * (1 - awake); b.hL.rotation.x = b.hR.rotation.x = -.5 * (1 - awake); }
  b.bore.rotation.z += drill * .6; b.aL.rotation.x = -drill * .5 + s * .25; b.aR.rotation.x = -drill * .5 - s * .25; b.dL.rotation.z -= drill * .5; b.dR.rotation.z += drill * .5; b.ant.rotation.x = Math.sin(t * 3) * .06; b.key.rotation.z += awake * .02 + walk * .04;
}

// ---------- hulks: the big machines Pebble can dock with ----------
export const HULKS = {
  mossback: { name: 'Mossback', a: 0x4f7a4a, b: 0xd9c48f, d: 0x3a4a3c, eye: 0xffc25a },
  tallow: { name: 'Tallow', a: 0xe6dcc8, b: 0x7a4a86, d: 0x3c3444, eye: 0x7ff0e0 },
  kilnwright: { name: 'Kilnwright', a: 0x2f4f7c, b: 0xd9803a, d: 0x2c3038, eye: 0xff8a3c },
};
export function hulk(m, kind, rust) {
  const K = HULKS[kind], A = rust ? metal(0x7a4630, .75, .5) : paint(K.a), B = rust ? metal(0x4d3a34, .8, .5) : paint(K.b), D = metal(rust ? 0x2a2224 : K.d, .5), T = rust ? metal(0x8a6a48, .6) : BRASS, E = glow(rust ? 0xc04cff : K.eye, 5), seam = glow(rust ? 0xa040e0 : 0xffa040, 2.2), DR = metal(0xe0c890, .2, .9);
  const tall = kind === 'tallow', wide = kind === 'mossback', sx = wide ? 2.5 : tall ? 1.75 : 2.15, sy = tall ? 7.1 : wide ? 5.9 : 6.3, hy = tall ? 4.6 : wide ? 3.3 : 3.7, lx = wide ? 1.25 : tall ? .8 : 1, cy = (sy + hy) / 2 + .35, ky = hy * .52, eY = sy - 2.0, wY = sy - 3.9;
  const cz = wide ? 1.75 : tall ? 1.2 : 1.6; // chest socket depth
  const R = new Rig({ hips: [null, 0, hy, 0], torso: ['hips', 0, cy, 0], shell: ['torso', 0, cy, 0], head: ['torso', 0, sy + (tall ? 1.0 : .6), wide ? .9 : .3], uL: ['torso', sx, sy, 0], fL: ['uL', sx + .15, eY, 0], gL: ['fL', sx + .15, wY, 0], uR: ['torso', -sx, sy, 0], fR: ['uR', -sx - .15, eY, 0], gR: ['fR', -sx - .15, wY, 0], hL: ['hips', lx, hy, 0], kL: ['hL', lx + .1, ky, .25], tL: ['kL', lx + .1, .55, -.15], hR: ['hips', -lx, hy, 0], kR: ['hR', -lx - .1, ky, .25], tR: ['kR', -lx - .1, .55, -.15],
    dL: ['fL', sx + .15, wY - .2, 0], dR: ['fR', -sx - .15, wY - .2, 0], core: ['torso', 0, cy + .1, cz], vL: ['torso', .5, sy, -1.2], vR: ['torso', -.5, sy, -1.2], pL: ['uL', sx + .25, sy + .55, 0], pR: ['uR', -sx - .25, sy + .55, 0], crest: ['head', 0, sy + (tall ? 1.9 : 1.3), .1] });
  R.on('hips', k => k.box(lx * 2 + .3, .75, 1.3, [0, 0, 0], 0, D).box(lx * 1.4, .9, .3, [0, -.35, .68], [.12, 0, 0], B).box(lx * 1.2, .8, .25, [0, -.35, -.68], [-.12, 0, 0], B).cyl(.55, .65, cy - hy, [0, (cy - hy) / 2, 0], 0, D, 18).ring(.68, .09, [0, .45, 0], [PI / 2, 0, 0], T, 24, 6));
  R.on('shell', k => {
    const h = sy - hy;
    if (wide) { // tortoise: layered dome plates over a low, broad frame
      k.ball(1, [0, .15, 0], [2.35, h * .62, 1.65], B, 30).ball(1, [0, .55, -.55], [2.75, h * .72, 1.75], A, 34);
      for (let r = 0; r < 3; r++) for (let i = 0; i < 9 - r * 2; i++) { const a = (i / (8 - r * 2) - .5) * 2.6, e = .15 + r * .42, x = Math.sin(a) * Math.cos(e), z = -Math.cos(a) * Math.cos(e), y = Math.sin(e); k.push(new THREE.Matrix4().lookAt(V(x, y, z), V(0, 0, 0), V(0, 1, 0)).setPosition(x * 2.8, .55 + y * h * .74, -.55 + z * 1.8)); k.cyl(.36, .5, .22, [0, 0, 0], [PI / 2, 0, 0], r & 1 ? A : metal(rust ? 0x5f3a2c : 0x3f6440, .5, .4), 6).ball(.14, [0, 0, .1], [1, 1, .5], (i + r) % 3 ? T : seam, 8); k.pop(); }
    } else if (tall) { // heron: narrow keel body with feather plates
      k.lathe([[.2, -h * .5], [.75, -h * .36], [1.05, .1], [1.25, h * .32], [.95, h * .48], [.4, h * .56]], 0, 0, A, 26); for (let j = 0; j < 5; j++) for (const x of [-1, 1]) k.push(mat([x * (1.1 - j * .07), h * .3 - j * .42, .15], [0, x * .7, x * .25])).box(.62, .5, .12, [0, 0, .3], [-.35, 0, 0], j & 1 ? A : B).pop(); k.box(.36, h * .8, .3, [0, -.1, -1.02], [.1, 0, 0], B);
      for (const x of [-1, 1]) for (let j = 0; j < 4; j++) k.push(mat([x * .55, h * .35 - j * .25, -1.0], [.5 + j * .12, x * .4, x * (.35 + j * .28)])).box(.42, 2.4 - j * .2, .08, [0, -1.1, 0], 0, j & 1 ? A : B).pop();
    } else { // furnace: riveted boiler with stacks
      k.lathe([[1.0, -h * .52], [1.55, -h * .4], [1.72, 0], [1.66, h * .3], [1.3, h * .5], [.6, h * .58]], 0, 0, A, 32); for (const y of [-.9, .0, .85]) { k.ring(1.7 - Math.abs(y) * .08, .1, [0, y, 0], [PI / 2, 0, 0], T, 36, 6); for (let i = 0; i < 18; i++) k.ball(.06, [Math.cos(i * PI / 9) * 1.74, y + .25, Math.sin(i * PI / 9) * 1.74], 1, T, 5); }
      for (const x of [-1, 1]) k.cyl(.26, .3, 2.5, [x * .75, h * .5 + .5, -1.05], [-.16, 0, 0], D, 14).lathe([[.28, 0], [.42, .3], [.36, .32], [.24, .05]], [x * .75, h * .5 + 1.65, -1.25], [-.16, 0, 0], T, 14).cyl(.2, .2, .06, [x * .75, h * .5 + 1.85, -1.28], [-.16, 0, 0], seam, 10); k.box(2.2, 1.0, .5, [0, -h * .18, -1.6], 0, B).box(1.7, .12, .1, [0, -h * .18, -1.88], 0, seam);
    }
    // the dock: an empty socket until Pebble arrives
    k.cyl(.92, 1.08, .4, [0, .1, cz - .3], [PI / 2, 0, 0], D, 30).ring(.95, .13, [0, .1, cz - .08], 0, T, 34, 8).cyl(.72, .72, .06, [0, .1, cz - .12], [PI / 2, 0, 0], metal(0x17191d, .7), 24); for (let i = 0; i < 6; i++) { const a = i * PI / 3 + PI / 6; k.box(.26, .16, .22, [Math.cos(a) * .95, .1 + Math.sin(a) * .95, cz - .02], [0, 0, a], T).ball(.05, [Math.cos(a) * .78, .1 + Math.sin(a) * .78, cz - .06], 1, seam, 6); }
    k.box(sx * 2 - .4, .55, .8, [0, sy - cy, 0], 0, D);
  });
  R.on('head', k => {
    if (wide) k.cyl(.3, .4, .9, [0, -.35, -.2], [.5, 0, 0], D, 14).ball(.55, [0, .05, .1], [1.25, .7, 1.1], A, 20).cyl(.24, .28, .3, [0, .05, .62], [PI / 2, 0, 0], T, 16).ball(.2, [0, .05, .74], [1, 1, .6], E, 12).box(1.1, .12, .5, [0, .38, .35], [.15, 0, 0], B);
    else if (tall) k.tube([[0, -1, -.2], [0, -.3, .15], [0, .3, -.1], [0, .7, .15]], .17, D, 16, 9).ball(.36, [0, .8, .2], [.8, .75, 1.25], A, 18).add(G.cyl(.03, .2, 1.5, 8), mat([0, .72, 1.15], [PI / 2 + .1, 0, 0], [1, 1, .55]), B).cyl(.13, .13, .62, [0, .88, .32], [0, 0, PI / 2], E, 12).box(.09, .28, 1.0, [0, 1.12, -.3], [-.25, 0, 0], B);
    else k.cyl(.42, .5, .25, [0, -.2, 0], 0, D, 18).ball(.26, [0, .2, 0], [1, 1.2, 1], E, 14).lathe([[.55, .45], [.5, .62], [.3, .82], [.08, .9]], 0, 0, B, 20).ring(.5, .06, [0, -.05, 0], [PI / 2, 0, 0], T, 20, 6); if (!wide && !tall) for (let i = 0; i < 7; i++) { const a = i / 7 * PI * 2; k.rod([Math.cos(a) * .48, -.08, Math.sin(a) * .48], [Math.cos(a) * .5, .5, Math.sin(a) * .5], .04, T, 6); }
  });
  for (const [u, f, g, d, p, x] of [['uL', 'fL', 'gL', 'dL', 'pL', 1], ['uR', 'fR', 'gR', 'dR', 'pR', -1]]) {
    const w = wide ? 1.2 : tall ? .8 : 1.05;
    R.on(u, k => { k.ball(.55 * w, [0, 0, 0], 1, T, 18).cyl(.3 * w, .27 * w, 1.6, [x * .07, -1, 0], 0, D, 14).box(.7 * w, 1.0, .8 * w, [x * .12, -1.05, 0], 0, A).ball(1, [x * .25, .25, 0], [.85 * w, .62 * w, .9 * w], B, 22).ring(.72 * w, .06, [x * .25, .18, 0], [PI / 2, 0, 0], T, 26, 5); });
    R.on(f, k => { k.ball(.4 * w, [0, 0, 0], 1, T, 16).lathe([[.3, -1.75], [.58, -1.6], [.62, -.9], [.46, -.3], [.3, -.15]].map(q => [q[0] * w, q[1]]), 0, 0, A, 20).ring(.6 * w, .08, [0, -1.25, 0], [PI / 2, 0, 0], T, 24, 6).ring(.53 * w, .05, [0, -.6, 0], [PI / 2, 0, 0], seam, 22, 5); for (let i = 0; i < 4; i++) k.push(mat([0, -1, 0], [0, i * PI / 2 + PI / 4, 0])).box(.2, .9, .12, [0, 0, .62 * w], 0, B).pop(); });
    R.on(g, k => { k.ball(.36 * w, [0, -.1, 0], 1, D, 12).box(.75 * w, .55, .65 * w, [0, -.4, 0], 0, D); for (let i = -1; i < 2; i++) k.box(.2 * w, .5, .22, [i * .25 * w, -.82, .15], [.2, 0, 0], STEEL).box(.18 * w, .4, .2, [i * .25 * w, -1.12, .02], [-.5, 0, 0], T); k.box(.2, .5, .22, [-x * .42 * w, -.6, .3], [.3, 0, x * .5], STEEL); });
    R.on(d, k => k.cyl(.62 * w, .7 * w, .5, [0, 0, 0], 0, D, 20).ring(.66 * w, .1, [0, -.18, 0], [PI / 2, 0, 0], T, 24, 6).add(G.drill(.66, 2.9, 4, .34, 18, 30), mat([0, -.22, 0], [PI, 0, 0], [w, 1, w]), DR));
    R.on(p, k => { k.cyl(.36, .48, .35, [0, 0, 0], [0, 0, -x * .45], D, 16).add(G.drill(.42, 1.7, 3), mat([x * .06, .12, 0], [0, 0, -x * .45]), DR); });
  }
  for (const [h, kn, t, x] of [['hL', 'kL', 'tL', 1], ['hR', 'kR', 'tR', -1]]) {
    const w = wide ? 1.35 : tall ? .75 : 1, q = hy - ky;
    R.on(h, k => k.ball(.46 * w, [0, 0, 0], 1, T, 16).rod([0, 0, 0], [x * .1, -q, .25], .24 * w, D).lathe([[.34, -q * .85], [.52, -q * .6], [.56, -q * .2], [.36, 0]].map(p => [p[0] * w, p[1]]), [x * .06, 0, .1], [-.12, 0, 0], A, 18));
    R.on(kn, k => k.ball(.38 * w, [0, 0, 0], 1, T, 14).box(.5 * w, .55, .22, [0, 0, .36 * w], 0, B).rod([0, 0, 0], [0, .55 - ky, -.4], .2 * w, D).lathe([[.36, -(ky - .6)], [.56, -(ky - .75)], [.5, -(ky - .6) * .45], [.34, -.2]].map(p => [p[0] * w, p[1]]), [0, 0, -.16], [.18, 0, 0], A, 18).rod([.0, -.2, -.5], [0, .7 - ky, -.72], .07, T));
    R.on(t, k => { k.ball(.32 * w, [0, 0, 0], 1, T, 12).box(1.0 * w, .4, 1.7, [0, -.33, .3], 0, D).box(.9 * w, .35, .9, [0, -.08, .55], [.28, 0, 0], A); for (const i of [-.3, 0, .3]) k.box(.26 * w, .32, .5, [i * w, -.36, 1.25], 0, T); });
  }
  // parts that only unfold once Pebble docks
  // docked Pebble: its shell opens into a six-petal lantern iris around a burning glass heart
  R.on('core', k => { k.cyl(.6, .72, .3, [0, 0, -.05], [PI / 2, 0, 0], DARK, 24).ball(.42, [0, 0, .14], [1, 1, .6], glow(0xff9a3c, 3.2), 20).ring(.46, .06, [0, 0, .2], 0, BRASS, 30, 6);
    for (let i = 0; i < 6; i++) { const t = i * PI / 3; k.push(mat([Math.cos(t) * .72, Math.sin(t) * .72, .12], [0, 0, t])).ball(1, [.06, 0, 0], [.4, .27, .13], i & 1 ? paint(SHELL) : paint(SEA), 14).rod([-.25, 0, .1], [.4, 0, .1], .025, BRASS).ball(.06, [.46, 0, .06], 1, glow(0xffb25a, 5), 7).pop(); k.rod([0, 0, .42], [Math.cos(t + .5) * .44, Math.sin(t + .5) * .44, .2], .02, BRASS); } });
  for (const [v, x] of [['vL', 1], ['vR', -1]]) R.on(v, k => { for (let j = 0; j < 4; j++) { k.push(mat([0, -j * .25, 0], [-.25, 0, -x * (.45 + j * .42)])); const h = 3.6 - j * .55; k.box(.3, h * .55, .16, [0, h * .3, 0], 0, paint(SEA)).box(.07, h * .5, .2, [0, h * .3, 0], 0, glow(0xffa040, 3)).cyl(.26, .2, .22, [0, h * .58, 0], 0, BRASS, 14).add(G.drill(.26, h * .42, 3), mat([0, h * .6, 0]), DR); k.pop(); } });
  R.on('crest', k => { for (const a of [-.65, 0, .65]) k.push(mat([a * .5, -.25, -.15], [-.35, 0, -a])).cyl(.14, .17, .18, [0, 0, 0], 0, BRASS, 12).add(G.drill(.15, a ? .8 : 1.25, 3), mat([0, .05, 0]), DR).pop(); });
  R.finish(m, 8, 5); Object.assign(R, { kind, K, rust, sx, sy, cy, cz, combo: 0, aimL: null, aimR: null, punch: [0, 0], spin: 0, kneel: 0, eyeY: cy + 1.35 }); setCombo(R, 0); return R;
}
export function setCombo(R, c) { R.combo = c; const g = (n, a, b) => { const t = smooth(a, b, c), s = Math.max(.001, t * (1 + .25 * Math.sin(t * PI))); R.b[n].scale.setScalar(s); }; g('core', .0, .15); g('crest', .6, .8); g('vL', .45, .75); g('vR', .5, .8); g('pL', .35, .6); g('pR', .4, .65); g('dL', .2, .45); g('dR', .25, .5); for (const n of ['gL', 'gR']) R.b[n].scale.setScalar(Math.max(.001, 1 - smooth(.15, .3, c))); }
export function firstPerson(R, on) { for (const n of ['shell', 'head']) R.b[n].scale.setScalar(on ? .001 : 1); for (const [n, s] of [['core', 0], ['vL', .45], ['vR', .5]]) if (on) R.b[n].scale.setScalar(.001); if (!on) setCombo(R, R.combo); }
const _q = new THREE.Quaternion(), _d = V(), DOWN = V(0, -1, 0), REST = new THREE.Quaternion();
export function animHulk(R, t, dt, walk) {
  const b = R.b, p = t * (R.kind === 'tallow' ? 4 : 4.8), s = Math.sin(p) * walk, c = Math.cos(p) * walk, k = R.kneel;
  b.hL.rotation.x = -s * .55 - k * 1.25; b.hR.rotation.x = s * .55 - k * .3; b.kL.rotation.x = Math.max(0, c) * .75 + k * 1.5; b.kR.rotation.x = Math.max(0, -c) * .75 + k * 1.7; b.tL.rotation.x = s * .3 - Math.max(0, c) * .4 - k * .25; b.tR.rotation.x = -s * .3 - Math.max(0, -c) * .4 + k * .4;
  b.hips.position.y = R.at.hips[1] - k * R.at.hips[1] * .4 + Math.abs(s) * .16 + Math.sin(t * 1.4) * .035; b.hips.rotation.y = s * .1; b.torso.rotation.y = -s * .13; b.torso.rotation.x = k * .35 + walk * .06; b.torso.rotation.z = c * .025; b.head.rotation.x = k * .4; b.head.rotation.y = Math.sin(t * .5) * .12 * (1 - k);
  for (const [i, u, f, x, a, dr] of [[0, 'uL', 'fL', 1, R.aimL, 'dL'], [1, 'uR', 'fR', -1, R.aimR, 'dR']]) {
    R.punch[i] = Math.max(0, R.punch[i] - dt * 3); const e = Math.sin(Math.min(1, R.punch[i]) * PI);
    if (a) { _d.copy(a); _q.setFromUnitVectors(DOWN, _d.normalize()); b[u].quaternion.slerp(_q, 1 - Math.exp(-dt * 14)); b[f].rotation.x = lerp(b[f].rotation.x, -.12, .2); } else { REST.setFromEuler(new THREE.Euler(x * s * .45 - .06, 0, x * (R.kind === 'mossback' ? .2 : .13))); b[u].quaternion.slerp(REST, 1 - Math.exp(-dt * 8)); b[f].rotation.x = lerp(b[f].rotation.x, -.35 - walk * .2, .15); }
    b[f].position.copy(b[f].userData.home); b[f].position.y -= e * 1.5; b[dr].rotation.y += dt * (R.combo > .4 ? 3 + (a ? 22 : 0) : 0) * x;
  }
  b.pL.rotation.y += dt * 2 * R.combo; b.pR.rotation.y -= dt * 2 * R.combo; b.vL.rotation.z = Math.sin(t * 1.3) * .05; b.vR.rotation.z = -Math.sin(t * 1.3) * .05;
}

// ---------- the Grindmaw: a stone-eating worm ----------
export const SEG = 18;
export function grindmaw(m) {
  const bones = {}; for (let i = 0; i < SEG; i++) bones['s' + i] = [null, 0, 0, -i * 1.55]; for (let i = 0; i < 4; i++) bones['j' + i] = ['s0', Math.cos(i * PI / 2) * 1.3, Math.sin(i * PI / 2) * 1.3, 1.2]; bones.bit = ['s0', 0, 0, .6];
  const R = new Rig(bones), H = [metal(0x5c4a52, .7, .35), metal(0x41363f, .75, .35)], bone = { c: 0xcbb898, l: L.CLAY, r: .3 };
  for (let i = 0; i < SEG; i++) R.on('s' + i, k => {
    const r = (i ? 1.75 : 1.9) * (1 - Math.pow(i / SEG, 3) * .6); k.lathe([[r * .72, -.9], [r, -.6], [r * 1.08, .25], [r * .8, .75]], 0, [PI / 2, 0, 0], H[i & 1], 22).ring(r * .82, .1, [0, 0, .78], 0, glow(0xb050ff, 2.4), 24, 5);
    for (let j = 0; j < 7; j++) { const a = j / 7 * PI * 2 + (i & 1) * .45; k.push(mat([Math.cos(a) * r, Math.sin(a) * r, 0], [0, 0, a - PI / 2])).box(.75, .3, 1.25, [0, .05, 0], [.14, 0, 0], H[1 - (i & 1)]).add(G.cyl(.01, .17, .9, 7), mat([0, .5, -.35], [-.8, 0, 0]), bone).pop(); }
  });
  R.on('s0', k => { k.lathe([[1.9, .6], [1.95, 1.0], [1.5, 1.2], [1.1, .4], [.01, .2]], 0, [PI / 2, 0, 0], H[0], 26); for (let i = 0; i < 6; i++) { const a = i * PI / 3 + .5; k.ball(.2, [Math.cos(a) * 1.85, Math.sin(a) * 1.85, .85], 1, glow(0xd070ff, 6), 9); } for (let i = 0; i < 16; i++) { const a = i * PI / 8; k.add(G.cyl(.01, .11, .55, 6), mat([Math.cos(a) * 1.25, Math.sin(a) * 1.25, 1.15], [PI / 2, 0, 0]), bone); } });
  for (let i = 0; i < 4; i++) R.on('j' + i, k => { const a = i * PI / 2; k.push(mat([0, 0, 0], [0, 0, a])).ball(.42, [.1, 0, 0], 1, STEEL, 12).box(.55, .5, 1.5, [.25, 0, .7], [0, -.15, 0], H[1]).add(G.drill(.4, 1.6, 3), mat([.12, 0, 1.3], [0, -.35, PI / 2 * 0]).multiply(mat([0, 0, 0], [PI / 2, 0, 0])), metal(0x9a8f96, .3, .8)).pop(); });
  R.on('bit', k => k.add(G.drill(.95, 1.9, 3, .35, 20), mat([0, 0, 0], [PI / 2, 0, 0]), metal(0x8a7f86, .3, .8)).ball(.35, [0, 0, .1], 1, glow(0xd070ff, 4), 10));
  R.finish(m, 60, 0); R.mesh.frustumCulled = false; return R;
}

// ---------- hand tools ----------
export function relicMesh(m) { // the Ember Auger: brass ring handle, glass coil, six-fluted bit
  const k = new Kit(); k.ring(.055, .012, [0, .15, 0], 0, BRASS, 22, 7).ring(.032, .007, [0, .15, 0], [0, PI / 2, 0], metal(0xb0633c, .3, .9), 16, 6).cyl(.02, .026, .05, [0, .085, 0], 0, BRASS, 12).cyl(.024, .024, .075, [0, .03, 0], 0, glow(0xff8a3c, 5), 14).ring(.028, .005, [0, .055, 0], [PI / 2, 0, 0], BRASS, 16, 5).ring(.028, .005, [0, .005, 0], [PI / 2, 0, 0], BRASS, 16, 5);
  for (let i = 0; i < 6; i++) { const a = i * PI / 3; k.rod([Math.cos(a) * .028, .065, Math.sin(a) * .028], [Math.cos(a + .7) * .028, -.005, Math.sin(a + .7) * .028], .0035, BRASS, 4); } k.add(G.drill(.03, .13, 4), mat([0, -.01, 0], [PI, 0, 0]), metal(0xe8c98a, .2, .95)); return new THREE.Mesh(k.geometry(), m);
}
export function handDrill(m, big) { // points along -Z
  const k = new Kit(), g = { c: 0x7a4f30, l: L.WOOD }; k.cyl(.022, .026, .14, [0, -.05, .05], [.35, 0, 0], g, 10).cyl(.038, .042, .2, [0, .03, -.03], [PI / 2, 0, 0], metal(0x2f7d78, .4, .5), 16).ring(.042, .008, [0, .03, -.12], 0, BRASS, 18, 6).ring(.043, .008, [0, .03, .05], 0, BRASS, 18, 6).cyl(.06, .06, .014, [.05, .03, .0], [0, 0, PI / 2], BRASS, 16).rod([.06, .03, 0], [.06, .09, 0], .007, STEEL, 6).cyl(.012, .012, .04, [.08, .09, 0], [0, 0, PI / 2], g, 8);
  const a = new THREE.Mesh(k.geometry(), m), k2 = new Kit(); k2.cyl(.03, .034, .04, [0, 0, -.01], [PI / 2, 0, 0], STEEL, 14).add(G.drill(big ? .05 : .036, big ? .3 : .22, 4), mat([0, 0, -.02], [-PI / 2, 0, 0]), big ? { ...BRASS, e: .5 } : STEEL); const bit = new THREE.Mesh(k2.geometry(), m); bit.position.set(0, .03, -.14); a.add(bit); a.userData.bit = bit; return a;
}
export function glove(m, x) { const k = new Kit(), l = { c: 0x8a5a36, l: L.CLOTH, r: .4 }; k.ball(.045, [0, 0, .02], [.85, .6, 1.1], l, 12).cyl(.04, .048, .08, [0, 0, .09], [PI / 2, 0, 0], cloth(0x2f7d78), 12).ring(.045, .007, [0, 0, .06], 0, BRASS, 14, 5); for (let i = 0; i < 4; i++) k.tube([[(i - 1.5) * .02, 0, -.02], [(i - 1.5) * .022, 0, -.055], [(i - 1.5) * .02, -.022, -.07], [(i - 1.5) * .018, -.035, -.05]], .0105, l, 6, 6); k.tube([[-x * .035, 0, .01], [-x * .052, -.005, -.02], [-x * .04, -.02, -.045]], .012, l, 6, 6); return new THREE.Mesh(k.geometry(), m); }
export function cockpit(m) { // brass ribs and a dash around the driver; origin at eye level, facing -Z
  const k = new Kit(), leather = { c: 0x5a3626, l: L.CLOTH, r: .4 };
  for (const s of [-1, 1]) k.tube([[s * .62, -.75, -.55], [s * .82, -.1, -.75], [s * .7, .5, -.6], [s * .2, .78, -.2]], .028, BRASS, 18, 7).rod([s * .4, -.75, -.35], [s * .4, -.5, -.42], .018, STEEL).ball(.035, [s * .4, -.48, -.42], 1, { c: 0xa5512f, r: .15 }, 10).box(.12, .1, .7, [s * .52, -.78, -.2], 0, leather);
  k.tube([[-.82, -.1, -.75], [0, .02 + .5, -1.0], [.82, -.1, -.75]], .02, BRASS, 22, 6).box(1.2, .1, .34, [0, -.72, -.72], [.35, 0, 0], metal(0x2f6b66, .4, .5)).box(1.25, .05, .06, [0, -.63, -.87], 0, BRASS);
  for (const x of [-.42, -.24, .24, .42]) k.cyl(.07, .075, .04, [x, -.665, -.7], [.35, 0, 0], BRASS, 18).cyl(.058, .058, .045, [x, -.662, -.7], [.35, 0, 0], glow(0xffdca0, .9), 18).box(.006, .008, .045, [x + .01, -.64, -.7], [.35, x * 4, 0], { c: 0x7a2a1a });
  k.cyl(.1, .12, .06, [0, -.655, -.68], [.35, 0, 0], DARK, 20).ring(.1, .014, [0, -.63, -.675], [PI / 2 + .35, 0, 0], BRASS, 22, 6); return new THREE.Mesh(k.geometry(), m);
}
