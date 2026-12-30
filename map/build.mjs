// Builds the map page into the app: npm install && npm run build
import { build } from 'esbuild'
import { cpSync, mkdirSync, rmSync } from 'node:fs'

const out = '../app/src/main/assets/map', from = 'node_modules/'
rmSync(out, { recursive: true, force: true })
mkdirSync(out, { recursive: true })
await build({ entryPoints: { map: 'main.js' }, outdir: out, bundle: true, minify: true, format: 'esm', target: 'chrome109', legalComments: 'none' })
await build({ entryPoints: { data: 'data.js' }, outdir: out, bundle: true, minify: true, format: 'esm', target: 'chrome109', legalComments: 'none', define: { 'import.meta.url': '"https://x/"' } })
await build({ entryPoints: { worker: from + 'maplibre-gl/dist/maplibre-gl-worker.mjs' }, outdir: out, bundle: true, minify: true, format: 'esm', target: 'chrome109', legalComments: 'none' })
await build({ entryPoints: { map: from + 'maplibre-gl/dist/maplibre-gl.css' }, outdir: out, minify: true, loader: { '.svg': 'dataurl' } })
cpSync('index.html', out + '/index.html')
cpSync('icons', out + '/icons', { recursive: true })
cpSync(from + '@openmeteo/file-format-wasm/dist/om_file_format.wasm', out + '/om.wasm')
