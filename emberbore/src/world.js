import * as THREE from 'three';
import { V, Kit, G, L, mat, rng, clamp, lerp, smooth, angDiff, fbm, noise3, tiles } from './util.js';
import { U, MAP, material, glowPoints } from './material.js';

export const CAVE_R = 60, HOLE_R = 13, HOLE_Y = 34;
const PI = Math.PI;
export function H(x, z) {
  const r = Math.hypot(x, z), d = Math.abs(angDiff(Math.atan2(z, x), PI)), A = 1 - smooth(.78, 1.05, d), stair = d * r < 2.1;
  const t1 = stair ? clamp((r - 24.6) / 5.4) : smooth(29.5, 30.2, r), t2 = stair ? clamp((r - 35.6) / 5.4) : smooth(40.5, 41.2, r);
  const edge = smooth(6, 14, r) * (1 - smooth(50, 56, r) * (1 - smooth(4, 9, Math.abs(z))) * (x > 0 ? 1 : 0));
  const pond = -1.1 * (1 - smooth(4.4, 6.2, Math.hypot(x - 30, z - 21)));
  return (t1 * 2.6 + t2 * 2.8) * A + fbm(x * .09, 3, z * .09, 3) * .55 * edge * (stair ? 0 : 1) + pond;
}
export const wallR = (th, y) => {
  const gate = smooth(.09, .28, Math.abs(angDiff(th, 0)));
  const prof = y < 12 ? CAVE_R + Math.sin(y / 12 * PI) * 2.5 : lerp(CAVE_R, HOLE_R, Math.pow((y - 12) / (HOLE_Y - 12), 1.75));
  const c = Math.cos(th), s = Math.sin(th);
  return prof + fbm(c * 5, y * .14, s * 5, 5) * 9 * gate * smooth(HOLE_Y + 1, 16, y) + (1 - Math.abs(noise3(c * 9, y * .3, s * 9))) * 1.8 * gate - 1.2 * gate + noise3(c * 6, 1, s * 6) * 1.6 * smooth(20, HOLE_Y, y);
};

