import * as THREE from 'three';
import { rng, clamp, lerp } from './util.js';

// ---- procedural texture array: RG = normal, B = height/tint, A = roughness ----
const N = 256;
function tileNoise(seed, freq, oct = 4) {
  const r = rng(seed), out = new Float32Array(N * N); let amp = .5;
  for (let o = 0; o < oct; o++, freq *= 2, amp *= .5) {
    const g = new Float32Array(freq * freq).map(() => r());
    for (let y = 0; y < N; y++) for (let x = 0; x < N; x++) {
      const fx = x / N * freq, fy = y / N * freq, X = fx | 0, Y = fy | 0; let u = fx - X, v = fy - Y; u = u * u * (3 - 2 * u); v = v * v * (3 - 2 * v);
      const X1 = (X + 1) % freq, Y1 = (Y + 1) % freq;
      out[y * N + x] += amp * lerp(lerp(g[Y * freq + X], g[Y * freq + X1], u), lerp(g[Y1 * freq + X], g[Y1 * freq + X1], u), v);
    }
  }
  return out;
}
export function detailArray() {
  const data = new Uint8Array(N * N * 4 * 8), a = tileNoise(1, 4, 6), b = tileNoise(2, 8, 5), c = tileNoise(3, 32, 3), wood = new Float32Array(N * N), r = rng(5);
  const ridge = a.map(v => 1 - Math.abs(v * 2 - .98) * 2.2);
  const plankTone = Array.from({ length: 32 }, () => r());
  const H = [
    i => ridge[i] * .55 + b[i] * .35 + c[i] * .15,                                   // rock
    i => b[i] * .5 + c[i] * .55,                                                      // dirt
    (i, x, y) => { const p = x >> 5, e = x & 31, g = Math.sin((x + a[(y * N + x)] * 60) * 1.3) * .08; return (e < 2 ? .12 : .55 + plankTone[p] * .16 + g + c[((y >> 3) * N + x)] * .2); },
    (i, x, y) => { const px = x & 127, py = y & 127, seam = px < 2 || py < 2; let h = .62 + (b[i] - .5) * .1; for (const [u, v] of [[12, 12], [116, 12], [12, 116], [116, 116], [64, 12], [64, 116]]) { const d = Math.hypot(px - u, py - v); if (d < 5) h = .62 + .35 * Math.sqrt(1 - d * d / 25); } return seam ? .3 : h; },
    i => .45 + a[i] * .25 + c[i] * .14,                                               // clay
    (i, x, y) => .45 + .1 * Math.sin(x * Math.PI / 4) * Math.sin(y * Math.PI / 4) + b[i] * .12,
    (i, x, y) => { const row = y >> 6, px = (x + (row & 1) * 32) & 63, py = y & 63; return (px < 3 ? .2 : .4) + py / 63 * .25 + c[i] * .15; },
    i => .5 + (b[i] - .5) * .06,
  ];
  const str = [5, 3.2, 3.5, 2.6, 2, 2, 3.5, .6], rough = [.88, .95, .72, .42, .9, .95, .62, .4];
  for (let l = 0; l < 8; l++) {
    const h = new Float32Array(N * N); for (let y = 0; y < N; y++) for (let x = 0; x < N; x++) h[y * N + x] = H[l](y * N + x, x, y);
    for (let y = 0; y < N; y++) for (let x = 0; x < N; x++) {
      const i = y * N + x, dx = (h[y * N + (x + 1) % N] - h[y * N + (x + N - 1) % N]) * str[l], dy = (h[((y + 1) % N) * N + x] - h[((y + N - 1) % N) * N + x]) * str[l], k = (l * N * N + i) * 4, q = 1 / Math.hypot(dx, dy, 1);
      data[k] = 127.5 - dx * q * 127; data[k + 1] = 127.5 - dy * q * 127; data[k + 2] = clamp(h[i]) * 255; data[k + 3] = clamp(rough[l] + (b[i] - .5) * .5) * 255;
    }
  }
  const t = new THREE.DataArrayTexture(data, N, N, 8);
  t.wrapS = t.wrapT = THREE.RepeatWrapping; t.minFilter = THREE.LinearMipmapLinearFilter; t.magFilter = THREE.LinearFilter; t.generateMipmaps = true; t.anisotropy = 4; t.needsUpdate = true; return t;
}

