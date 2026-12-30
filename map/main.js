// The rain and wind map. The app draws all controls and calls H; this page answers through App.
import { Map as Chart, addProtocol, setWorkerUrl } from 'maplibre-gl'
import { style } from './style.js'
import { HOUR, area, areaFor, hour, mm, movement, run, startThread } from './forecast.js'
import { kept as keep, recall, remember, tidyBase, tidyData, tries } from './keep.js'
import { CLOUDY, Field, RAINY } from './field.js'
import { Streaks } from './streaks.js'
import { Towns } from './towns.js'

const tell = (what, data = {}) => globalThis.App?.post(JSON.stringify({ what, ...data }))
const RADAR = 'https://tilecache.rainviewer.com'
let map, field, cover, streaks, towns, pin, still = false
let spot = [0, 0], point = [0, 0]
let time = Date.now() / 1000, showRain = true, showWind = true, showCloud = false, warnings = []
let frames = [], use = false, now = time

// ---------- the map under the weather ----------

const MAP = 'https://tiles.openfreemap.org'
addProtocol('keep', async (request) => {
  const url = request.url.replace('keep://', 'https://'), list = request.type === 'json'
  const r = await keep(url, { renew: list })
  return { data: list ? await r.json() : r.status === 200 ? await r.arrayBuffer() : new ArrayBuffer(0) }
})

// ---------- radar ----------

// RainViewer allows 100 pictures a minute, so requests wait for their turn and pictures are kept.
const kept = new Map(), sent = []
addProtocol('radar', async (request, stop) => {
  const url = request.url.replace('radar://', 'https://')
  if (!kept.has(url)) {
    for (;;) {
      const t = performance.now()
      while (sent.length && t - sent[0] > 60000) sent.shift()
      if (sent.length < 90) break
      await new Promise((r) => setTimeout(r, 400))
      if (stop.signal.aborted) throw new DOMException('', 'AbortError')
    }
    sent.push(performance.now())
    const r = await keep(url)
    if (!r.ok) throw new Error('radar ' + r.status)
    kept.set(url, await r.arrayBuffer())
    if (kept.size > 260) kept.delete(kept.keys().next().value)
  }
  return { data: kept.get(url).slice(0) }
})

const spotTile = (z) => {
  const n = 2 ** z, x = (spot[0] + 180) / 360 * n, r = spot[1] * Math.PI / 180
  return [x, (1 - Math.log(Math.tan(r) + 1 / Math.cos(r)) / Math.PI) / 2 * n]
}
async function pixels(url) {
  const c = new OffscreenCanvas(256, 256), p = c.getContext('2d', { willReadFrequently: true })
  p.drawImage(await createImageBitmap(await (await fetch(url)).blob()), 0, 0)
  return p.getImageData(0, 0, 256, 256).data
}

