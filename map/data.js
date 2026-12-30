// Reads the weather model files that Open-Meteo publishes, on its own thread so the map never waits for it.
import { OmDataType, OmFileReader } from '@openmeteo/file-reader'
import { flow } from './flow.js'

const RAD = Math.PI / 180
const clamp = (v, a, b) => Math.min(b, Math.max(a, v))
const net = self.fetch.bind(self)
let wasm

// The reader fetches its own code from a file. Here the page hands it over instead.
self.fetch = (url, o) => String(url).endsWith('.wasm') ? Promise.resolve(new Response(wasm)) : net(url, o)

// The same files under three names. A browser opens six connections for each name, and a forecast is many small pieces.
const NAMES = ['https://openmeteo.s3.amazonaws.com/', 'https://openmeteo.s3.us-west-2.amazonaws.com/', 'https://s3.us-west-2.amazonaws.com/openmeteo/']
let turn = 0

async function bytes(url, range) {
  for (let i = 1; ; i++) try {
    const r = await net(url.replace(NAMES[0], NAMES[turn++ % 3]), { headers: { Range: range }, signal: AbortSignal.timeout(i * 6000) })
    if (r.status !== 206) throw new Error(r.status + ' ' + url)
    return r
  } catch (e) { if (i === 4) throw e; await new Promise((f) => setTimeout(f, 400 * i)) }
}

/** The list of contents is at the end of a file, so one request for the end replaces about thirty small ones. */
class File {
  constructor(url, tail) { this.url = url; this.tail = tail }
  async load() {
    const r = await bytes(this.url, 'bytes=-' + this.tail)
    this.size = +r.headers.get('content-range').split('/')[1]
    this.end = new Uint8Array(await r.arrayBuffer())
    this.from = this.size - this.end.length
    return this
  }
  async count() { return this.size }
  async getBytes(at, size) {
    if (at >= this.from) return this.end.subarray(at - this.from, at - this.from + size)
    return new Uint8Array(await (await bytes(this.url, `bytes=${at}-${at + size - 1}`)).arrayBuffer())
  }
  async close() {}
}
const files = new Map()
function open(url, tail) {
  if (!files.has(url)) {
    const f = new File(url, tail).load().then((b) => OmFileReader.create(b))
    files.set(url, f)
    f.catch(() => files.delete(url))
    if (files.size > 60) files.delete(files.keys().next().value)
  }
  return files.get(url)
}

async function read({ url, tail, a, soon, kind }, name) {
  const f = await (await open(url, tail)).getChildByName(name)
  if (!f) throw new Error('no ' + name)
  return f.read({
    type: OmDataType.FloatArray,
    ranges: [{ start: a.y0, end: a.y0 + a.h * a.step }, { start: a.x0, end: a.x0 + a.w * a.step }],
    // Pieces that lie close together come in one request, also when that brings some bytes we don't need.
    // Rain is small, so it always comes whole. Wind is large: only when it is needed now.
    ioSizeMerge: soon || kind === 'rain' ? 40000n : 9000n, ioSizeMax: 400000n,
  })
}

function shrink(d, { w, h, step }) {
  if (step === 1) return d
  const wide = w * step, out = new Float32Array(w * h)
  for (let y = 0; y < h; y++) for (let x = 0; x < w; x++) {
    let s = 0
    for (let j = 0; j < step; j++) for (let i = 0; i < step; i++) s += d[(y * step + j) * wide + x * step + i]
    out[y * w + x] = s / step / step
  }
  return out
}

