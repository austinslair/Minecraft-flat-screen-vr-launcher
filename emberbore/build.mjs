// npm install && npm run build  ->  one self-contained index.html
import { build } from 'esbuild'; import { readFileSync, writeFileSync } from 'node:fs'; import { fileURLToPath } from 'node:url';
const at = p => fileURLToPath(new URL(p, import.meta.url));
const r = await build({ entryPoints: [at('src/main.js')], bundle: true, minify: true, format: 'esm', target: 'es2022', write: false, legalComments: 'inline' });
const js = r.outputFiles[0].text.replace(/<\/script/g, '<\\/script'); writeFileSync(at('index.html'), readFileSync(at('src/page.html'), 'utf8').replace('/*GAME*/', () => js)); console.log('index.html', (js.length / 1024 | 0) + ' KB');