export function buildWorld() {
  const rand = rng(77), lamps = [], glows = [], cols = [], scene = new THREE.Group();
  const R = (a, b) => a + rand() * (b - a);
  const kits = [new Kit(), new Kit(), new Kit()], [vk, tk, ck] = kits; // village, terraces/yard, cave decor
  let k = vk;
  const wpos = (x, y, z) => { const v = V(x, y, z).applyMatrix4(k.top()); return [v.x, v.y, v.z]; };
  const WARM = [1, .56, .2], TEAL = [.12, .8, .72], VIOLET = [.6, .28, 1];
  const lamp = (x, y, z, c = WARM, pow = 9, size = 1.5, range = 15) => { const p = wpos(x, y, z); lamps.push({ p, c, pow, range }); glows.push({ p, c, s: size }); };
  const collide = (x, z, r, y0 = -1, y1 = 4, solid = true) => { const p = wpos(x, 0, z); cols.push({ x: p[0], z: p[2], r, y0: p[1] + y0, y1: p[1] + y1, solid }); };

  const wood = 0x7a4f30, dark = 0x4a3223, iron = 0x59616b, brass = 0xc08a3e, copper = 0xb0633c;
  const oW = { c: wood, l: L.WOOD }, oD = { c: dark, l: L.WOOD }, oI = { c: iron, l: L.METAL, m: .75, r: .45 }, oB = { c: brass, l: L.METAL, m: .85, r: .3 }, oC = { c: copper, l: L.METAL, m: .8, r: .35 };
  const slab = new THREE.BoxGeometry(1, 1, 1);

  function lantern(x, y, z, big = 1, c = WARM, pow = 9) {
    const s = .17 * big;
    k.cyl(s * .9, s * 1.15, s * .4, [x, y - s * 1.2, z], 0, oB, 8).cyl(s * .25, s * 1.35, s * .9, [x, y + s * 1.5, z], 0, oB, 8);
    k.ball(s * .95, [x, y, z], [1, 1.15, 1], { c: new THREE.Color(...c).lerp(new THREE.Color(1, .9, .7), .35), e: 5 }, 10);
    for (let i = 0; i < 4; i++) { const a = i * PI / 2 + .4; k.rod([x + Math.cos(a) * s * 1.1, y - s * 1.1, z + Math.sin(a) * s * 1.1], [x + Math.cos(a) * s * 1.1, y + s * 1.1, z + Math.sin(a) * s * 1.1], s * .09, oI, 4); }
    k.ring(s * .25, s * .06, [x, y + s * 2.2, z], [0, 0, 0], oI, 8, 4); lamp(x, y, z, c, pow, 1.5 * big);
  }
  function post(x, z, h = 3.1, rot = 0) {
    k.push(mat([x, H(x, z), z], [0, rot, 0]));
    k.cyl(.26, .34, .35, [0, .12, 0], 0, { c: 0x6d675e, l: L.ROCK }, 8).cyl(.07, .1, h, [0, h / 2, 0], 0, oD, 8).tube([[0, h - .5, 0], [.1, h + .1, 0], [.55, h + .15, 0]], .045, oI, 8, 5).rod([0, h - .7, 0], [.4, h + .1, 0], .03, oI, 5);
    lantern(.55, h - .3, 0, 1.15); collide(0, 0, .2, 0, 1.5); k.pop();
  }
  const crate = (x, y, z, s = .7, r = 0) => { k.push(mat([x, y + s / 2, z], [0, r, 0], s)); k.box(.94, .94, .94, [0, 0, 0], 0, oW); for (const a of [-1, 1]) for (const b of [-1, 1]) k.box(.1, 1, .1, [a * .46, 0, b * .46], 0, oD).box(1, .1, .1, [0, a * .46, b * .46], 0, oD).box(.1, .1, 1, [a * .46, b * .46, 0], 0, oD); k.pop(); };
  const barrel = (x, y, z, s = 1, o = oW) => { k.lathe([[.001, 0], [.3, 0], [.38, .25], [.4, .45], [.38, .65], [.3, .9], [.26, .9], [.25, .84], [.001, .84]].map(p => [p[0] * s, p[1] * s]), [x, y, z], 0, o, 14); for (const h of [.16, .74]) k.ring(.36 * s, .022 * s, [x, y + h * s, z], [PI / 2, 0, 0], oI, 14, 4); };
  const mush = (x, y, z, s, c, glow) => { k.push(mat([x, y, z], [R(-.15, .15), R(0, 6), R(-.15, .15)], s)); k.lathe([[.13, 0], [.09, .3], [.08, .7], [.12, .95]], 0, 0, { c: 0xd9cdb0, l: L.CLAY }, 8).lathe([[.12, .86], [.42, .8], [.5, .84], [.44, 1.02], [.25, 1.2], [.001, 1.26]], 0, 0, { c, l: L.CLAY, e: glow ? .42 : 0 }, 14); k.pop(); };

  // ---------- houses: round clay-and-timber homes with shingled caps ----------
  function house(x, z, rot, r, h, o = {}) {
    const y = H(x, z) - .1; k.push(mat([x, y, z], [0, rot, 0]));
    const clay = o.clay ?? 0xb98f68, roof = o.roof ?? 0x2f6f73, levels = o.levels ?? 1;
    k.cyl(r + .28, r + .5, .7, [0, .2, 0], 0, { c: 0x6f6a63, l: L.ROCK }, 28);
    for (let i = 0; i < 22; i++) { const a = i / 22 * PI * 2; if (Math.abs(angDiff(a, PI / 2)) > .3) k.add(G.rock(i % 3), mat([Math.cos(a) * (r + .32), .32, Math.sin(a) * (r + .32)], [0, i, 0], [.42, .34, .34]), { c: [0x7d766c, 0x696660, 0x857a6a][i % 3], l: L.ROCK, ao: .8 }); }
    let y0 = .4, rr = r;
    for (let f = 0; f < levels; f++) {
      const hh = f ? h * .8 : h;
      k.lathe([[rr * .99, 0], [rr * 1.04, hh * .3], [rr, hh * .75], [rr * .93, hh]], [0, y0, 0], 0, { c: clay, l: L.CLAY, ao: .95 }, 36);
      const ribs = 10; for (let i = 0; i < ribs; i++) { const a = (i + .5) / ribs * PI * 2 + PI / 2; k.tube([0, .3, .75, 1].map((t, j) => [Math.cos(a) * rr * [1.01, 1.055, 1.02, .955][j], y0 + t * hh, Math.sin(a) * rr * [1.01, 1.055, 1.02, .955][j]]), .1, oD, 6, 5); }
      k.ring(rr * 1.02, .11, [0, y0 + .08, 0], [PI / 2, 0, 0], oD, 36, 5).ring(rr * .96, .12, [0, y0 + hh - .04, 0], [PI / 2, 0, 0], oD, 36, 5);
      for (const a of f ? [PI / 2, .3, PI - .3, -PI / 2] : [PI / 2 - 1.0, PI / 2 + 1.0, -.6, PI + .6]) { // windows
        k.push(mat([Math.cos(a) * rr * 1.03, y0 + hh * .52, Math.sin(a) * rr * 1.03], [0, PI / 2 - a, 0]));
        k.cyl(.42, .42, .08, [0, 0, .02], [PI / 2, 0, 0], { c: 0xffb45e, e: 2.1 }, 20).ring(.44, .085, [0, 0, .07], 0, oW, 22, 6).box(.05, .84, .06, [0, 0, .08], 0, oD).box(.84, .05, .06, [0, 0, .08], 0, oD);
        k.box(1.05, .09, .3, [0, -.52, .16], 0, oW); for (let j = -1; j < 2; j++) k.ball(.13, [j * .27, -.4, .2], [1, 1, 1], { c: [0x5f8f4e, 0xd8694f, 0x4d7f52][j + 1], l: L.CLAY }, 7);
        k.pop();
      }
      y0 += hh; if (f < levels - 1) { k.ring(rr + .2, .14, [0, y0, 0], [PI / 2, 0, 0], oW, 32, 5); rr *= .84; }
    }
    // roof
    const rows = 8, RR = rr + .85, rh = o.rh ?? rr * .95, prof = t => [RR * Math.pow(1 - t, .75) + .12, y0 - .25 + rh * Math.pow(t, .85)], base = new THREE.Color(roof), tc = new THREE.Color();
    k.lathe([...Array(9)].map((_, i) => prof(i / 8)).map(p => [p[0] * .95, p[1] - .03]), 0, 0, oD, 24).lathe([[.01, y0 - .12], [RR * .93, y0 - .2]], 0, 0, { ...oD, ao: .45 }, 24);
    for (let j = 0; j < rows; j++) {
      const [r1, y1] = prof(j / rows), [r2, y2] = prof((j + 1) / rows), n = Math.max(7, Math.round(r1 * 2 * PI / .52)), len = Math.hypot(r1 - r2, y2 - y1) * 1.3, tilt = Math.atan2(r1 - r2, y2 - y1);
      for (let i = 0; i < n; i++) { const a = (i + (j & 1) * .5) / n * PI * 2, rm = (r1 + r2) / 2; tc.copy(base).multiplyScalar(R(.72, 1.22)); k.add(slab, mat([Math.cos(a) * rm, (y1 + y2) / 2, Math.sin(a) * rm], [-tilt - .1 + R(-.03, .03), PI / 2 - a, 0], [r1 * 2 * PI / n * .95, len, .07]), { c: tc, l: L.CLAY, r: .4, ao: .75 + .25 * j / rows }); }
    }
    const [, top] = prof(1); k.lathe([[.38, top - .15], [.3, top + .1], [.12, top + .2], [.08, top + .5]], 0, 0, oC, 12).add(G.drill(.16, .75, 2), mat([0, top + .45, 0]), oB);
    // door
    k.push(mat([0, .4, r * 1.0]));
    k.box(1.5, 2.15, .4, [0, 1.0, -.08], 0, { ...oD, ao: .7 }).box(1.1, 1.95, .1, [0, .95, .15], 0, { c: o.door ?? 0xa5512f, l: L.WOOD }).ring(.75, .13, [0, 1.75, .1], 0, { ...oW, arc: PI }, 16, 6).box(.24, 2, .3, [-.78, .85, .08], 0, oW).box(.24, 2, .3, [.78, .85, .08], 0, oW);
    for (const yy of [.45, 1.5]) k.box(.95, .09, .05, [0, yy, .21], 0, oI); k.ring(.09, .02, [.34, .95, .25], 0, oB, 10, 5).box(1.7, .22, .9, [0, -.22, .35], 0, { c: 0x857d72, l: L.ROCK }).box(2.1, .2, 1, [0, -.38, .75], 0, { c: 0x756e64, l: L.ROCK });
    for (let i = 0; i < 6; i++) k.add(slab, mat([-1.0 + i * .4, 2.72 - .02 * i % 2, .75], [.45, 0, 0], [.39, .05, 1.35]), { c: i & 1 ? 0xe0d2ac : o.awn ?? 0xb8482e, l: L.CLOTH });
    k.rod([-1.05, 2.45, 1.32], [-1.05, -.4, 1.35], .045, oW).rod([1.05, 2.45, 1.32], [1.05, -.4, 1.35], .045, oW); lantern(1.05, 2.05, 1.5, .95); k.pop();
    // stove pipe, props
    const ca = o.pipe ?? 2.4; k.tube([[Math.cos(ca) * r * .95, 1.1, Math.sin(ca) * r * .95], [Math.cos(ca) * (r + .7), 1.3, Math.sin(ca) * (r + .7)], [Math.cos(ca) * (r + .95), 2.6, Math.sin(ca) * (r + .95)], [Math.cos(ca) * (r + .95), y0 + 1.6, Math.sin(ca) * (r + .95)]], .16, oC, 14, 8).cyl(.34, .2, .3, [Math.cos(ca) * (r + .95), y0 + 1.75, Math.sin(ca) * (r + .95)], 0, oI, 10);
    barrel(-r * .75, 0, r * .95); crate(r * .85, 0, r * .85, .75, .4); if (rand() > .4) crate(r * .85 + .1, .75, r * .85, .5, .9);
    collide(0, 0, r + .25, 0, h + rr); k.pop();
  }
  const roofs = [0x2c7a78, 0xa9502f, 0x3e5f8a, 0x8a6a2c, 0x5d7a3a, 0x7b4468], clays = [0xc79a70, 0xb5835d, 0xd0ac80, 0xa98668];
  [[-.6, 21], [-1.08, 19], [-2.08, 19.5], [-2.62, 21], [2.62, 21], [2.1, 20], [.62, 21.5], [1.06, 20]].forEach(([a, d], i) => {
    const x = Math.cos(a) * d, z = Math.sin(a) * d; house(x, z, Math.atan2(-x, -z), [3.3, 2.8, 3.0, 3.4, 3.1, 2.7, 3.2, 2.9][i], 2.8, { levels: i % 3 === 1 ? 2 : 1, roof: roofs[i % 6], clay: clays[i % 4], awn: [0xb8482e, 0x2f7d78, 0xc98a2b][i % 3], door: [0xa5512f, 0x2f6b66, 0x7d5a9a][i % 3], pipe: i & 1 ? 2.4 : .7 });
  });
  k = tk;
  [[2.5, 35], [2.8, 35.2], [3.5, 35.2], [3.8, 35], [2.62, 47], [2.92, 47.5], [3.37, 47.5], [3.67, 47]].forEach(([a, d], i) => {
    const x = Math.cos(a) * d, z = Math.sin(a) * d; house(x, z, Math.atan2(-x, -z), [2.7, 3, 2.9, 2.7, 3, 3.3, 3.2, 3][i], 2.6, { levels: i === 5 || i === 2 ? 2 : 1, roof: roofs[(i + 3) % 6], clay: clays[(i + 1) % 4], awn: [0x2f7d78, 0xc98a2b, 0xb8482e][i % 3], pipe: i & 1 ? .7 : 2.4 });
  });
  // retaining walls + stairs
  for (const [rad, y0, h] of [[29.9, 0, 2.6], [40.9, 2.6, 2.8]]) for (let a = PI - .95; a < PI + .95; a += .95 / rad) {
    const d = Math.abs(a - PI); if (d * rad < 2.3) continue; const f = 1 - smooth(.78, 1.05, d); if (f < .15) continue;
    for (let j = 0; j < 4; j++) k.add(G.rock((j * 7 + Math.round(a * 50)) % 5), mat([Math.cos(a + (j & 1) * .5 / rad) * rad, (y0 + (j + .5) / 4 * h) * f, Math.sin(a + (j & 1) * .5 / rad) * rad], [0, a * 9 + j, 0], [.52, .44, .55]), { c: [0x7b7368, 0x6a655e, 0x8a7d6b, 0x5f5c58][(j + Math.round(a * 31)) & 3], l: L.ROCK, ao: .75 + j * .06 });
    if (Math.round(a * rad / .95) % 3 === 0) k.rod([Math.cos(a) * (rad + .2), (y0 + h) * f, Math.sin(a) * (rad + .2)], [Math.cos(a) * (rad + .2), (y0 + h) * f + 1, Math.sin(a) * (rad + .2)], .06, oW, 6);
  }
  for (const [r0, yb, hh] of [[24.6, 0, 2.6], [35.6, 2.6, 2.8]]) {
    for (let i = 0; i < 12; i++) k.box(.5, .3, 3.8, [-(r0 + .22 + i * .45), yb + (i + .5) / 12 * hh - .02, 0], 0, { c: i & 1 ? 0x8b8172 : 0x7b7266, l: L.ROCK });
    for (const s of [-1, 1]) { k.rod([-r0, yb + 1, s * 2], [-r0 - 5.4, yb + hh + 1, s * 2], .06, oW); for (let i = 0; i < 4; i++) k.rod([-r0 - i * 1.8, yb + hh * i / 3 - .1, s * 2], [-r0 - i * 1.8, yb + hh * i / 3 + 1.1, s * 2], .08, oW); }
  }
  for (const [a, d] of [[2.66, 31.6], [3.0, 31.4], [3.28, 31.4], [3.62, 31.6], [2.78, 42.6], [3.5, 42.6]]) post(Math.cos(a) * d, Math.sin(a) * d, 2.8, -a);

  // ---------- plaza: the Great Lamp ----------
  k = vk;
  k.push(mat([0, 0, 0]));
  k.cyl(4.6, 4.9, .3, [0, .1, 0], 0, { c: 0x8a8174, l: L.ROCK }, 40).cyl(3.7, 3.9, .32, [0, .38, 0], 0, { c: 0x9a8e7c, l: L.ROCK }, 36).lathe([[2.5, .5], [2.3, .9], [1.5, 1.4], [1.35, 2.6], [1.6, 2.9], [1.2, 3.1]], 0, 0, { c: 0x7d766c, l: L.ROCK }, 28).ring(1.62, .16, [0, 2.9, 0], [PI / 2, 0, 0], oB, 32, 7).cyl(.6, .85, 3.6, [0, 4.8, 0], 0, oC, 16);
  for (let i = 0; i < 6; i++) { const a = i * PI / 3; k.tube([[Math.cos(a) * 1.5, 2.8, Math.sin(a) * 1.5], [Math.cos(a) * 1.15, 4.4, Math.sin(a) * 1.15], [Math.cos(a) * 1.2, 6, Math.sin(a) * 1.2], [Math.cos(a) * 2.1, 7.4, Math.sin(a) * 2.1], [Math.cos(a) * 1.9, 9.4, Math.sin(a) * 1.9], [Math.cos(a) * .5, 10.7, Math.sin(a) * .5]], .13, oB, 26, 7); k.add(G.drill(.36, 1.5, 3), mat([Math.cos(a) * 1.9, .95, Math.sin(a) * 1.9]), oB); }
  for (const [y, r] of [[4.2, .82], [5.2, .76], [6.3, .7]]) k.ring(r, .12, [0, y, 0], [PI / 2, 0, 0], oB, 24, 6);
  k.lathe([[.6, 6.5], [1.5, 6.9], [1.6, 7.1], [1.3, 7.15]], 0, 0, oB, 24).cyl(.5, .65, .35, [0, 10.7, 0], 0, oB, 16).add(G.drill(.42, 1.9, 4), mat([0, 10.85, 0]), oB);
  collide(0, 0, 4.0, 0, .6, false); collide(0, 0, 2.4, 0, 3); lamps.push({ p: [0, 8.6, 0], c: WARM, pow: 60, range: 34 }); glows.push({ p: [0, 8.7, 0], c: WARM, s: 9 });
  k.pop();
  for (let r = 6; r < 13; r += 1.05) for (let i = 0, n = Math.round(r * 5.2); i < n; i++) { if (rand() < .22) continue; const a = i / n * PI * 2 + r, q = r + R(-.25, .25), x = Math.cos(a) * q, z = Math.sin(a) * q; k.add(slab, mat([x, H(x, z) + .015, z], [0, -a + R(-.2, .2), 0], [R(.75, 1), .1, R(.8, 1.1)]), { c: [0x8f8472, 0x7f776a, 0x9b8d76][i % 3], l: L.ROCK, ao: .9 }); }
  for (let i = 0; i < 8; i++) { const a = i * PI / 4 + .39; post(Math.cos(a) * 13.6, Math.sin(a) * 13.6, 3.2, PI - a); }

  // market stalls
  [[.38, 0xb8482e], [-.4, 0x2f7d78], [2.75, 0xc98a2b], [-2.75, 0x7b4468]].forEach(([a, c], i) => {
    const x = Math.cos(a) * 11, z = Math.sin(a) * 11; k.push(mat([x, H(x, z), z], [0, Math.atan2(-x, -z), 0]));
    for (const X of [-1.5, 1.5]) for (const Z of [-.8, .8]) k.rod([X, 0, Z], [X, Z > 0 ? 2.3 : 2.7, Z], .06, oW, 6);
    k.box(3.2, .12, 1.2, [0, .95, .35], 0, oW).box(3.1, .8, .08, [0, .5, .85], 0, oD).box(3, .08, .5, [0, 1.6, -.7], 0, oW);
    for (let j = 0; j < 9; j++) { k.add(slab, mat([-1.6 + j * .4, 2.56, .1], [.22, 0, 0], [.4, .05, 2.35]), { c: j & 1 ? 0xe8dbb8 : c, l: L.CLOTH }); k.add(new THREE.CircleGeometry(.2, 8, PI, PI), mat([-1.6 + j * .4, 2.3, 1.25]), { c: j & 1 ? 0xe8dbb8 : c, l: L.CLOTH }).add(new THREE.CircleGeometry(.2, 8, PI, PI), mat([-1.6 + j * .4, 2.3, 1.24], [0, PI, 0]), { c: j & 1 ? 0xe8dbb8 : c, l: L.CLOTH }); }
    for (let j = 0; j < 14; j++) { const X = -1.35 + (j % 7) * .45, Z = .15 + (j / 7 | 0) * .4; if (i === 0) k.ball(.13, [X, 1.12, Z], 1, { c: [0xd86a3a, 0xe3b04b, 0x8fae4d][j % 3], l: L.CLAY, r: .3 }, 9); else if (i === 1) k.add(G.drill(.11, .42, 3), mat([X, 1.02, Z]), j & 1 ? oB : oI); else if (i === 2) k.cyl(.1, .12, .26, [X, 1.13, Z], 0, { c: [0x4d8f8a, 0xb5623d, 0xd2b27a][j % 3], l: L.CLAY, r: .2 }, 10); else mush(X, 1.0, Z, .3, [0xc26a8a, 0x6a8fc2][j & 1], false); }
    lantern(0, 2.1, .3, .8, WARM, 6); collide(-.8, .2, 1, 0, 1.4); collide(.8, .2, 1, 0, 1.4); k.pop();
  });

  // string lights + pennants between posts and tower
  for (let i = 0; i < 8; i++) {
    const a = i * PI / 4 + .39, A = V(Math.cos(a) * 13.6, 3.6, Math.sin(a) * 13.6), B = V(Math.cos(a) * 1.25, 6.4, Math.sin(a) * 1.25), pts = [];
    for (let j = 0; j <= 12; j++) { const t = j / 12, p = A.clone().lerp(B, t); p.y -= Math.sin(t * PI) * 1.15; pts.push([p.x, p.y, p.z]); }
    k.tube(pts, .018, oD, 14, 3);
    for (let j = 1; j < 12; j++) { const [x, y, z] = pts[j]; if (i & 1) { const c = [WARM, TEAL, [1, .35, .25]][j % 3]; k.ball(.075, [x, y - .1, z], 1, { c: new THREE.Color(...c).lerp(new THREE.Color(1, 1, 1), .2), e: 5 }, 7); glows.push({ p: [x, y - .1, z], c, s: .5 }); } else { const t = new THREE.BufferGeometry(); t.setAttribute('position', new THREE.Float32BufferAttribute([-.2, 0, 0, .2, 0, 0, 0, -.48, 0, .2, 0, 0, -.2, 0, 0, 0, -.48, 0], 3)); t.computeVertexNormals(); k.add(t, mat([x, y, z], [0, -a, 0]), { c: [0xb8482e, 0xe3b04b, 0x2f7d78][j % 3], l: L.CLOTH }); } }
    if (i & 1) lamps.push({ p: pts[6].map((v, j) => j === 1 ? v - .2 : v), c: [1, .6, .35], pow: 5, range: 11 });
  }

  // ---------- rails to the digging face ----------
  for (let x = 13; x < 61; x += .75) { const y = H(x, 0); k.box(.24, .1, 1.9, [x, y + .04, 0], 0, oD); }
  for (const s of [-.6, .6]) for (let x = 13; x < 60; x += 3) k.rod([x, H(x, s) + .14, s], [x + 3, H(x + 3, s) + .14, s], .05, oI, 6);
  const cart = (x, z, r) => { k.push(mat([x, H(x, z) + .1, z], [0, r, 0])); k.lathe([[.45, .35], [.75, 1.15], [.8, 1.15], [.8, 1.22], [.7, 1.2], [.42, .42], [.01, .42]], 0, [0, PI / 4, 0], oI, 4); for (const X of [-.4, .4]) for (const Z of [-.55, .55]) k.cyl(.2, .2, .09, [X, .2, Z], [PI / 2, 0, 0], oI, 14); for (let i = 0; i < 9; i++) k.add(G.rock(i % 4), mat([R(-.35, .35), 1.1 + R(0, .15), R(-.35, .35)], [i, i, 0], R(.15, .27)), i % 4 === 0 ? { c: 0x1fb8a6, e: .6 } : { c: 0x7a6a5a, l: L.ROCK }); collide(0, 0, .8, 0, 1.2); k.pop(); };
  cart(26, 0, PI / 2); cart(48, 3.4, .5); cart(44, -4, 1.1);
  for (const [x, z] of [[20, 3], [28, -3], [36, 3], [44, -3], [52, 4.4], [52, -4.4]]) post(x, z, 3, z > 0 ? PI / 2 : -PI / 2);

  // the gate: stone lining, timber frame, drill crest
  for (let j = 0; j < 7; j++) for (let i = 0; i <= 12; i++) { const a = i / 12 * PI, x = 57.4 + j * .95; k.add(G.rock((i + j) % 5), mat([x, Math.sin(a) * 4 + (i % 12 ? 1.4 : .3), Math.cos(a) * 3.5], [a, i + j, 0], [.75, .8, .8]), { c: [0x786c5f, 0x8a7a68, 0x655d55][(i + j * 2) % 3], l: L.ROCK, ao: .95 - j * .07 }); if (i < 2 || i > 10) k.add(G.rock(j % 5), mat([x, 1.3, Math.cos(a) * 3.55], [a, j, 0], [.75, .95, .8]), { c: 0x73685c, l: L.ROCK, ao: .8 - j * .05 }); }
  for (const s of [-1, 1]) { k.box(.7, 6.4, .7, [56.6, 3.1, s * 3.6], 0, oW).box(.95, .5, .95, [56.6, .3, s * 3.6], 0, oI).box(.85, .3, .85, [56.6, 5, s * 3.6], 0, oI); k.rod([56.6, 4.3, s * 3.5], [56.6, 6.1, s * 1.7], .16, oW); lantern(55.9, 4.2, s * 3.4, 1.7, WARM, 16); collide(56.6, s * 3.9, .8, 0, 6); }
  k.box(.8, .75, 8.8, [56.6, 6.3, 0], 0, oW).box(.3, 1.3, 3.6, [56.2, 7.3, 0], 0, { c: 0x2f6b66, l: L.METAL, m: .5 }).ring(.75, .1, [55.95, 7.35, 0], [0, PI / 2, 0], oB, 20, 6).add(G.drill(.5, 1.5, 3), mat([55.95, 6.7, 0]), oB);

  // ---------- the old boring machine, half buried ----------
  k = tk; k.push(mat([33, .6, -22], [0, .6, 0]));
  k.push(mat([0, 1.6, 0], [0, 0, 0])).push(mat([0, 0, 0], [PI / 2 + .12, 0, 0]));
  k.add(G.drill(3.3, 7.5, 3, .3, 32, 44), mat([0, 3.2, 0]), { c: 0x9a6a48, l: L.METAL, m: .6, r: .6 }).cyl(3.3, 3.1, 3.4, [0, 1.6, 0], 0, { c: 0x4f6663, l: L.METAL, m: .55, r: .6 }, 32).cyl(3.1, 2.6, 3, [0, -1.6, 0], 0, { c: 0x5b4a3e, l: L.METAL, m: .5, r: .7 }, 32);
  for (const y of [3.2, 1.6, 0, -3]) k.ring(3.22 - (y < 0 ? .5 : 0), .2, [0, y, 0], [PI / 2, 0, 0], oB, 40, 6); for (let i = 0; i < 16; i++) { const a = i * PI / 8; k.ball(.16, [Math.cos(a) * 3.25, 2.4, Math.sin(a) * 3.25], 1, oB, 7); }
  k.pop().pop(); collide(0, 0, 3.2, 0, 5); collide(0, 4.5, 2.8, 0, 4); collide(0, 8, 1.3, 0, 3);
  for (const [x, z] of [[4.3, 1], [-4.2, 3]]) { k.rod([x, -.6, z], [x * .7, 4.2, z], .13, oW); lantern(x * .72, 3.9, z + .3, 1.2, TEAL, 9); } k.pop();
  // drill racks & workshop kit in the yard
  for (const x of [-24, 24]) { k.push(mat([x, H(x, -37), -37], [0, x > 0 ? -.6 : .6, 0])); k.box(5, .25, .3, [0, 2.4, 0], 0, oW); for (const s of [-2.3, 2.3]) k.box(.3, 2.8, .4, [s, 1.3, 0], 0, oD); for (let i = 0; i < 4; i++) k.add(G.drill(.42, 1.8, 3), mat([-1.7 + i * 1.12, 2.2, .1], [PI, 0, 0]), i & 1 ? oB : oI); collide(-1.4, 0, .7); collide(1.4, 0, .7); lantern(0, 2.95, .3, 1.2); k.pop(); }
  for (const x of [-15, 0, 15]) { const z = x ? -45 : -48, y = H(x, z); k.cyl(4.2, 4.5, .3, [x, y, z], 0, { c: 0x5e6066, l: L.METAL, m: .5, r: .8 }, 32).ring(4.1, .1, [x, y + .16, z], [PI / 2, 0, 0], { c: 0xffa040, e: 1.6 }, 40, 5); for (const s of [-1, 1]) { k.push(mat([x + s * 5.6, y, z - 1])); for (const X of [-.5, .5]) for (const Z of [-.5, .5]) k.rod([X, 0, Z], [X * .6, 7.5, Z * .6], .09, oI, 5); for (let j = 0; j < 5; j++) k.rod([-.5, j * 1.5, .5], [.45, j * 1.5 + 1.5, .42], .05, oI, 4).rod([.5, j * 1.5, -.5], [-.45, j * 1.5 + 1.5, -.42], .05, oI, 4).box(1, .07, 1, [0, j * 1.5 + .1, 0], 0, oI); k.rod([0, 7.4, 0], [-s * 2.1, 7.9, 1.2], .1, oI); lantern(-s * 2.1, 7.4, 1.2, 1.8, WARM, 24); collide(0, 0, .8, 0, 7); k.pop(); } }

  // ---------- pond + mushroom garden ----------
  for (let i = 0; i < 46; i++) { const a = R(0, 6.28), d = R(5.8, 9), x = 30 + Math.cos(a) * d, z = 21 + Math.sin(a) * d; mush(x, H(x, z) - .05, z, R(.5, 1.7), [0x3ec9b4, 0xb06ad6, 0x4a90d9][i % 3], i % 3 < 2); }
  for (const [x, z, c] of [[24, 18, TEAL], [35.5, 24, VIOLET], [30, 28, TEAL], [35, 16, TEAL]]) { mush(x, H(x, z) - .1, z, 3.2, c === TEAL ? 0x3ec9b4 : 0xb06ad6, true); lamp(x, H(x, z) + 2.6, z, c, 8, 3.4); collide(x, z, .5, 0, 3); }
  for (let i = 0; i < 30; i++) { const a = i / 30 * 6.28; k.add(G.rock(i % 5), mat([30 + Math.cos(a) * 5.6, -.15, 21 + Math.sin(a) * 5.6], [0, i, 0], R(.35, .7)), { c: 0x6d6d70, l: L.ROCK }); }
  collide(30, 21, 4.8, 0, .3);

  // ---------- cave dressing ----------
  k = ck;
  const rock = [0x74655a, 0x5d5a5e, 0x866f5c];
  for (let i = 0; i < 80; i++) { const a = R(0, 6.28), d = R(49, 57), x = Math.cos(a) * d, z = Math.sin(a) * d; if (Math.abs(z) < 7 && x > 0 || Math.abs(x) < 23 && z < 0 || Math.abs(angDiff(a, PI)) < .95 && d < 54) continue; const s = R(.5, 2.6); k.add(G.rock(i % 6), mat([x, H(x, z) + s * .1, z], [R(-.3, .3), a * 5, 0], [s, s * R(.6, 1.1), s]), { c: rock[i % 3], l: L.ROCK, ao: .85 }); if (s > 1) cols.push({ x, z, r: s * .9, y0: 0, y1: s, solid: true }); }
  for (let i = 0; i < 90; i++) { const a = R(0, 6.28), y = R(17, 30), r = wallR(a, y) - .5, h = R(2.5, 8), w = h * R(.15, .26); k.add(G.cyl(1, .04, 1, 9), mat([Math.cos(a) * (r + .3), y - h * .22, Math.sin(a) * (r + .3)], [R(-.08, .08), a, R(-.08, .08)], [w, h, w]), { c: rock[i % 3], l: L.ROCK, ao: .8 }); }
  for (let i = 0; i < 26; i++) { // glowing crystal clusters
    const a = i / 26 * 6.28 + R(-.08, .08), low = i % 3 !== 0, y = low ? 0 : R(7, 16), r = low ? R(52, 55.5) : wallR(a, y) - .8, x = Math.cos(a) * r, z = Math.sin(a) * r, c = i % 2 ? TEAL : VIOLET; if (Math.abs(z) < 8 && x > 0 || (low && z < -30 && Math.abs(x) < 24)) continue;
    k.push(mat([x, y + (low ? H(x, z) : 0), z], [0, -a, low ? 0 : .9])); for (let j = 0; j < 8; j++) { const s = R(.25, .75) * (j ? 1 : 1.7); k.add(G.crystal(), mat([R(-.9, .9), s * .7, R(-.9, .9)], [R(-.5, .5), R(0, 6), R(-.5, .5)], [s * .5, s * 1.1, s * .5]), { c: i % 2 ? 0x1fb8a6 : 0x7a3fe0, e: .8, r: .1 }); } lamp(low ? -.8 : -1, 1.6, 0, c, 11, 4.5, 17); k.pop();
  }
  for (let i = 0; i < 60; i++) { const a = i / 60 * 6.28 + R(-.05, .05), h = R(2, 8), r = HOLE_R - R(-.3, .8), x = Math.cos(a) * r, z = Math.sin(a) * r; k.tube([[x, HOLE_Y + 1, z], [x * .96, HOLE_Y - h * .4, z * .96], [x * .97 + R(-.4, .4), HOLE_Y - h, z * .97]], .05, { c: 0x4d6b38, l: L.CLAY }, 5, 3); for (let j = 0; j < 7; j++) k.ball(R(.2, .5), [x * .965 + R(-.35, .35), HOLE_Y - h * j / 7, z * .965 + R(-.35, .35)], [1, .6, 1], { c: [0x5b7d3c, 0x46672f, 0x7a9446][j % 3], l: L.CLAY }, 5); }
  k.ring(HOLE_R - .2, .45, [0, HOLE_Y - .6, 0], [PI / 2, 0, 0], oI, 60, 7);

  // ---------- cave shell ----------
  const TH = 168, VS = 42, cp = [], cc = [], ci = [], cu = [], cs = [], ro = new THREE.Color(), bands = [0x6b5648, 0x59555c, 0x7d6552, 0x4e5560, 0x84695a].map(h => new THREE.Color(h));
  for (let j = 0; j <= VS + 5; j++) for (let i = 0; i <= TH; i++) {
    const th = i / TH * PI * 2, v = Math.min(1, j / VS), y = -1.5 + (HOLE_Y + 1.5) * Math.pow(v, 1.05) + Math.max(0, j - VS) * 2.4, r = j <= VS ? wallR(th, y) : HOLE_R + 1.2 + noise3(Math.cos(th) * 6, y * .4, Math.sin(th) * 6) * 1.5;
    cp.push(Math.cos(th) * r, y, Math.sin(th) * r); cu.push(th * 60 * .26, (y + (y > 14 ? (CAVE_R - r) * .8 : 0)) * .26); cs.push(L.ROCK, 0, 0, 150);
    const b = ((y * .42 + fbm(Math.cos(th) * 3, y * .1, Math.sin(th) * 3, 3) * 3) % 5 + 5) % 5; ro.copy(bands[b | 0]).lerp(bands[((b | 0) + 1) % 5], smooth(.6, 1, b % 1)).multiplyScalar(1.05); cc.push(ro.r, ro.g, ro.b, 1);
    if (j < VS + 5 && i < TH) { const a = j * (TH + 1) + i; if (j <= VS - 1 && Math.abs(angDiff(th + PI / TH, 0)) * 60 < 3.6 && y < 5) continue; ci.push(a, a + TH + 1, a + 1, a + 1, a + TH + 1, a + TH + 2); }
  }
  const cg = new THREE.BufferGeometry(); cg.setAttribute('position', new THREE.Float32BufferAttribute(cp, 3)); cg.setAttribute('uv', new THREE.Float32BufferAttribute(cu, 2)); cg.setAttribute('color', new THREE.Float32BufferAttribute(cc, 4)); cg.setAttribute('surf', new THREE.Uint8BufferAttribute(cs, 4)); cg.setIndex(ci); cg.computeVertexNormals();
  // cavity shading: hollows go dark, ridges stay bright
  { const n = cg.attributes.normal, c = cg.attributes.color, w = TH + 1; for (let j = 2; j < VS - 1; j++) for (let i = 0; i <= TH; i++) { const q = j * w + i, L1 = Math.hypot(cp[q * 3], cp[q * 3 + 2]); let s = 0; for (const [dj, di] of [[2, 0], [-2, 0], [0, 2], [0, -2]]) { const o = (j + dj) * w + ((i + di + TH) % TH); s += Math.hypot(cp[o * 3], cp[o * 3 + 2]); } c.setW(q, clamp(.8 + (s / 4 - L1) * .55, .3, 1)); } }

  // ---------- baking ----------
  const near = (() => { const cell = 8, m = new Map(); lamps.forEach(l => { const n = Math.ceil(l.range / cell); for (let a = -n; a <= n; a++) for (let b = -n; b <= n; b++) { const key = (Math.floor(l.p[0] / cell) + a) + ',' + (Math.floor(l.p[2] / cell) + b); (m.get(key) ?? m.set(key, []).get(key)).push(l); } }); return (x, z) => m.get(Math.floor(x / cell) + ',' + Math.floor(z / cell)) ?? []; })();
  lamps.forEach(l => { l.occ = cols.filter(c => Math.hypot(c.x - l.p[0], c.z - l.p[2]) < l.range + c.r && Math.hypot(c.x - l.p[0], c.z - l.p[2]) > c.r); });
  const blocked = (l, x, y, z, ox, oz) => { // segment vs. upright cylinders
    const lx = l.p[0] + ox, lz = l.p[2] + oz, dx = lx - x, dz = lz - z, dy = l.p[1] - y, A = dx * dx + dz * dz;
    for (const c of l.occ) { const ex = x - c.x, ez = z - c.z, B = ex * dx + ez * dz, C = ex * ex + ez * ez - c.r * c.r; if (C < .3) continue; const D = B * B - A * C; if (D <= 0) continue; const t = (-B - Math.sqrt(D)) / A, t2 = (-B + Math.sqrt(D)) / A; if (t2 < 0 || t > 1) continue; const ya = y + dy * Math.max(0, t), yb = y + dy * Math.min(1, t2); if (Math.min(ya, yb) < c.y1 && Math.max(ya, yb) > c.y0) return true; }
    return false;
  };
  const JIT = [[-.18, .1], [.2, .16], [.05, -.22]];
  const skyVis = (x, y, z) => { const r = Math.hypot(x, z), q = r / (20 + y * .3); return .2 + .8 / (1 + q * q * 1.25); };
  function light(x, y, z, nx, ny, nz, out, soft) {
    out[0] = out[1] = out[2] = 0;
    for (const l of near(x, z)) {
      const dx = l.p[0] - x, dy = l.p[1] - y, dz = l.p[2] - z, d2 = dx * dx + dy * dy + dz * dz; if (d2 > l.range * l.range) continue; const d = Math.sqrt(d2) + 1e-4, nl = (dx * nx + dy * ny + dz * nz) / d, wrap = Math.max(0, nl * .85 + .15); if (!wrap) continue;
      let vis = 1; if (soft) { vis = 0; for (const [a, b] of JIT) if (!blocked(l, x, y, z, a, b)) vis += 1 / 3; } else if (blocked(l, x, y, z, 0, 0)) vis = 0;
      const f = 1 - d2 / (l.range * l.range), e = l.pow * f * f / (d2 + 1.4) * wrap * (.07 + .93 * vis) * .62; out[0] += e * l.c[0]; out[1] += e * l.c[1]; out[2] += e * l.c[2];
    }
  }
  const enc = v => Math.min(255, Math.sqrt(v / 4) * 255), o = [0, 0, 0];
  function bakeGeo(g) {
    const p = g.attributes.position, n = g.attributes.normal, a = new Uint8Array(p.count * 4);
    for (let i = 0; i < p.count; i++) { const x = p.getX(i), y = p.getY(i), z = p.getZ(i), nx = n.getX(i), ny = n.getY(i), nz = n.getZ(i); light(x + nx * .06, y + ny * .06, z + nz * .06, nx, ny, nz, o); a[i * 4] = enc(o[0]); a[i * 4 + 1] = enc(o[1]); a[i * 4 + 2] = enc(o[2]); a[i * 4 + 3] = skyVis(x, y, z) * 255; }
    g.setAttribute('lamp', new THREE.BufferAttribute(a, 4, true)); return g;
  }
  const S = 640, lm = new Uint8Array(S * S * 4), hit = cols.filter(c => c.r > .15);
  for (let j = 0; j < S; j++) for (let i = 0; i < S; i++) {
    const x = ((i + .5) / S - .5) * MAP, z = ((j + .5) / S - .5) * MAP, r = Math.hypot(x, z), q = (j * S + i) * 4; if (r > 63) { lm[q + 3] = x > 0 ? 30 : 25; continue; }
    const y = H(x, z); light(x, y + .05, z, 0, 1, 0, o, true); let ao = 1; for (const c of hit) { const d = Math.hypot(c.x - x, c.z - z) - c.r; if (d < 1.5) ao *= .42 + .58 * smooth(-.4, 1.5, d); }
    lm[q] = enc(o[0]); lm[q + 1] = enc(o[1]); lm[q + 2] = enc(o[2]); lm[q + 3] = skyVis(x, y, z) * ao * 255;
  }
  const lt = new THREE.DataTexture(lm, S, S); lt.minFilter = lt.magFilter = THREE.LinearFilter; lt.needsUpdate = true; U.uLampMap.value = lt;

  const fine = [], sm = material('static'), add = (g, m, cast = true) => { const me = new THREE.Mesh(g, m); me.castShadow = cast; me.receiveShadow = true; me.matrixAutoUpdate = false; scene.add(me); return me; };
  for (const kk of kits) { const g = bakeGeo(kk.geometry()); for (const t of tiles(g, 22, 0, g.userData.coarse)) add(t, sm); for (const t of tiles(g, 14, g.userData.coarse)) { const m = add(t, sm, false); t.computeBoundingSphere(); fine.push(m); } }
  const shellM = material('static', { side: THREE.BackSide }); for (const g of tiles(bakeGeo(cg), 44)) add(g, shellM, false);

  // ground
  const q = .95, n = Math.ceil(63 / q), gp = [], gn = [], gu = [], gc = [], gs = [], gi = [], idx = new Map(), t = new THREE.Color(), ca = new THREE.Color(0x7a6048), cb = new THREE.Color(0x5b5148), cp2 = new THREE.Color(0x9a7f5e);
  for (let j = -n; j <= n; j++) for (let i = -n; i <= n; i++) {
    const x = i * q, z = j * q; if (Math.hypot(x, z) > 62.6 + (x > 0 && Math.abs(z) < 5 ? -.2 : 1)) continue; idx.set(i + ',' + j, gp.length / 3);
    const h = H(x, z), nx = H(x - .3, z) - H(x + .3, z), nz = H(x, z - .3) - H(x, z + .3), l = Math.hypot(nx, .6, nz); gp.push(x, h, z); gn.push(nx / l, .6 / l, nz / l); gu.push(x * .5, z * .5);
    const r = Math.hypot(x, z), path = Math.max(1 - smooth(1.2, 3.4, Math.abs(z)) * 1, 1 - smooth(1.5, 4, Math.abs(x)), 1 - smooth(1.6, 3.4, Math.abs(r - 15.4))) * (r < 56 ? 1 : 0); t.copy(ca).lerp(cb, clamp(fbm(x * .16, 7, z * .16, 3) + .5)).lerp(cp2, path * .65); gc.push(t.r, t.g, t.b, 1); gs.push(L.DIRT, 0, 0, 170);
  }
  for (let j = -n; j < n; j++) for (let i = -n; i < n; i++) { const a = idx.get(i + ',' + j), b = idx.get(i + 1 + ',' + j), c = idx.get(i + ',' + (j + 1)), d = idx.get(i + 1 + ',' + (j + 1)); if ([a, b, c, d].includes(undefined)) continue; gi.push(a, c, b, b, c, d); }
  const gg = new THREE.BufferGeometry(); gg.setAttribute('position', new THREE.Float32BufferAttribute(gp, 3)); gg.setAttribute('normal', new THREE.Float32BufferAttribute(gn, 3)); gg.setAttribute('uv', new THREE.Float32BufferAttribute(gu, 2)); gg.setAttribute('color', new THREE.Float32BufferAttribute(gc, 4)); gg.setAttribute('surf', new THREE.Uint8BufferAttribute(gs, 4)); gg.setIndex(gi);
  add(gg, material('ground'), false);

  // water
  const water = new THREE.Mesh(new THREE.CircleGeometry(5.7, 40).rotateX(-PI / 2), new THREE.ShaderMaterial({ transparent: true, uniforms: U, vertexShader: `varying vec3 w; void main(){ vec4 p = modelMatrix*vec4(position,1.); w = p.xyz; gl_Position = projectionMatrix*viewMatrix*p; }`, fragmentShader: `varying vec3 w; uniform float uTime, uLamp; uniform vec3 uSky; uniform sampler2D uLampMap;
    void main(){ vec3 V = normalize(cameraPosition - w); vec2 a = vec2(sin(w.x*3.+uTime)+sin(w.z*4.3-uTime*1.3+w.x), cos(w.z*3.4+uTime*.9)+sin(w.x*5.1+uTime*.7))*.035; vec3 n = normalize(vec3(a.x,1.,a.y)); float f = .06+.94*pow(1.-max(0.,dot(n,V)),4.);
    vec3 lm = texture2D(uLampMap, w.xz/${MAP.toFixed(1)}+.5+a*.03).rgb; lm *= lm*4.; vec3 c = vec3(.004,.05,.055)+uSky*.1 + f*(uSky*.6+lm*uLamp*1.3) + lm*uLamp*vec3(.02,.12,.12); gl_FragColor = vec4(c, .82+.18*f);
    #include <tonemapping_fragment>
    #include <colorspace_fragment>
    }` })); water.position.set(30, -.32, 21); scene.add(water);

  // Great Lamp core (brightens when the story ends) and the slow fan across the skylight
  const dyn = material('dynamic'), orb = new Kit(); orb.ball(1.25, [0, 0, 0], 1, { c: 0xffb25a, e: 2.2 }, 24); const core = new THREE.Mesh(orb.geometry(), dyn); core.position.set(0, 8.6, 0); scene.add(core);
  const fk = new Kit(); fk.cyl(1.1, 1.3, 1.6, [0, 0, 0], 0, oC, 20).add(G.drill(.9, 2.4, 3), mat([0, -.7, 0], [PI, 0, 0]), oB); for (let i = 0; i < 4; i++) { fk.push(mat([0, 0, 0], [0, i * PI / 2, 0])); fk.box(9, .14, 1.7, [6.2, 0, 0], [.35, 0, 0], oC).rod([.8, .1, 0], [11.4, .1, 0], .16, oI); fk.pop(); }
  const fan = new THREE.Mesh(fk.geometry(), dyn); fan.position.y = HOLE_Y + .6; fan.castShadow = true; scene.add(fan);
  const halo = glowPoints(glows); scene.add(halo);

  // sky seen through the opening
  const sky = new THREE.Mesh(new THREE.SphereGeometry(180, 32, 16), new THREE.ShaderMaterial({ side: THREE.BackSide, depthWrite: false, uniforms: { top: { value: new THREE.Color() }, hor: { value: new THREE.Color() }, sun: { value: V(0, 1, 0) }, sc: { value: new THREE.Color() }, night: { value: 0 } }, vertexShader: `varying vec3 d; void main(){ d = position; gl_Position = projectionMatrix*modelViewMatrix*vec4(position,1.); }`,
    fragmentShader: `varying vec3 d; uniform vec3 top,hor,sun,sc; uniform float night; float h(vec3 p){ return fract(sin(dot(p,vec3(12.98,78.2,37.7)))*43758.5); }
    void main(){ vec3 n = normalize(d); vec3 c = mix(hor,top,smoothstep(.45,1.,n.y)); float s = max(0.,dot(n,sun)); c += sc*(smoothstep(.9985,.9992,s)*6.+pow(s,40.)*.5); vec3 q = floor(n*140.); c += night*step(.994,h(q))*smoothstep(.5,.1,length(fract(n*140.)-.5))*1.6; gl_FragColor = vec4(c,1.);
    #include <tonemapping_fragment>
    #include <colorspace_fragment>
    }` })); sky.frustumCulled = false; sky.renderOrder = -1; scene.add(sky);
  // shaft of light + drifting dust
  const beam = new THREE.Mesh(new THREE.CylinderGeometry(HOLE_R - .5, HOLE_R + 1, 36, 48, 1, true), new THREE.ShaderMaterial({ transparent: true, depthWrite: false, side: THREE.DoubleSide, blending: THREE.AdditiveBlending, uniforms: { col: { value: new THREE.Color() }, shear: { value: new THREE.Vector2() }, uTime: U.uTime }, vertexShader: `uniform vec2 shear; varying vec3 w, n; varying float h; void main(){ h = position.y/36.+.5; vec3 p = position; float d = 18.-p.y; p.xz -= shear*d; p.y += 16.5; w = p; n = normal; gl_Position = projectionMatrix*viewMatrix*vec4(p,1.); }`,
    fragmentShader: `uniform vec3 col; uniform float uTime; varying vec3 w, n; varying float h; void main(){ vec3 V = normalize(cameraPosition - w); float f = abs(dot(normalize(vec3(n.x,0.,n.z)), normalize(vec3(V.x,0.001,V.z)))); float a = atan(n.z,n.x); float s = .65+.2*sin(a*17.+uTime*.05)+.15*sin(a*41.-uTime*.08); gl_FragColor = vec4(col*f*f*s*smoothstep(0.,.25,h)*(.35+.65*h),1.); }` })); beam.frustumCulled = false; beam.renderOrder = 4; scene.add(beam);
  const dp = new Float32Array(500 * 3).map((_, i) => i % 3 === 1 ? R(0, 30) : R(-26, 26)), dg = new THREE.BufferGeometry(); dg.setAttribute('position', new THREE.BufferAttribute(dp, 3));
  const dust = new THREE.Points(dg, new THREE.ShaderMaterial({ transparent: true, depthWrite: false, blending: THREE.AdditiveBlending, uniforms: { uTime: U.uTime, col: { value: new THREE.Color() } }, vertexShader: `uniform float uTime; varying float a; void main(){ vec3 p = position; p.y = mod(p.y - uTime*.12, 30.); p.x += sin(uTime*.2+p.z)*1.2; p.z += cos(uTime*.17+p.x)*1.2; vec4 m = viewMatrix*vec4(p,1.); a = smoothstep(.5,2.,-m.z)*(.5+.5*sin(uTime+p.x*9.)); gl_Position = projectionMatrix*m; gl_PointSize = clamp(26./-m.z,1.,5.); }`, fragmentShader: `uniform vec3 col; varying float a; void main(){ gl_FragColor = vec4(col*a*(1.-2.*length(gl_PointCoord-.5)),1.); }` })); dust.frustumCulled = false; scene.add(dust);

  return { scene, fine, cols: cols.filter(c => c.solid), lamps, fan, core, halo, sky, beam, dust, dyn };
}