export const MAP = 136; // metres covered by the ground light map
export const U = {
  uDetail: { value: null }, uLampMap: { value: null }, uLamp: { value: 1 }, uGlow: { value: 1 },
  uSky: { value: new THREE.Color() }, uBounce: { value: new THREE.Color() }, uTime: { value: 0 }, uSunD: { value: new THREE.Vector3(0, 1, 0) }, uFloor: { value: new THREE.Color(.02, .021, .03) },
};
// kind: 'static' (lamp light baked per vertex), 'ground' (baked light map), 'dynamic' (samples the map as it moves)
export function material(kind, extra = {}) {
  const m = new THREE.MeshStandardMaterial({ vertexColors: true, roughness: 1, metalness: 0, ...extra });
  const D = kind === 'static' ? '#define STATIC_LAMP\n' : kind === 'ground' ? '#define GROUND_LAMP\n' : '';
  m.customProgramCacheKey = () => 'ember' + kind;
  m.onBeforeCompile = s => {
    Object.assign(s.uniforms, U);
    s.vertexShader = D + `attribute vec4 surf; varying vec3 vUvl; varying vec3 vSurf; varying vec4 vLampL; varying vec3 vWN; varying vec2 vMapUv; varying vec3 vWP;
      uniform sampler2D uLampMap;
      #ifdef STATIC_LAMP
      attribute vec4 lamp;
      #endif
      ` + s.vertexShader.replace('#include <fog_vertex>', `#include <fog_vertex>
      vUvl = vec3(uv, surf.x); vSurf = surf.yzw / vec3(255., 25., 255.);
      vec4 wp4 = modelMatrix * vec4(transformed, 1.);
      vWN = normalize((vec4(transformedNormal, 0.) * viewMatrix).xyz);
      vWP = wp4.xyz; vMapUv = wp4.xz / ${MAP.toFixed(1)} + .5;
      #ifdef STATIC_LAMP
        vLampL = vec4(lamp.rgb * lamp.rgb * 4., lamp.a);
      #elif !defined(GROUND_LAMP)
        vec4 c0 = texture2D(uLampMap, vMapUv);
        float e = 1.6 / ${MAP.toFixed(1)};
        const vec3 W = vec3(.4);
        float gx = dot(texture2D(uLampMap, vMapUv + vec2(e, 0.)).rgb - texture2D(uLampMap, vMapUv - vec2(e, 0.)).rgb, W);
        float gz = dot(texture2D(uLampMap, vMapUv + vec2(0., e)).rgb - texture2D(uLampMap, vMapUv - vec2(0., e)).rgb, W);
        vec3 ld = normalize(vec3(gx, .12, gz) + 1e-4);
        vLampL = vec4(c0.rgb * c0.rgb * 4. * (.35 + 1.1 * max(0., dot(vWN, ld) * .6 + .4)), c0.a);
      #endif`);
    s.fragmentShader = D + `precision highp sampler2DArray; uniform sampler2DArray uDetail; uniform sampler2D uLampMap; uniform float uLamp, uGlow; uniform vec3 uSky, uBounce, uFloor, uSunD; varying vec3 vWP;
      varying vec3 vUvl; varying vec3 vSurf; varying vec4 vLampL; varying vec3 vWN; varying vec2 vMapUv;
      ` + s.fragmentShader
        .replace('#include <color_fragment>', `#include <color_fragment>
          vec4 dt = texture(uDetail, vUvl); diffuseColor.rgb *= .45 + dt.b * 1.1;
          float aoV = vColor.a; vec3 baseCol = vColor.rgb;`)
        .replace('#include <roughnessmap_fragment>', `float roughnessFactor = clamp(dt.a * (.4 + vSurf.z * 1.2), .12, 1.);`)
        .replace('#include <metalnessmap_fragment>', `float metalnessFactor = vSurf.x;`)
        .replace('#include <normal_fragment_maps>', `{
          vec3 q0 = dFdx(-vViewPosition), q1 = dFdy(-vViewPosition); vec2 s0 = dFdx(vUvl.xy), s1 = dFdy(vUvl.xy);
          vec3 p1 = cross(q1, normal), p0 = cross(normal, q0); vec3 T = p1 * s0.x + p0 * s1.x, B = p1 * s0.y + p0 * s1.y;
          float dd = max(dot(T, T), dot(B, B)); float sc = dd == 0. ? 0. : inversesqrt(dd); vec2 nn = dt.rg * 2. - 1.;
          normal = normalize(T * sc * nn.x + B * sc * nn.y + normal); }`)
        .replace('#include <emissivemap_fragment>', `if (vSurf.y > .001) { float fc = abs(dot(normalize(vViewPosition), normal)); totalEmissiveRadiance += baseCol * vSurf.y * uGlow * (.35 + .9 * fc * fc) * (.6 + dt.b * .8); }`)
        // Sun and moon only reach what they can see through the opening in the cave roof.
        .replace('#include <lights_fragment_begin>', THREE.ShaderChunk.lights_fragment_begin.replace('getDirectionalLightInfo( directionalLight, directLight );', `getDirectionalLightInfo( directionalLight, directLight );
          { vec2 hp = vWP.xz + uSunD.xz / uSunD.y * max(0., 34. - vWP.y); directLight.color *= 1. - smoothstep(11.9, 13.1, length(hp) + sin(atan(hp.y, hp.x) * 23.) * .25); directLight.visible = directLight.visible && directLight.color.r > .001; }`))
        .replace('#include <lights_fragment_end>', `
          #ifdef GROUND_LAMP
            vec4 lm = texture2D(uLampMap, vMapUv); vec4 L4 = vec4(lm.rgb * lm.rgb * 4., lm.a);
          #else
            vec4 L4 = vLampL;
          #endif
          vec3 wn = normalize((vec4(normal, 0.) * viewMatrix).xyz); float up = wn.y * .5 + .5;
          float relief = clamp(1. + dot(wn - vWN, vec3(.35, .8, .35)) * .9, .35, 1.7);
          vec3 lampE = L4.rgb * uLamp * relief;
          vec3 skyE = mix(uBounce, uSky, up) * L4.a + uFloor;
          irradiance += (lampE * (.55 + .45 * aoV) + skyE * aoV) * PI;
          vec3 rw = (vec4(reflect(-geometryViewDir, normal), 0.) * viewMatrix).xyz;
          radiance += (mix(uBounce * .6, uSky * 1.6, smoothstep(-.3, .7, rw.y)) * L4.a + lampE * (.5 + .8 * smoothstep(.1, .8, 1. - abs(rw.y - .15))) + uFloor) * aoV;
          #include <lights_fragment_end>`);
  };
  return m;
}
// Additive halos around lamps: one draw call for all of them.
export function glowPoints(list) {
  const g = new THREE.BufferGeometry();
  g.setAttribute('position', new THREE.Float32BufferAttribute(list.flatMap(l => l.p), 3));
  g.setAttribute('gc', new THREE.Float32BufferAttribute(list.flatMap(l => l.c), 3));
  g.setAttribute('gs', new THREE.Float32BufferAttribute(list.map(l => l.s), 1));
  const m = new THREE.ShaderMaterial({
    uniforms: { ...U, uScale: { value: 900 } }, transparent: true, depthWrite: false, blending: THREE.AdditiveBlending,
    vertexShader: `attribute vec3 gc; attribute float gs; varying vec3 vC; uniform float uScale, uGlow, uTime;
      void main(){ vec4 mv = modelViewMatrix * vec4(position,1.); mv.z += .25; gl_Position = projectionMatrix * mv; gl_PointSize = min(512., gs * uScale / -mv.z);
      vC = gc * uGlow * (.92 + .08 * sin(uTime * 9. + position.x * 7. + position.z * 3.)) * smoothstep(.4, 2.5, -mv.z); }`,
    fragmentShader: `varying vec3 vC; void main(){ float d = length(gl_PointCoord - .5) * 2.; float a = max(0., 1. - d); gl_FragColor = vec4(vC * (a*a*a*.55 + pow(a, 9.) * .8), 1.);
      #include <colorspace_fragment>
      }`,
  });
  const p = new THREE.Points(g, m); p.frustumCulled = false; p.renderOrder = 5; return p;
}