// Rain and snow: how strong, on the scale radar uses (10 dBZ below zero to 60), and which part of it is snow.
async function rain(q) {
  const { w, h } = q.a
  const [all, snow] = (await Promise.all([read(q, 'precipitation'), read(q, 'snowfall_water_equivalent')])).map((d) => shrink(d, q.a))
  const px = new Uint8Array(w * h * 2)
  for (let i = 0; i < all.length; i++) {
    const mm = all[i]
    if (!(mm > .02)) continue
    px[i * 2] = mm < .03 ? 0 : clamp((33 + 16 * Math.log10(mm)) / 70, 0, 1) * 255
    px[i * 2 + 1] = clamp(snow[i] / mm, 0, 1) * 255
  }
  // Dry cells take the kind of their wet neighbour, so the edge of snow is not drawn as rain.
  for (let pass = 0; pass < 3; pass++) {
    const was = px.slice()
    for (let y = 1; y < h - 1; y++) for (let x = 1; x < w - 1; x++) {
      const i = (y * w + x) * 2
      if (was[i] || was[i + 1]) continue
      px[i + 1] = Math.max(was[i - 1], was[i + 3], was[i + 1 - w * 2], was[i + 1 + w * 2])
    }
  }
  return { px }
}

/** Speed to the east and to the north in m/s. */
async function wind(q) {
  const { a, polar } = q, step = polar ? Math.max(3, a.step) : 1
  const [p, d] = await Promise.all((polar ? ['wind_speed_10m', 'wind_direction_10m'] : ['wind_u_component_10m', 'wind_v_component_10m']).map((n) => read(q, n)))
  const wide = a.w * a.step, w = Math.floor(wide / step), h = Math.floor(a.h * a.step / step)
  const u = new Float32Array(w * h), v = new Float32Array(w * h)
  for (let y = 0; y < h; y++) for (let x = 0; x < w; x++) {
    const i = (y * step + (step >> 1)) * wide + x * step + (step >> 1), o = y * w + x
    if (polar) { u[o] = -p[i] * Math.sin(d[i] * RAD); v[o] = -p[i] * Math.cos(d[i] * RAD) } else { u[o] = p[i]; v[o] = d[i] }
  }
  return { u, v, w, h }
}

/** Temperature and cloud, for the towns when the weather service does not answer. */
async function air(q) {
  const { a, polar } = q, step = polar ? Math.max(3, a.step) : 1
  const [t, c] = await Promise.all(['temperature_2m', 'cloud_cover'].map((n) => read(q, n)))
  const wide = a.w * a.step, w = Math.floor(wide / step), h = Math.floor(a.h * a.step / step)
  const u = new Float32Array(w * h), v = new Float32Array(w * h)
  for (let y = 0; y < h; y++) for (let x = 0; x < w; x++) {
    const i = (y * step + (step >> 1)) * wide + x * step + (step >> 1)
    u[y * w + x] = t[i]; v[y * w + x] = c[i]
  }
  return { u, v, w, h }
}

/** Cloud cover, 0..255. Clouds are soft, so every second cell is plenty. */
async function cloud(q) {
  const { a } = q, step = Math.max(q.polar ? 2 : 1, a.step), d = await read(q, 'cloud_cover')
  const wide = a.w * a.step, w = Math.floor(wide / step), h = Math.floor(a.h * a.step / step), px = new Uint8Array(w * h * 2)
  for (let y = 0; y < h; y++) for (let x = 0; x < w; x++) {
    let s = 0
    for (let j = 0; j < step; j++) for (let i = 0; i < step; i++) s += d[(y * step + j) * wide + x * step + i]
    px[(y * w + x) * 2] = s / step / step * 2.55
  }
  return { px, w, h }
}

self.onmessage = async ({ data: q }) => {
  if (q.wasm) { wasm = q.wasm; return }
  if (q.kind === 'flow') {
    const value = flow(q.A, q.B, q.w, q.h, q.far)
    self.postMessage({ id: q.id, value }, [value.uv.buffer])
    return
  }
  try {
    const value = await ({ rain, wind, air, cloud })[q.kind](q)
    self.postMessage({ id: q.id, value }, Object.values(value).filter((x) => x.buffer).map((x) => x.buffer))
  } catch (e) { self.postMessage({ id: q.id, error: String(e?.message ?? e) }) }
}