// Sun, moon, sky colours, fog and lamp strength for a time of day (0..24).
const KEY = [
  // hour, light colour, strength, sky fill, bounce, lamps, fog, top, horizon
  [0, 0x8fb0ff, 1.5, 0x1c2b52, 0x0a0d18, 1.0, 0x080b16, 0x050a1e, 0x0f1a3a],
  [5, 0x8fb0ff, .8, 0x24305a, 0x0d101c, 1.0, 0x0d1020, 0x141c40, 0x3a2f4c],
  [6.5, 0xffa060, 2.6, 0x59506a, 0x2a1f20, .85, 0x2a2229, 0x3c5a96, 0xf09a62],
  [9, 0xffe0b0, 6.2, 0x7d97b4, 0x4b3c30, .5, 0x4a4844, 0x3f7fce, 0xb8d6ea],
  [13, 0xfff2d8, 7.4, 0x90abc4, 0x584838, .42, 0x57544e, 0x3a80d8, 0xc4e0f0],
  [16.5, 0xffd598, 6, 0x88909f, 0x553e2c, .5, 0x524636, 0x4680c4, 0xe8d2a8],
  [18.6, 0xff8a48, 2.8, 0x5e4a62, 0x331f1c, .85, 0x2c2028, 0x34427e, 0xf07a4a],
  [20, 0x8fb0ff, .5, 0x26305c, 0x0f101c, 1.0, 0x0e1020, 0x101a40, 0x40304e],
  [24, 0x8fb0ff, 1.5, 0x1c2b52, 0x0a0d18, 1.0, 0x080b16, 0x050a1e, 0x0f1a3a]];