const SCALE = 5
/** Whether a radar reaches this place. That does not change, so it is asked once. */
async function reached() {
  const key = 'reach ' + spot.map((v) => v.toFixed(1)), old = await recall(key)
  if (old && Date.now() - old.t < 5 * 86400000) return old.v
  const [x, y] = spotTile(SCALE), fx = Math.floor(x), fy = Math.floor(y)
  const p = await pixels(`${RADAR}/v2/coverage/0/256/${SCALE}/${fx}/${fy}/0/0_0.png`)
  const v = p[(Math.floor((y - fy) * 256) * 256 + Math.floor((x - fx) * 256)) * 4 + 3] < 90
  remember(key, v)
  return v
}
async function radarList() {
  const old = await recall('radar')
  if (old && Date.now() - old.t < 6 * 60000) return old.v
  const j = await (await tries('https://api.rainviewer.com/public/weather-maps.json', { cache: 'no-cache' })).json()
  // Every second picture: 20 minutes apart is smooth enough and halves the data.
  const list = j.radar.past.slice(-13).filter((_, i, a) => (a.length - 1 - i) % 2 === 0)
  const v = list.map((f) => ({ time: f.time, id: 'r' + f.time, plain: j.host + f.path, url: `${j.host.replace('https', 'radar')}${f.path}/512/{z}/{x}/{y}/2/1_1.png` }))
  remember('radar', v)
  return v
}
/** The model is wet all around but the radar shows nothing at all: that station is probably off. */
async function silent() {
  const t = Date.now() / 1000
  await until(() => pair('rain', rainAt(t)), () => need('rain', rainAt(t)[0]))
  if (wetAround() < .15) return false
  const [x, y] = spotTile(SCALE), p = await pixels(`${frames.at(-1).plain}/256/${SCALE}/${Math.floor(x)}/${Math.floor(y)}/2/1_1.png`)
  for (let i = 3; i < p.length; i += 4) if (p[i] > 60) return false
  return true
}
async function startRadar(ask, reach) {
  let list, covered
  try { [list, covered] = await Promise.all([ask, reach]) } catch (e) {
    console.warn(e)
    tell('radar', { times: [], covered: false, off: false, failed: true })
    // No connection now. Try again later.
    setTimeout(() => startRadar(radarList(), reached()), 8000)
    return
  }
  frames = list; now = frames.at(-1).time; use = covered
  if (covered) {
    map.addSource('blind', { type: 'raster', tiles: [`${RADAR.replace('https', 'radar')}/v2/coverage/0/512/{z}/{x}/{y}/0/0_0.png`], tileSize: 512, maxzoom: 7 })
    map.addLayer({ id: 'blind', type: 'raster', source: 'blind', paint: { 'raster-opacity': 0, 'raster-opacity-transition': { duration: 0 }, 'raster-fade-duration': 0 } }, 'field')
    addFrame(frames.at(-1))
  }
  tell('radar', { times: frames.map((f) => f.time), covered, off: false })
  draw()
  if (!covered) return
  setTimeout(() => frames.toReversed().forEach((f, i) => setTimeout(() => { addFrame(f); draw() }, i * 200)), 1500)
  if (await silent()) {
    use = false
    tell('radar', { times: frames.map((f) => f.time), covered, off: true })
    draw()
  }
}

function addFrame(f) {
  if (map.getSource(f.id)) return
  map.addSource(f.id, { type: 'raster', tiles: [f.url], tileSize: 512, maxzoom: 7 })
  map.addLayer({ id: f.id, type: 'raster', source: f.id, paint: { 'raster-opacity': 0, 'raster-opacity-transition': { duration: 0 }, 'raster-fade-duration': 0 } }, 'field')
}

// ---------- forecast ----------

let win, store = new Map(), queue = [], busy = 0
const hourOf = (t) => Math.floor(t / HOUR) * HOUR
const get = (kind, hour) => store.get(kind + hour)?.data

function need(kind, hour, first = false) {
  const key = kind + hour
  if (!win || store.has(key)) return
  if (queue.some((q) => q.key === key)) { if (first) queue.sort((a, b) => (b.key === key) - (a.key === key)); return }
  queue[first ? 'unshift' : 'push']({ key, kind, hour, win, first: first && !still })
  pump()
}
let failed = 0, again
function pump() {
  while (busy < 8 && queue.length) {
    const q = queue.shift()
    if (q.win !== win || store.has(q.key)) continue
    busy++
    const slot = {}
    store.set(q.key, slot)
    hour(q.kind, q.win, q.hour, q.first).then((data) => {
      failed = 0
      if (q.win === win) { slot.data = data; if (q.kind === 'rain') link(q.hour); draw() }
    }, (e) => {
      console.warn(e)
      if (q.win === win) store.delete(q.key)
      if (++failed >= 2) tell('problem')
      clearTimeout(again)
      again = setTimeout(draw, 5000)
    }).finally(() => { busy--; pump(); state() })
  }
}
/** Finds the movement to the hours next to a new one. */
const moves = new WeakMap()
function link(h) {
  if (still) return
  for (const t of [h, h - HOUR]) {
    const A = get('rain', t), B = get('rain', t + HOUR)
    if (!A || !B || moves.has(A)) continue
    moves.set(A, null)
    movement(win, t, A, B).then((f) => { if (f) { moves.set(A, f); map.triggerRepaint(); draw() } }, () => {})
  }
}
let loading
function state() {
  buffer()
  const l = busy > 0 && !ready()
  if (l !== loading) tell('loading', { on: loading = l })
}
const WIND = 3 // the wind changes slowly, so every third hour is enough
// Rain at 14:00 is what fell from 13:00 to 14:00, so it belongs to 13:30.
const rainAt = (t) => { const h = hourOf(t + HOUR / 2); return [h, h + HOUR, (t + HOUR / 2 - h) / HOUR] }
const windAt = (t) => { const s = WIND * HOUR, h = Math.floor(t / s) * s; return [h, h + s, (t - h) / s] }
const radarNow = () => use && frames.length && time <= now
const ready = () => {
  const [a, b] = windAt(time), [c, d] = rainAt(time)
  return (!showWind || (get('wind', a) && get('wind', b))) && (!showCloud || (get('cloud', a) && get('cloud', b))) && (radarNow() || !showRain || (get('rain', c) && get('rain', d)))
}

