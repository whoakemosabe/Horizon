// Reads the weather model files that Open-Meteo publishes, only the part around the view.
import { LruBlockCache, OmDataType, OmHttpBackend } from '@openmeteo/file-reader'

const ROOT = 'https://openmeteo.s3.amazonaws.com/data_spatial/'
const RAD = Math.PI / 180

// Denmark's 2 km model covers Iceland and north-west Europe. NOAA's 13 km model covers the world.
const cone = (() => {
  const R = 6371229, n = Math.sin(55.5 * RAD), F = Math.cos(55.5 * RAD) * Math.tan(Math.PI / 4 + 55.5 * RAD / 2) ** n / n
  const rho = (lat) => R * F / Math.tan(Math.PI / 4 + lat * RAD / 2) ** n, r0 = rho(55.5)
  return (lon, lat) => { const r = rho(lat), a = n * (lon + 8) * RAD; return [r * Math.sin(a), r0 - r * Math.cos(a)] }
})()
const corner = cone(-25.421997, 39.670998)
const MODELS = {
  near: {
    id: 'dmi_harmonie_arome_europe', nx: 1906, ny: 1606, polar: true,
    wind: ['wind_speed_10m', 'wind_direction_10m'],
    cell: (lon, lat) => { const [x, y] = cone(lon, lat); return [(x - corner[0]) / 2000, (y - corner[1]) / 2000] },
  },
  world: {
    id: 'ncep_gfs013', nx: 3072, ny: 1536,
    wind: ['wind_u_component_10m', 'wind_v_component_10m'],
    cell: (lon, lat) => [(lon + 180) / .1171875, (lat + 89.912125) / (179.82425 / 1535)],
  },
}

export const HOUR = 3600
const clamp = (v, a, b) => Math.min(b, Math.max(a, v))
/** mm in an hour to 0..1, on the scale radar uses, so both layers get the same colors. */
export const level = (mm) => mm < .03 ? 0 : clamp((23 + 16 * Math.log10(mm) + 10) / 70, 0, 1)

/** The model that fits a view, and the cells to read for it. */
export function windowFor(west, south, east, north, zoom) {
  for (const key of zoom >= 3.6 ? ['near', 'world'] : ['world']) {
    const m = MODELS[key]
    let x0 = 1e9, y0 = 1e9, x1 = -1e9, y1 = -1e9
    for (let i = 0; i <= 8; i++) for (let j = 0; j <= 8; j++) {
      const [x, y] = m.cell(west + (east - west) * i / 8, clamp(south + (north - south) * j / 8, -85, 85))
      x0 = Math.min(x0, x); x1 = Math.max(x1, x); y0 = Math.min(y0, y); y1 = Math.max(y1, y)
    }
    const all = (x1 - x0) * (y1 - y0)
    x0 = Math.max(0, Math.floor(x0)); y0 = Math.max(0, Math.floor(y0)); x1 = Math.min(m.nx, Math.ceil(x1)); y1 = Math.min(m.ny, Math.ceil(y1))
    if (x1 - x0 < 4 || y1 - y0 < 4) continue
    // Mostly outside the near model: the world model shows more.
    if (key === 'near' && (x1 - x0) * (y1 - y0) < all * .55) continue
    // Cells much smaller than a pixel are averaged.
    const step = Math.max(1, Math.round(Math.sqrt((x1 - x0) * (y1 - y0) / 330000)))
    const w = Math.floor((x1 - x0) / step), h = Math.floor((y1 - y0) / step)
    return {
      model: m, x0, y0, w, h, step, box: [west, south, east, north],
      /** Position in the window, 0..1. */
      at: (lon, lat) => { const [x, y] = m.cell(lon, lat); return [((x - x0 + .5) / step) / w, ((y - y0 + .5) / step) / h] },
    }
  }
}

