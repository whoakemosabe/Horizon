// Weather and temperature at the towns in view, for the chosen time. So the map says something on a dry day too.
import { recall, remember, tries } from './keep.js'

const PICTURES = { 45: 'fog', 48: 'fog', 51: 'drizzle', 53: 'drizzle', 55: 'drizzle', 56: 'sleet', 57: 'sleet', 66: 'sleet', 67: 'sleet', 61: 'rain', 63: 'rain', 65: 'rain_heavy', 82: 'rain_heavy', 71: 'snow', 73: 'snow', 77: 'snow', 75: 'snow_heavy', 95: 'thunder', 96: 'hail', 99: 'hail' }
function picture(code, day) {
  if (code < 2) return day ? 'sun' : 'moon'
  if (code === 2) return day ? 'sun_cloud' : 'moon_cloud'
  if (code === 80 || code === 81) return day ? 'showers_day' : 'showers_night'
  if (code === 85 || code === 86) return day ? 'snow_showers_day' : 'snow_showers_night'
  return PICTURES[code] ?? 'cloud'
}
const FRESH = 40 * 60000
// At low zoom the map itself names few towns here.
const MORE = [
  ['Akureyri', 65.683, -18.1], ['Egilsstaðir', 65.265, -14.395], ['Höfn', 64.254, -15.208], ['Vík', 63.419, -19.006],
  ['Selfoss', 63.933, -20.997], ['Stykkishólmur', 65.075, -22.73], ['Blönduós', 65.66, -20.28], ['Húsavík', 66.045, -17.338],
  ['Kirkjubæjarklaustur', 63.79, -18.06], ['Borgarnes', 64.538, -21.92], ['Patreksfjörður', 65.597, -23.995], ['Hólmavík', 65.704, -21.68],
  ['Vestmannaeyjar', 63.44, -20.27], ['Hveravellir', 64.866, -19.562], ['Raufarhöfn', 66.453, -15.95], ['Askja', 65.03, -16.75],
].map(([name, lat, lon], i) => ({ id: 'more ' + name, name, lat, lon, rank: 12 + i }))

export class Towns {
  known = new Map(); signs = new Map(); time = 0
  constructor(map, spot, fahrenheit, bottom, model) {
    this.model = model
    this.map = map; this.spot = spot; this.fahrenheit = fahrenheit; this.bottom = bottom
    this.box = document.getElementById('towns')
    map.on('move', () => this.place())
    map.on('moveend', () => this.later())
    map.on('sourcedata', (e) => { if (e.sourceId === 'osm' && e.tile) this.later() })
    // The towns of the last visit, at once.
    recall('towns').then((k) => { for (const t of k?.v ?? []) if (!this.known.has(t.id)) this.known.set(t.id, t); this.choose() })
  }
  later() { clearTimeout(this.timer); this.timer = setTimeout(() => this.choose(), 160) }

  /** The largest towns that fit without touching each other. */
  choose() {
    const seen = new Map()
    const add = (t) => { if (!seen.has(t.id)) seen.set(t.id, t) }
    if (this.spot.name) add({ id: 'spot', name: this.spot.name, lon: this.spot.lon, lat: this.spot.lat, rank: -1 })
    const kinds = ['city', 'town', 'village']
    if (this.map.getSource('osm')) for (const f of this.map.querySourceFeatures('osm', { sourceLayer: 'place' })) {
      const k = kinds.indexOf(f.properties.class)
      if (k < 0 || f.geometry.type !== 'Point') continue
      const name = f.properties['name:latin'] ?? f.properties.name, [lon, lat] = f.geometry.coordinates
      if (name) add({ id: `${name} ${lon.toFixed(1)} ${lat.toFixed(1)}`, name, lon, lat, rank: k * 20 + (f.properties.rank ?? 15) })
    }
    if (this.map.getZoom() < 7) MORE.forEach(add)
    for (const t of this.known.values()) add({ id: t.id, name: t.name, lon: t.lon, lat: t.lat, rank: t.rank })
    const list = [...seen.values()].sort((a, b) => a.rank - b.rank), taken = [], pick = []
    for (const t of list) {
      const p = this.map.project([t.lon, t.lat])
      if (p.x < 24 || p.y < 20 || p.x > innerWidth - 24 || p.y > innerHeight - this.bottom + 40) continue
      if (t.id !== 'spot' && t.name === this.spot.name || pick.some((q) => q.name === t.name)) continue
      if (taken.some((q) => Math.abs(q.x - p.x) < 74 && Math.abs(q.y - p.y) < 64)) continue
      taken.push(p); pick.push(t)
      if (pick.length === 26) break
    }
    this.shown = pick
    const ids = new Set(pick.map((t) => t.id))
    for (const [id, s] of this.signs) if (!ids.has(id)) { s.el.classList.remove('on'); setTimeout(() => s.el.remove(), 250); this.signs.delete(id) }
    this.fill()
    this.fetch(pick.filter((t) => !(Date.now() - this.known.get(t.id)?.at < FRESH && near(this.known.get(t.id), t))))
  }