/** What must be covered: the view without the part behind the controls. */
const HIDDEN = 190
function view() {
  const b = map.getBounds(), south = still ? b.getSouth() : map.unproject([0, innerHeight - HIDDEN]).lat
  return { west: b.getWest(), east: b.getEast(), north: b.getNorth(), south }
}
const holds = (a, v) => v.west >= a.box[0] && v.east <= a.box[2] && v.south >= a.box[1] && v.north <= a.box[3]
function look() {
  const v = view(), w = v.east - v.west, h = v.north - v.south
  const inside = win && holds(win, v)
  // Zoomed in a lot, the averaged cells are too rough: read them again.
  if (inside && (win.step === 1 || (win.box[2] - win.box[0]) < w * 4)) return
  const next = areaFor(v.west - w * .16, v.south - h * .06, v.east + w * .16, v.north + h * .06, map.getZoom())
  if (next) take(next)
}
function take(next) {
  win = next; store = new Map(); queue = []
  const { key, x0, y0, w, h, step, box } = next
  if (map.getZoom() < 6.5) remember('area', { key, x0, y0, w, h, step, box })
  draw()
}

function ask() {
  if (towns?.alone) { const [a, b] = windAt(time); need('air', b); need('air', a) }
  const [a, b] = windAt(time), [c, d] = rainAt(time)
  if (showCloud) { need('cloud', b, true); need('cloud', a, true) }
  if (showWind) { need('wind', b, true); need('wind', a, true) }
  if (showRain && !radarNow()) { need('rain', d, true); need('rain', c, true) }
}
/** Weather at a town out of the model files. */
function townFromModel(lon, lat) {
  const p = win && pair('air', windAt(time)), r = win && pair('rain', rainAt(time))
  if (!p) { if (win) ask(); return null }
  const [x, y] = win.at(lon, lat)
  if (!(x >= 0 && y >= 0 && x < 1 && y < 1)) return null
  const [a, b, k] = p, i = Math.floor(y * a.h) * a.w + Math.floor(x * a.w), mix = (n) => a[n][i] * (1 - k) + b[n][i] * k
  const j = (Math.floor(y * win.h) * win.w + Math.floor(x * win.w)) * 2, fall = r ? mm(r[0].px[j]) * (1 - r[2]) + mm(r[1].px[j]) * r[2] : 0
  const cloud = mix('v'), white = r && r[0].px[j + 1] > 128
  const code = fall > .15 ? (white ? (fall > 2 ? 75 : 73) : fall < .4 ? 51 : fall > 4 ? 65 : 61) : cloud < 25 ? 0 : cloud < 75 ? 2 : 3
  // The height of the sun, good to a degree or so.
  const d = time / 86400 + 2440587.5 - 2451545, tilt = -23.44 * Math.cos((d + 11) * 2 * Math.PI / 365.24 + .017) * Math.PI / 180, turn = ((time % 86400) / 240 - 180 + lon) * Math.PI / 180, f = lat * Math.PI / 180
  return { temp: mix('u'), code, day: Math.sin(f) * Math.sin(tilt) + Math.cos(f) * Math.cos(tilt) * Math.cos(turn) > -.015 }
}
/** Reads ahead, when the slider is used. In the order that playing needs it. */
function ahead(until) {
  const [c] = rainAt(Math.max(time, now)), [a] = windAt(time)
  goal = until
  if (queue.length) queue = queue.filter((q) => q.first)
  for (let h = Math.min(a, c); h <= until + WIND * HOUR; h += HOUR) {
    if (showRain && h >= c && h <= until + HOUR) need('rain', h)
    if ((h - a) % (WIND * HOUR)) continue
    if (showWind) need('wind', h)
    if (showCloud) need('cloud', h)
  }
  buffer()
}
let goal = 0, buffered
/** Tells the app up to when everything is here, so that playing can slow down before it gets there. */
function buffer() {
  if (!goal || !win) return
  const t = Math.max(time, now)
  let until
  if (showRain) {
    let h = rainAt(t)[0]
    until = get('rain', h) ? t : 0
    while (until && get('rain', h + HOUR)) { h += HOUR; until = h - HOUR / 2 }
  } else {
    const kind = showWind ? 'wind' : 'cloud', s = WIND * HOUR
    let h = windAt(t)[0]
    until = !showWind && !showCloud ? goal : get(kind, h) ? t : 0
    while (until && until < goal && get(kind, h + s)) until = h += s
  }
  if (until >= goal - 60) until = goal + 86400
  if (until !== buffered) tell('buffer', { until: buffered = until })
}

