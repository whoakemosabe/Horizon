// The rain and wind map. The app draws all controls and calls H; this page answers through App.
import { Map as Chart, addProtocol, setWorkerUrl } from 'maplibre-gl'
import { style } from './style.js'
import { HOUR, rain, wind, windowFor } from './forecast.js'
import { Field } from './field.js'
import { Streaks } from './streaks.js'

const tell = (what, data = {}) => globalThis.App?.post(JSON.stringify({ what, ...data }))
const RADAR = 'https://tilecache.rainviewer.com'
let map, field, streaks, pin, still = false
let spot = [0, 0], point = [0, 0]
let time = Date.now() / 1000, showRain = true, showWind = true
let frames = [], use = false, now = time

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
    const r = await fetch(url)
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

async function loadRadar() {
  const j = await (await fetch('https://api.rainviewer.com/public/weather-maps.json', { cache: 'no-cache' })).json()
  // Every second picture: 20 minutes apart is smooth enough and halves the data.
  const list = j.radar.past.slice(-13).filter((_, i, a) => (a.length - 1 - i) % 2 === 0)
  const [x, y] = spotTile(5), fx = Math.floor(x), fy = Math.floor(y), at = (Math.floor((y - fy) * 256) * 256 + Math.floor((x - fx) * 256)) * 4 + 3
  const covered = (await pixels(`${RADAR}/v2/coverage/0/256/5/${fx}/${fy}/0/0_0.png`))[at] < 90
  let seen = false
  if (covered) {
    const p = await pixels(`${j.host}${list.at(-1).path}/256/5/${fx}/${fy}/2/1_1.png`)
    for (let i = 3; i < p.length && !seen; i += 4) seen = p[i] > 60
  }
  return { list: list.map((f) => ({ time: f.time, id: 'r' + f.time, url: `${j.host.replace('https', 'radar')}${f.path}/512/{z}/{x}/{y}/2/1_1.png` })), covered, seen }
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
  queue[first ? 'unshift' : 'push']({ key, kind, hour, win })
  pump()
}
let failed = 0
function pump() {
  while (busy < 4 && queue.length) {
    const q = queue.shift()
    if (q.win !== win || store.has(q.key)) continue
    busy++
    const slot = {}
    store.set(q.key, slot)
    ;(q.kind === 'rain' ? rain : wind)(q.win, q.hour).then((data) => {
      failed = 0
      if (q.win === win) { slot.data = data; draw() }
    }, (e) => {
      console.warn(e)
      if (q.win === win) store.delete(q.key)
      if (++failed === 3) tell('problem')
    }).finally(() => { busy--; pump(); state() })
  }
}
let loading
function state() {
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
  return (!showWind || (get('wind', a) && get('wind', b))) && (radarNow() || !showRain || (get('rain', c) && get('rain', d)))
}

function look() {
  const b = map.getBounds(), w = b.getEast() - b.getWest(), h = b.getNorth() - b.getSouth()
  const inside = win && b.getWest() >= win.box[0] && b.getEast() <= win.box[2] && b.getSouth() >= win.box[1] && b.getNorth() <= win.box[3]
  // Zoomed in a lot, the averaged cells are too rough: read them again.
  if (inside && (win.step === 1 || (win.box[2] - win.box[0]) < w * 4)) return
  const next = windowFor(b.getWest() - w * .3, b.getSouth() - h * .2, b.getEast() + w * .3, b.getNorth() + h * .2, map.getZoom())
  if (!next) return
  win = next; store = new Map(); queue = []
  draw()
}

function ask() {
  const [a, b] = windAt(time), [c, d] = rainAt(time)
  if (showWind) { need('wind', b, true); need('wind', a, true) }
  if (showRain && !radarNow()) { need('rain', d, true); need('rain', c, true) }
}
/** Reads ahead, when the slider is used. */
function ahead(until) {
  const [c] = rainAt(Math.max(time, now)), [a] = windAt(time)
  if (showRain) for (let h = c; h <= until; h += HOUR) need('rain', h)
  if (showWind) for (let h = a; h <= until + WIND * HOUR; h += WIND * HOUR) need('wind', h)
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
  if (rainy) field.show(win, ...rainy)
  field.alpha = !radar && showRain && rainy ? 1 : 0
  if (windy) streaks?.show(win, ...windy)
  map.triggerRepaint()
  report(rainy, windy)
  state()
}