  async fetch(want) {
    want = want.filter((t) => !this.asking?.has(t.id))
    if (!want.length) return
    this.asking ??= new Set()
    want.forEach((t) => this.asking.add(t.id))
    try {
      const q = (k) => want.map((t) => t[k].toFixed(3)).join()
      const r = await tries(`https://api.open-meteo.com/v1/forecast?latitude=${q('lat')}&longitude=${q('lon')}&hourly=temperature_2m,weather_code,is_day&past_hours=3&forecast_hours=40&timeformat=unixtime`)
      if (!r.ok) throw new Error('towns ' + r.status)
      const j = await r.json()
      ;[j].flat().forEach((o, i) => {
        const h = o.hourly
        this.known.set(want[i].id, { ...want[i], at: Date.now(), first: h.time[0], temp: h.temperature_2m, code: h.weather_code, day: h.is_day })
      })
      this.alone = false
      this.fill()
      remember('towns', [...this.known.values()].slice(-60))
    } catch (e) {
      console.warn(e)
      this.alone = true
      this.fill()
      setTimeout(() => this.later(), 30000)
    } finally { want.forEach((t) => this.asking.delete(t.id)) }
  }

  show(time) {
    const h = Math.round(time / 3600)
    if (h !== this.hour || this.alone) { this.hour = h; this.fill() }
  }

  fill() {
    for (const t of this.shown ?? []) {
      const d = this.known.get(t.id), i = d ? this.hour - d.first / 3600 : -1
      const o = d && d.temp[i] != null ? { temp: d.temp[i], code: d.code[i], day: d.day[i] } : this.alone ? this.model(t.lon, t.lat) : null
      if (!o) { const s = this.signs.get(t.id); if (s) s.el.classList.remove('on'); continue }
      let s = this.signs.get(t.id)
      if (!s) {
        const el = document.createElement('div')
        el.innerHTML = '<img><b></b><i></i>'
        el.children[2].textContent = t.name
        this.box.append(el)
        s = { el, t }
        this.signs.set(t.id, s)
        el.offsetWidth // so that it fades in
      }
      const src = `icons/${picture(o.code, o.day)}.svg`, v = Math.round(this.fahrenheit ? o.temp * 1.8 + 32 : o.temp)
      if (s.src !== src) s.el.children[0].src = s.src = src
      const text = (v < 0 ? '\u2212' : '') + Math.abs(v) + '°'
      if (s.text !== text) s.el.children[1].textContent = s.text = text
      s.el.classList.add('on')
    }
    this.place()
  }

  place() {
    for (const { el, t } of this.signs.values()) {
      const p = this.map.project([t.lon, t.lat])
      el.style.transform = `translate(${p.x.toFixed(1)}px,${p.y.toFixed(1)}px) translate(-50%,${t.id === 'spot' ? '-125%' : '-50%'})`
    }
  }
}
const near = (a, b) => Math.abs(a.lat - b.lat) < .05 && Math.abs(a.lon - b.lon) < .05