// ---------- drawing ----------

/** The two loaded hours around t; when one is missing, the other one alone. */
function pair(kind, [a, b, k]) {
  const A = get(kind, a), B = get(kind, b)
  return A && B ? [A, B, k] : A ? [A, A, 0] : B ? [B, B, 0] : null
}

let drawn
function draw() {
  if (!field || !win) return
  ask()
  const radar = radarNow()
  let i = 0
  while (i < frames.length - 1 && frames[i + 1].time <= time) i++
  const f = frames[i + 1] ? Math.min(1, Math.max(0, ((time - frames[i].time) / (frames[i + 1].time - frames[i].time) - .3) / .4)) : 0
  frames.forEach((r, n) => {
    if (!map.getLayer(r.id)) return
    const o = !radar || !showRain ? 0 : n === i ? .9 * (1 - f) : n === i + 1 ? .9 * f : 0
    if (r.now !== o) map.setPaintProperty(r.id, 'raster-opacity', r.now = o)
  })
  if (map.getLayer('blind')) {
    const o = radar && showRain ? .22 : 0
    if (o !== drawn) map.setPaintProperty('blind', 'raster-opacity', drawn = o)
  }
  const rainy = pair('rain', rainAt(time)), windy = pair('wind', windAt(time))
  if (rainy) field.show(win, ...rainy, rainy[0] !== rainy[1] ? moves.get(rainy[0]) : null)
  field.alpha = !radar && showRain && rainy ? 1 : 0
  const cloudy = showCloud && pair('cloud', windAt(time))
  if (cloudy) cover.show(win, ...cloudy)
  cover.alpha = cloudy ? 1 : 0
  drawWarnings()
  if (windy) streaks?.show(win, ...windy)
  towns?.show(time)
  map.triggerRepaint()
  report(rainy, windy)
  state()
}

const COLOR = ['match', ['get', 'level'], 1, '#ffd23f', 2, '#ff8a1f', '#ff4545']
let warned
/** Official warnings that hold at the chosen time, as colored areas. */
function drawWarnings() {
  const on = warnings.filter((w) => w.from <= time && time < w.until), key = on.map((w) => w.id).join()
  if (key === warned) return
  warned = key
  const data = { type: 'FeatureCollection', features: on.map((w) => ({ type: 'Feature', properties: { level: w.level }, geometry: { type: 'Polygon', coordinates: [w.ring] } })) }
  if (map.getSource('warn')) return map.getSource('warn').setData(data)
  map.addSource('warn', { type: 'geojson', data })
  map.addLayer({ id: 'warn', type: 'fill', source: 'warn', paint: { 'fill-color': COLOR, 'fill-opacity': .10 } }, 'cover')
  map.addLayer({ id: 'warn line', type: 'line', source: 'warn', layout: { 'line-join': 'round' }, paint: { 'line-color': COLOR, 'line-opacity': .85, 'line-width': 1.6 } })
}