const _a = new THREE.Color(), _b = new THREE.Color();
export function setTime(h, w, sun, fog) {
  let i = 0; while (KEY[i + 1][0] < h) i++; const A = KEY[i], B = KEY[i + 1], t = (h - A[0]) / (B[0] - A[0]), col = (j, c) => c.copy(_a.set(A[j])).lerp(_b.set(B[j]), t), day = h > 5.6 && h < 19.4;
  col(1, sun.color); const edge = Math.min(1, Math.abs(h - 5.6) * 3, Math.abs(h - 19.4) * 3); sun.intensity = lerp(A[2], B[2], t) * edge;
  const a = day ? (h - 5.6) / 13.8 : ((h + 24 - 19.4) % 24) / 10.2, x = lerp(-.62, .62, a), d = V(x, 1, day ? .22 : -.18).normalize();
  U.uSunD.value.copy(d); const tx = -d.x / d.y * HOLE_Y, tz = -d.z / d.y * HOLE_Y; sun.target.position.set(tx, 0, tz); sun.position.set(tx, 0, tz).addScaledVector(d, 60); sun.target.updateMatrixWorld();
  col(3, U.uSky.value).multiplyScalar(day ? lerp(1.5, 3.1, edge) : 1.9); col(4, U.uBounce.value).multiplyScalar(day ? lerp(1.5, 3, edge) : 2); U.uLamp.value = lerp(A[5], B[5], t); U.uGlow.value = .35 + .65 * U.uLamp.value; U.uFloor.value.setRGB(.03, .03, .04).multiplyScalar(day ? 1.5 : 1.25); col(6, fog.color); fog.density = .0075;
  const s = w.sky.material.uniforms; col(7, s.top.value); col(8, s.hor.value); s.sun.value.copy(d); s.sc.value.copy(sun.color); s.night.value = 1 - smooth(5, 7, h) + smooth(18.5, 20.5, h);
  w.beam.material.uniforms.shear.value.set(d.x / d.y, d.z / d.y); w.beam.material.uniforms.col.value.copy(sun.color).multiplyScalar(sun.intensity * .03); w.dust.material.uniforms.col.value.copy(sun.color).multiplyScalar(.05 + sun.intensity * .05);
}
