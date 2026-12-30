// How rain moves from one forecast hour to the next. Both hours are real; this only finds which part of the
// first became which part of the second, so the time between can move instead of fade. Where that can't be
// told with confidence the movement is left out, and the picture fades there.
const B = 4 // cells per coarse cell
const G = 6 // coarse cells between two points where the movement is found

function coarse(px, w, h) {
  const W = Math.floor(w / B), H = Math.floor(h / B), out = new Float32Array(W * H)
  for (let y = 0; y < H; y++) for (let x = 0; x < W; x++) {
    let s = 0
    for (let j = 0; j < B; j++) for (let i = 0; i < B; i++) s += px[((y * B + j) * w + x * B + i) * 2]
    out[y * W + x] = s / B / B
  }
  return { d: out, W, H }
}

/** Mean squared difference of a around (cx, cy) with b moved by (dx, dy). */
function miss(a, b, W, H, cx, cy, r, dx, dy) {
  let s = 0, n = 0
  for (let y = Math.max(0, cy - r, -dy); y < Math.min(H, cy + r + 1, H - dy); y++) for (let x = Math.max(0, cx - r, -dx); x < Math.min(W, cx + r + 1, W - dx); x++) {
    const e = a[y * W + x] - b[(y + dy) * W + x + dx]
    s += e * e; n++
  }
  return n > (r + 1) ** 2 ? s / n : 1e9
}
/** Half a step to either side, from the shape of the error around its lowest point. */
const between = (l, m, r) => { const k = l - 2 * m + r; return k > 1e-6 && l < 1e8 && r < 1e8 ? Math.max(-.5, Math.min(.5, (l - r) / 2 / k)) : 0 }

/** [far]: how many cells rain can travel in the time between the two. Returns the movement in parts of the area. */
export function flow(A, B2, w, h, far) {
  const { d: a, W, H } = coarse(A, w, h), { d: b } = coarse(B2, w, h)
  const R = Math.ceil(far / B), gw = Math.floor((W - 1) / G) + 1, gh = Math.floor((H - 1) / G) + 1
  // The movement of the whole picture first. Single showers look like each other, the whole does not.
  let best = 1e12, mx = 0, my = 0
  const still = miss(a, b, W, H, W >> 1, H >> 1, Math.max(W, H), 0, 0)
  for (let dy = -R; dy <= R; dy++) for (let dx = -R; dx <= R; dx++) {
    if (dx * dx + dy * dy > R * R) continue
    const e = miss(a, b, W, H, W >> 1, H >> 1, Math.max(W, H), dx, dy) * (1 + .004 * Math.hypot(dx, dy))
    if (e < best) { best = e; mx = dx; my = dy }
  }
  if (best > still * .97) { mx = 0; my = 0 }
  // Then each part on its own, near that.
  const N = gw * gh, u = new Float32Array(N), v = new Float32Array(N), sure = new Float32Array(N), L = 5, r = 8
  for (let j = 0; j < gh; j++) for (let i = 0; i < gw; i++) {
    const cx = i * G, cy = j * G, o = j * gw + i, e0 = miss(a, b, W, H, cx, cy, r, 0, 0)
    let m = 1e12, bx = mx, by = my
    const e = (dx, dy) => miss(a, b, W, H, cx, cy, r, dx, dy)
    for (let dy = my - L; dy <= my + L; dy++) for (let dx = mx - L; dx <= mx + L; dx++) {
      if (dx * dx + dy * dy > R * R) continue
      const k = e(dx, dy) + 6 * ((dx - mx) ** 2 + (dy - my) ** 2)
      if (k < m) { m = k; bx = dx; by = dy }
    }
    const c = e(bx, by)
    u[o] = bx + between(e(bx - 1, by), c, e(bx + 1, by)); v[o] = by + between(e(bx, by - 1), c, e(bx, by + 1))
    // Sure when moving explains much more than standing still does.
    sure[o] = e0 > 30 && c < 1e8 ? Math.max(0, 1 - c / e0) : 0
  }
  // Neighbours agree on a movement: smooth, led by the parts that are sure.
  const uu = new Float32Array(N), vv = new Float32Array(N), ok = new Float32Array(N)
  for (let j = 0; j < gh; j++) for (let i = 0; i < gw; i++) {
    let s = 1e-4, su = 0, sv = 0, sc = 0, n = 0
    for (let q = -3; q <= 3; q++) for (let p = -3; p <= 3; p++) {
      const x = i + p, y = j + q
      if (x < 0 || y < 0 || x >= gw || y >= gh) continue
      const o = y * gw + x, k = Math.exp(-(p * p + q * q) / 4), z = k * sure[o] ** 2
      s += z; su += z * u[o]; sv += z * v[o]; sc += k * sure[o]; n += k
    }
    const o = j * gw + i, t = Math.max(0, Math.min(1, (sc / n - .06) / .2))
    uu[o] = su / s; vv[o] = sv / s; ok[o] = t * t * (3 - 2 * t)
  }
  // 'uv' in parts of the area, already weakened where it is not sure.
  const uv = new Float32Array(N * 2)
  for (let o = 0; o < N; o++) { uv[o * 2] = uu[o] * ok[o] * B / w; uv[o * 2 + 1] = vv[o] * ok[o] * B / h }
  return { uv, w: gw, h: gh, span: [((gw - 1) * G * B + B / 2) / w, ((gh - 1) * G * B + B / 2) / h], first: [B / 2 / w, B / 2 / h] }
}

function at(f, x, y, c) {
  const gx = Math.max(0, Math.min(f.w - 1.001, (x - f.first[0]) / (f.span[0] - f.first[0]) * (f.w - 1))), gy = Math.max(0, Math.min(f.h - 1.001, (y - f.first[1]) / (f.span[1] - f.first[1]) * (f.h - 1)))
  const i = Math.floor(gx), j = Math.floor(gy), p = gx - i, q = gy - j, o = (j * f.w + i) * 2 + c
  return (f.uv[o] * (1 - p) + f.uv[o + 2] * p) * (1 - q) + (f.uv[o + f.w * 2] * (1 - p) + f.uv[o + f.w * 2 + 2] * p) * q
}
/** The picture between, the way the map draws it. Used to check the result. */
export function middle(A, B2, w, h, f, t = .5) {
  const out = new Float32Array(w * h)
  const pick = (d, x, y) => {
    x = Math.max(0, Math.min(w - 1.001, x)); y = Math.max(0, Math.min(h - 1.001, y))
    const i = Math.floor(x), j = Math.floor(y), p = x - i, q = y - j, o = (j * w + i) * 2
    return (d[o] * (1 - p) + d[o + 2] * p) * (1 - q) + (d[o + w * 2] * (1 - p) + d[o + w * 2 + 2] * p) * q
  }
  for (let y = 0; y < h; y++) for (let x = 0; x < w; x++) {
    const X = (x + .5) / w, Y = (y + .5) / h, dx = f ? at(f, X, Y, 0) * w : 0, dy = f ? at(f, X, Y, 1) * h : 0
    out[y * w + x] = pick(A, x - dx * t, y - dy * t) * (1 - t) + pick(B2, x + dx * (1 - t), y + dy * (1 - t)) * t
  }
  return out
}