let said = ''
function report(rainy, windy) {
  const [x, y] = win.at(...point)
  const o = {}
  if (x >= 0 && y >= 0 && x < 1 && y < 1) {
    if (rainy && !radarNow()) {
      const i = (Math.floor(y * win.h) * win.w + Math.floor(x * win.w)) * 2, k = rainy[2]
      const a = mm(rainy[0].px[i]) * (1 - k), b = mm(rainy[1].px[i]) * k
      o.mm = a + b
      o.snow = (a * rainy[0].px[i + 1] + b * rainy[1].px[i + 1]) / 255
    }
    if (windy) {
      const v = streaks.wind(...point)
      if (v) { o.wind = Math.hypot(...v); o.from = (Math.atan2(-v[0], -v[1]) * 180 / Math.PI + 360) % 360 }
    }
  }
  const s = JSON.stringify(o)
  if (s !== said) { said = s; tell('point', o) }
}

function placePin(to) {
  point = to
  movePin()
  if (win) draw()
}
function movePin() {
  const p = map.project(point)
  pin.style.transform = `translate(${p.x}px,${p.y}px)`
}

// ---------- what the app calls ----------

globalThis.H = {
  async start(o) {
    spot = point = [o.lon, o.lat]; still = !!o.still; showRain = o.rain ?? true; showWind = (o.wind ?? true); showCloud = !!o.cloud; warnings = still ? [] : o.warnings ?? []
    pin = document.getElementById('pin')
    // The app can load this page before it has a size.
    while (!innerHeight || !innerWidth) await new Promise((r) => setTimeout(r, 30))
    // Everything that can start before the map does.
    const list = still ? null : radarList(), reach = still ? null : reached()
    list?.catch(() => {}); reach?.catch(() => {})
    run('near').catch(() => {})
    const last = recall('area'), thread = startThread()
    // A worker from a text address works in every WebView; one from a file address does not.
    setWorkerUrl(URL.createObjectURL(new Blob([await (await fetch('worker.js')).text()], { type: 'text/javascript' })))
    const viaPhone = (url) => url.startsWith(MAP) ? { url: url.replace('https://', 'keep://') } : undefined
    map = new Chart({
      container: 'map', style, center: spot, zoom: o.zoom ?? 5, minZoom: 2.5, maxZoom: 10, transformRequest: viaPhone,
      attributionControl: false, dragRotate: false, pitchWithRotate: false, touchPitch: false, renderWorldCopies: false,
      interactive: !still, fadeDuration: 0, pixelRatio: Math.min(devicePixelRatio, 2.5),
      canvasContextAttributes: { preserveDrawingBuffer: still, antialias: false },
    })
    // The controls cover the bottom, so the middle of the map is a bit higher.
    if (!still) map.jumpTo({ center: spot, padding: { top: 60, bottom: 260, left: 0, right: 0 } })
    map.touchZoomRotate?.disableRotation(); map.keyboard.disableRotation()
    map.on('move', movePin)
    map.on('error', (e) => console.warn(e.error?.message ?? e))
    if (!still) streaks = new Streaks(map, document.getElementById('wind'))
    else streaks = { show() {}, wind: () => null }
    if (streaks.on !== undefined) { streaks.on = showWind; streaks.calm = !!o.calm }
    pin.style.display = 'block'
    movePin()
    if (!still) towns = new Towns(map, { name: o.name, lon: o.lon, lat: o.lat }, !!o.fahrenheit, 260, townFromModel)
    towns?.show(time)
    await Promise.all([thread, new Promise((r) => map.once('style.load', r))])
    field = new Field('field', RAINY)
    cover = new Field('cover', CLOUDY)
    map.addLayer(cover, 'road')
    map.addLayer(field, 'road')
    // The part of the model from last time, when it still fits: its hours are on the phone.
    const old = (await last)?.v
    if (old) {
      const a = area(old)
      if (holds(a, view())) win = a
    }
    if (still && o.view) {
      // The picture for the main screen reads the same part as the big map will, so that one opens at once.
      const z = 512 * 2 ** o.view.zoom, half = o.view.w / 2 / z, up = (o.view.h + 60 - 260) / 2 / z, down = (o.view.h - HIDDEN) / z - up
      const [x, y] = spotTile(0), lat = (v) => (Math.atan(Math.exp(Math.PI * (1 - 2 * v))) * 2 - Math.PI / 2) * 180 / Math.PI
      const west = (x - half) * 360 - 180, east = (x + half) * 360 - 180, north = lat(y - up), south = lat(y + down)
      if (!win || west < win.box[0] || east > win.box[2] || south < win.box[1] || north > win.box[3]) {
        const w = east - west, h = north - south
        const a = areaFor(west - w * .16, south - h * .06, east + w * .16, north + h * .06, o.view.zoom)
        if (a) take(a)
      }
    }
    if (still) showWind = false
    look()
    draw()
    map.on('moveend', look)
    map.on('click', (e) => { placePin([e.lngLat.lng, e.lngLat.lat]); tell('picked') })
    tell('ready')
    setTimeout(() => { tidyBase(); tidyData() }, 15000)
    if (still) return photo(o.ahead ?? 0)
    startRadar(list, reach)
    // A head start for playing, when data costs nothing.
    if (navigator.connection?.type !== 'cellular') setTimeout(() => { if (!goal) { ahead(Math.max(time, now) + 6 * HOUR); goal = 0 } }, 2500)
  },
  time(t) { time = t; if (map) draw() },
  ahead(t) { ahead(t) },
  layers(r, w, c) {
    showRain = r; showWind = w; showCloud = c
    if (streaks) { streaks.on = w }
    if (map) draw()
  },
  /** Shown again after it was hidden. */
  back() { placePin(spot); map.jumpTo({ center: spot, zoom: 5.2 }) },
  home() { placePin(spot); map.easeTo({ center: spot, zoom: 5.2, duration: 600 }) },
}

