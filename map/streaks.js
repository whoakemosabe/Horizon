// Wind as thin moving lines. Each one follows the wind where it is, and is longer where it blows harder.
const TAU = Math.PI * 2

export class Streaks {
  on = true; calm = false
  dots = []
  constructor(map, canvas) {
    this.map = map; this.canvas = canvas; this.pen = canvas.getContext('2d')
    this.fit()
    this.used = 0
    addEventListener('pointerdown', () => { this.used = performance.now() })
    map.on('move', () => { this.moved = true; this.used = performance.now() })
    map.on('resize', () => this.fit())
    let last = 0
    const loop = (now) => {
      requestAnimationFrame(loop)
      // Smooth while the map is used. After a while half as many frames look the same and cost half.
      if (now - last < (now - this.used < 12000 ? 14 : 30)) return
      const dt = Math.min(.05, (now - last) / 1000)
      last = now
      this.frame(dt)
    }
    requestAnimationFrame(loop)
  }

  fit() {
    const c = this.canvas, d = this.ratio = Math.min(2, devicePixelRatio)
    c.width = innerWidth * d; c.height = innerHeight * d
    this.pen.lineCap = 'round'
  }

  /** Two hours of wind and how far between them it is. */
  show(win, a, b, mixed) { this.win = win; this.a = a; this.b = b ?? a; this.mixed = mixed }

  wind(lon, lat) {
    const [x, y] = this.win.at(lon, lat), { a, b, mixed } = this
    const px = x * a.w - .5, py = y * a.h - .5
    if (px < 0 || py < 0 || px >= a.w - 1 || py >= a.h - 1) return null
    const i = Math.floor(px), j = Math.floor(py), f = px - i, g = py - j, o = j * a.w + i
    const pick = (q) => (q[o] * (1 - f) + q[o + 1] * f) * (1 - g) + (q[o + a.w] * (1 - f) + q[o + a.w + 1] * f) * g
    return [pick(a.u) * (1 - mixed) + pick(b.u) * mixed, pick(a.v) * (1 - mixed) + pick(b.v) * mixed]
  }

  frame(dt) {
    const p = this.pen, w = innerWidth, h = innerHeight
    if (this.moved || !this.on || !this.a) {
      if (!this.blank) p.clearRect(0, 0, this.canvas.width, this.canvas.height)
      this.blank = !this.moved
      this.moved = false
      if (!this.on || !this.a) return
    }
    this.blank = false
    // Fading a little every frame never reaches zero, because colors are whole numbers. So every third frame.
    this.fade = (this.fade ?? 0) + dt
    if (this.fade > .045) {
      p.setTransform(1, 0, 0, 1, 0, 0)
      p.globalCompositeOperation = 'destination-in'
      p.fillStyle = `rgba(0,0,0,${Math.exp(-this.fade * 3.6)})`
      p.fillRect(0, 0, this.canvas.width, this.canvas.height)
      this.fade = 0
    }
    p.globalCompositeOperation = 'source-over'
    p.setTransform(this.ratio, 0, 0, this.ratio, 0, 0)

    const many = Math.min(1300, Math.round(w * h / 560)), dots = this.dots
    while (dots.length < many) dots.push({ x: Math.random() * w, y: Math.random() * h, age: Math.random() * 3 })
    dots.length = many
    // Straight north-up map: longitude is linear on screen, latitude is not.
    const tl = this.map.unproject([0, 0]), br = this.map.unproject([w, h])
    const my = (lat) => Math.log(Math.tan(Math.PI / 4 + lat * Math.PI / 360)), top = my(tl.lat), low = my(br.lat)
    const lines = [[], [], [], []]
    for (const d of dots) {
      d.age -= dt
      let v = null
      if (d.age > 0 && d.x > -9 && d.y > -9 && d.x < w + 9 && d.y < h + 9) {
        const lat = (Math.atan(Math.exp(top + (low - top) * d.y / h)) * 2 - Math.PI / 2) * 360 / TAU
        v = this.wind(tl.lng + (br.lng - tl.lng) * d.x / w, lat)
      }
      if (!v) { d.x = Math.random() * w; d.y = Math.random() * h; d.age = 1 + Math.random() * 2.2; continue }
      const speed = Math.hypot(v[0], v[1])
      const k = dt * (this.calm ? 2 : 4.6), x = d.x + v[0] * k, y = d.y - v[1] * k
      lines[speed < 5 ? 0 : speed < 10 ? 1 : speed < 17 ? 2 : 3].push(d.x, d.y, x, y)
      d.x = x; d.y = y
    }
    lines.forEach((l, i) => {
      p.beginPath()
      for (let j = 0; j < l.length; j += 4) { p.moveTo(l[j], l[j + 1]); p.lineTo(l[j + 2], l[j + 3]) }
      p.strokeStyle = `rgba(255,255,255,${[.24, .38, .54, .78][i]})`
      p.lineWidth = [.9, 1, 1.2, 1.5][i]
      p.stroke()
    })
  }
}