const runs = new Map()
function run(model) {
  const old = runs.get(model.id)
  if (old && Date.now() - old.at < 20 * 60000) return old.run
  const job = (async () => {
    const j = await (await fetch(ROOT + model.id + '/latest.json', { cache: 'no-cache' })).json()
    const r = j.reference_time
    return {
      folder: `${ROOT}${model.id}/${r.slice(0, 10).replaceAll('-', '/')}/${r.slice(11, 16).replace(':', '')}Z/`,
      first: Date.parse(r) / 1000, last: Date.parse(j.valid_times.at(-1).replace('Z', ':00Z')) / 1000,
    }
  })()
  runs.set(model.id, { at: Date.now(), run: job })
  job.catch(() => runs.delete(model.id))
  return job
}

const files = new Map()
async function open(model, hour) {
  const r = await run(model)
  const t = new Date(clamp(hour, r.first, r.last) * 1000).toISOString()
  const url = `${r.folder}${t.slice(0, 13)}00.om`
  if (!files.has(url)) {
    const f = new OmHttpBackend({ url }).asCachedReader(new LruBlockCache(16384, 96))
    files.set(url, f)
    f.catch(() => files.delete(url))
    if (files.size > 60) files.delete(files.keys().next().value)
  }
  return files.get(url)
}

async function read(win, hour, name) {
  const f = await (await open(win.model, hour)).getChildByName(name)
  if (!f) throw new Error('no ' + name)
  return f.read({
    type: OmDataType.FloatArray,
    ranges: [{ start: win.y0, end: win.y0 + win.h * win.step }, { start: win.x0, end: win.x0 + win.w * win.step }],
  })
}

function shrink(a, win, step) {
  if (step === 1) return a
  const wide = win.w * win.step, w = Math.floor(wide / step), h = Math.floor(win.h * win.step / step), out = new Float32Array(w * h)
  for (let y = 0; y < h; y++) for (let x = 0; x < w; x++) {
    let s = 0
    for (let j = 0; j < step; j++) for (let i = 0; i < step; i++) s += a[(y * step + j) * wide + x * step + i]
    out[y * w + x] = s / step / step
  }
  return out
}

/** Rain and snow of one hour: how strong, and which part of it is snow. */
export async function rain(win, hour) {
  const [all, snow] = (await Promise.all([read(win, hour, 'precipitation'), read(win, hour, 'snowfall_water_equivalent')])).map((a) => shrink(a, win, win.step))
  const px = new Uint8Array(win.w * win.h * 2)
  for (let i = 0; i < all.length; i++) {
    const mm = all[i] || 0
    px[i * 2] = level(mm) * 255
    px[i * 2 + 1] = mm > .02 ? clamp(snow[i] / mm, 0, 1) * 255 : 0
  }
  // Dry cells take the kind of their wet neighbour, so the edge of snow is not drawn as rain.
  for (let pass = 0; pass < 3; pass++) {
    const was = px.slice()
    for (let y = 1; y < win.h - 1; y++) for (let x = 1; x < win.w - 1; x++) {
      const i = (y * win.w + x) * 2
      if (was[i] || was[i + 1]) continue
      px[i + 1] = Math.max(was[i - 1], was[i + 3], was[i + 1 - win.w * 2], was[i + 1 + win.w * 2])
    }
  }
  return { px, mm: all, snow }
}

/** Wind of one hour, as speed to the east and to the north in m/s. */
export async function wind(win, hour) {
  const step = win.model.polar ? Math.max(3, win.step) : 1
  const [a, b] = await Promise.all(win.model.wind.map((v) => read(win, hour, v)))
  const wide = win.w * win.step, w = Math.floor(wide / step), h = Math.floor(win.h * win.step / step)
  const u = new Float32Array(w * h), v = new Float32Array(w * h)
  for (let y = 0; y < h; y++) for (let x = 0; x < w; x++) {
    const i = (y * step + (step >> 1)) * wide + x * step + (step >> 1), o = y * w + x
    if (win.model.polar) { u[o] = -a[i] * Math.sin(b[i] * RAD); v[o] = -a[i] * Math.cos(b[i] * RAD) } else { u[o] = a[i]; v[o] = b[i] }
  }
  return { u, v, w, h }
}
