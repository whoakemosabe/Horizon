// Which weather model fits a view, and the hours of it. Reading and unpacking happens in data.js, on its own thread.
import { recall, remember, tries } from './keep.js'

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
    id: 'dmi_harmonie_arome_europe', nx: 1906, ny: 1606, tail: 66000,
    cell: (lon, lat) => { const [x, y] = cone(lon, lat); return [(x - corner[0]) / 2000, (y - corner[1]) / 2000] },
  },
  world: {
    id: 'ncep_gfs013', nx: 3072, ny: 1536, tail: 112000,
    cell: (lon, lat) => [(lon + 180) / .1171875, (lat + 89.912125) / (179.82425 / 1535)],
  },
}

export const HOUR = 3600
const clamp = (v, a, b) => Math.min(b, Math.max(a, v))
/** The strength in the pictures of data.js, 0..255, back to mm in an hour. */
export const mm = (c) => c < 1 ? 0 : 10 ** ((c / 255 * 70 - 33) / 16)

/** A part of a model: [w] x [h] cells of [step] model cells each, starting at x0, y0. */
export function area({ key, x0, y0, w, h, step, box }) {
  const m = MODELS[key]
  return {
    key, x0, y0, w, h, step, box, name: [key, x0, y0, w, h, step].join(),
    /** Position in the area, 0..1. */
    at: (lon, lat) => { const [x, y] = m.cell(lon, lat); return [((x - x0 + .5) / step) / w, ((y - y0 + .5) / step) / h] },
  }
}

export function areaFor(west, south, east, north, zoom) {
  for (const key of zoom >= 3.6 ? ['near', 'world'] : ['world']) {
    const m = MODELS[key]
    let x0 = 1e9, y0 = 1e9, x1 = -1e9, y1 = -1e9
    for (let i = 0; i <= 8; i++) for (let j = 0; j <= 8; j++) {
      const [x, y] = m.cell(west + (east - west) * i / 8, clamp(south + (north - south) * j / 8, -85, 85))
      x0 = Math.min(x0, x); x1 = Math.max(x1, x); y0 = Math.min(y0, y); y1 = Math.max(y1, y)
    }
    const all = (x1 - x0) * (y1 - y0)
    // The files are made of blocks of 32 x 32 cells, so part of a block costs as much as all of it.
    x0 = Math.max(0, Math.floor(x0 / 32) * 32); y0 = Math.max(0, Math.floor(y0 / 32) * 32)
    x1 = Math.min(m.nx, Math.ceil(x1 / 32) * 32); y1 = Math.min(m.ny, Math.ceil(y1 / 32) * 32)
    if (x1 - x0 < 4 || y1 - y0 < 4) continue
    // Mostly outside the near model: the world model shows more.
    if (key === 'near' && (x1 - x0) * (y1 - y0) < all * .55) continue
    // Cells much smaller than a pixel are averaged.
    const step = Math.max(1, Math.round(Math.sqrt((x1 - x0) * (y1 - y0) / 330000)))
    return area({ key, x0, y0, w: Math.floor((x1 - x0) / step), h: Math.floor((y1 - y0) / step), step, box: [west, south, east, north] })
  }
}

// ---------- the newest run of a model ----------

const runs = {}
export function run(key) {
  const old = runs[key]
  if (old && Date.now() - old.at < 20 * 60000) return old.run
  const load = async () => {
    const j = await (await tries(ROOT + MODELS[key].id + '/latest.json', { cache: 'no-cache' })).json(), r = j.reference_time
    const v = {
      folder: `${ROOT}${MODELS[key].id}/${r.slice(0, 10).replaceAll('-', '/')}/${r.slice(11, 16).replace(':', '')}Z/`,
      first: Date.parse(r) / 1000, last: Date.parse(j.valid_times.at(-1).replace('Z', ':00Z')) / 1000,
    }
    remember('run ' + key, v)
    return v
  }
  // A run from the last 45 minutes is used as it is. An older one is used when there is no connection.
  const job = recall('run ' + key).then((k) => k && Date.now() - k.t < 45 * 60000 ? k.v : load().catch((e) => { if (k) return k.v; throw e }))
  runs[key] = { at: Date.now(), run: job }
  job.catch(() => delete runs[key])
  return job
}

// ---------- hours ----------

let thread, helper, count = 0
const open = new Map()
export async function startThread() {
  const [code, wasm] = await Promise.all([fetch('data.js').then((r) => r.text()), fetch('om.wasm').then((r) => r.arrayBuffer())])
  const make = () => new Worker(URL.createObjectURL(new Blob([code], { type: 'text/javascript' })), { type: 'module' })
  thread = make()
  // Finding the movement takes a while, so it has its own thread and never holds up the loading.
  helper = make()
  thread.onmessage = helper.onmessage = ({ data }) => {
    const o = open.get(data.id)
    open.delete(data.id)
    data.error ? o.no(new Error(data.error)) : o.yes(data.value)
  }
  thread.postMessage({ wasm }, [wasm])
}

/** Where the rain of one hour goes in the next. Checked for the near model only, so only there. */
export async function movement(a, t, A, B) {
  if (a.key !== 'near') return null
  const r = await run(a.key), key = ['flow', a.name, r.folder, t].join(' '), old = await recall(key)
  if (old) return old.v
  const value = await new Promise((yes, no) => {
    open.set(++count, { yes, no })
    // Showers here never travel more than about 120 km in an hour.
    helper.postMessage({ id: count, kind: 'flow', A: A.px, B: B.px, w: a.w, h: a.h, far: 60 / a.step })
  })
  remember(key, value)
  return value
}

/** 'rain' or 'wind' of one hour. [soon]: it is needed now, so speed matters more than data. */
export async function hour(kind, a, t, soon) {
  const r = await run(a.key), at = clamp(t, r.first, r.last)
  const key = [kind, a.name, r.folder, at].join(' ')
  const old = await recall(key)
  if (old) return old.v
  const url = `${r.folder}${new Date(at * 1000).toISOString().slice(0, 13)}00.om`
  const value = await new Promise((yes, no) => {
    open.set(++count, { yes, no })
    const { x0, y0, w, h, step } = a
    thread.postMessage({ id: count, kind, url, soon, tail: MODELS[a.key].tail, polar: a.key === 'near', a: { x0, y0, w, h, step } })
  })
  remember(key, value)
  return value
}