let said = ''
function report(rainy, windy) {
  const [x, y] = win.at(...point)
  const o = {}
  if (x >= 0 && y >= 0 && x < 1 && y < 1) {
    if (rainy && !radarNow()) {
      const i = Math.floor(y * win.h) * win.w + Math.floor(x * win.w), k = rainy[2]
      o.mm = Math.max(0, rainy[0].mm[i] * (1 - k) + rainy[1].mm[i] * k)
      o.snow = Math.max(0, rainy[0].snow[i] * (1 - k) + rainy[1].snow[i] * k)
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
  pin.style.display = 'block'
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
    spot = point = [o.lon, o.lat]; still = !!o.still; showRain = o.rain ?? true; showWind = (o.wind ?? true)
    pin = document.getElementById('pin')
    // The app can load this page before it has a size.
    while (!innerHeight || !innerWidth) await new Promise((r) => setTimeout(r, 30))
    // A worker from a text address works in every WebView; one from a file address does not.
    setWorkerUrl(URL.createObjectURL(new Blob([await (await fetch('worker.js')).text()], { type: 'text/javascript' })))
    map = new Chart({
      container: 'map', style, center: spot, zoom: o.zoom ?? 5, minZoom: 2.5, maxZoom: 10,
      attributionControl: false, dragRotate: false, pitchWithRotate: false, touchPitch: false, renderWorldCopies: false,
      interactive: !still, fadeDuration: still ? 0 : 200, pixelRatio: Math.min(devicePixelRatio, 2.5),
      canvasContextAttributes: { preserveDrawingBuffer: still, antialias: false },
    })
    // The controls cover the bottom, so the middle of the map is a bit higher.
    if (!still) map.jumpTo({ center: spot, padding: { top: 60, bottom: 210, left: 0, right: 0 } })
    map.touchZoomRotate?.disableRotation(); map.keyboard.disableRotation()
    map.on('move', movePin)
    map.on('error', (e) => console.warn(e.error?.message ?? e))
    if (!still) streaks = new Streaks(map, document.getElementById('wind'))
    else streaks = { show() {}, wind: () => null }
    if (streaks.on !== undefined) { streaks.on = showWind; streaks.calm = !!o.calm }
    const radar = still ? Promise.resolve(null) : loadRadar().catch((e) => { console.warn(e); return null })
    await new Promise((r) => map.once('style.load', r))
    field = new Field()
    map.addLayer(field, 'road')
    if (still) showWind = false
    look()
    if (!still) placePin(spot); else { pin.style.display = 'block'; movePin() }
    map.on('moveend', look)
    map.on('click', (e) => { placePin([e.lngLat.lng, e.lngLat.lat]); tell('picked', { own: false }) })
    tell('ready')
    if (still) return photo()

    const r = await radar
    if (r) {
      // The weather model is wet all around but the radar shows nothing: that station is probably off.
      await until(() => pair('rain', rainAt(Date.now() / 1000)), () => need('rain', rainAt(Date.now() / 1000)[0], true))
      const off = r.covered && !r.seen && wetAround() > .15
      frames = r.list; now = frames.at(-1).time
      use = r.covered && !off
      map.addSource('blind', { type: 'raster', tiles: [`${RADAR.replace('https', 'radar')}/v2/coverage/0/512/{z}/{x}/{y}/0/0_0.png`], tileSize: 512, maxzoom: 7 })
      map.addLayer({ id: 'blind', type: 'raster', source: 'blind', paint: { 'raster-opacity': 0, 'raster-opacity-transition': { duration: 0 }, 'raster-fade-duration': 0 } }, 'field')
      if (use) addFrame(frames.at(-1))
      tell('radar', { times: frames.map((f) => f.time), covered: r.covered, off })
      if (use) setTimeout(() => frames.toReversed().forEach((f, i) => setTimeout(() => { addFrame(f); draw() }, i * 250)), 2500)
    } else tell('radar', { times: [], covered: false, off: false })
    draw()
  },
  time(t) { time = t; if (map) draw() },
  ahead(t) { ahead(t) },
  layers(r, w) {
    showRain = r; showWind = w
    if (streaks) { streaks.on = w }
    if (map) draw()
  },
  home() { placePin(spot); map.easeTo({ center: spot, zoom: 5.6, duration: 700 }) },
}

async function until(test, first) {
  first()
  for (let i = 0; i < 60 && !test(); i++) await new Promise((r) => setTimeout(r, 150))
}
function wetAround() {
  const p = pair('rain', rainAt(Date.now() / 1000))
  if (!p) return 0
  let wet = 0, all = 0
  for (let a = -1; a <= 1; a += .1) for (let b = -1; b <= 1; b += .1) {
    const [x, y] = win.at(spot[0] + a * 2, spot[1] + b)
    if (x < 0 || y < 0 || x >= 1 || y >= 1) continue
    all++; if (p[0].mm[Math.floor(y * win.h) * win.w + Math.floor(x * win.w)] > .3) wet++
  }
  return wet / (all || 1)
}

/** One picture of the map, for the card on the main screen. */
async function photo() {
  await until(() => pair('rain', rainAt(time)), draw)
  if (!pair('rain', rainAt(time))) return tell('problem')
  draw()
  if (!map.areTilesLoaded()) await new Promise((r) => { map.once('idle', r); setTimeout(r, 9000) })
  map.once('render', () => tell('photo', { data: map.getCanvas().toDataURL('image/jpeg', .9) }))
  map.triggerRepaint()
}

tell('hello')