async function until(test, first, seconds = 12) {
  first()
  for (let i = 0; i < seconds * 7 && !test(); i++) await new Promise((r) => setTimeout(r, 150))
}
function wetAround() {
  const p = pair('rain', rainAt(Date.now() / 1000))
  if (!p) return 0
  let wet = 0, all = 0
  for (let a = -1; a <= 1; a += .1) for (let b = -1; b <= 1; b += .1) {
    const [x, y] = win.at(spot[0] + a * 2, spot[1] + b)
    if (x < 0 || y < 0 || x >= 1 || y >= 1) continue
    all++; if (mm(p[0].px[(Math.floor(y * win.h) * win.w + Math.floor(x * win.w)) * 2]) > .3) wet++
  }
  return wet / (all || 1)
}

/** One picture of the map, for the card on the main screen. */
async function photo(hours) {
  await until(() => pair('rain', rainAt(time)), draw)
  if (!pair('rain', rainAt(time))) return tell('problem')
  draw()
  if (!map.areTilesLoaded()) await new Promise((r) => { map.once('idle', r); setTimeout(r, 9000) })
  const data = await new Promise((r) => { map.once('render', () => r(map.getCanvas().toDataURL('image/jpeg', .9))); map.triggerRepaint() })
  // Then what the big map shows first: the wind now, and a few hours of rain.
  tell('photo', { data })
  const [a, b] = windAt(time)
  need('wind', a); need('wind', b)
  for (let h = 1; h <= hours; h++) need('rain', rainAt(time)[0] + h * HOUR)
  await until(() => !busy && !queue.length, () => {}, 25)
  tell('done')
}

addEventListener('online', () => { if (map) draw() })
tell('hello')
