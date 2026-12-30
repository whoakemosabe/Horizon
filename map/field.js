// Draws rain and snow on the map. Two hours are mixed on the GPU, so the slider moves smoothly.
import { MercatorCoordinate } from 'maplibre-gl'

const VERT = `#version 300 es
uniform mat4 m; in vec2 p; in vec2 q; out vec2 uv;
void main() { uv = q; gl_Position = m * vec4(p, 0., 1.); }`

const HEAD = `#version 300 es
precision highp float;
uniform sampler2D a, b, c; uniform float mixed, alpha; uniform vec2 size; uniform vec4 grid; uniform vec2 nodes;
in vec2 uv; out vec4 color;
// A smooth curve through the cells instead of straight lines between them.
vec2 soft(sampler2D s, vec2 at) {
  vec2 p = at * size - .5, f = fract(p); p -= f;
  vec2 f2 = f * f, f3 = f2 * f;
  vec2 w0 = (1. - f) * (1. - f) * (1. - f) / 6., w1 = (4. - 6. * f2 + 3. * f3) / 6., w3 = f3 / 6., w2 = 1. - w0 - w1 - w3;
  vec2 g0 = w0 + w1, g1 = w2 + w3;
  vec2 h0 = (p - .5 + w1 / g0) / size, h1 = (p + 1.5 + w3 / g1) / size;
  return g0.y * (g0.x * texture(s, h0).rg + g1.x * texture(s, vec2(h1.x, h0.y)).rg)
       + g1.y * (g0.x * texture(s, vec2(h0.x, h1.y)).rg + g1.x * texture(s, h1).rg);
}
// The movement from the first hour to the second at a place. Zero where it is not known.
vec2 go(vec2 at) { return nodes.x < 1. ? vec2(0.) : texture(c, (clamp((at - grid.xy) / (grid.zw - grid.xy), 0., 1.) * (nodes - 1.) + .5) / nodes).rg; }
void trim() { if (uv.x < 0. || uv.y < 0. || uv.x > 1. || uv.y > 1.) discard; }
`
export const RAINY = `
vec3 rgb(int c) { return vec3(float(c >> 16), float((c >> 8) & 255), float(c & 255)) / 255.; }
// The same scale as the radar pictures, in steps of 5 dBZ from 10.
const int RAIN[10] = int[10](0x9adcee, 0x88ddee, 0x00a3e0, 0x0077aa, 0x005588, 0xffee00, 0xffaa00, 0xff7700, 0xff4400, 0xc10000);
const int SNOW[10] = int[10](0xbfffff, 0xb2f2ff, 0x9fdfff, 0x85c5ff, 0x6bacff, 0x528fff, 0x3f7fff, 0x2f6cf0, 0x2457d8, 0x1b45bd);
void main() {
  trim();
  vec2 f0 = go(uv), k0 = mix(soft(a, uv - f0 * mixed), soft(b, uv + f0 * (1. - mixed)), mixed);
  float dbz = k0.r * 70. - 10.;
  float k = clamp((dbz - 10.) / 5., 0., 8.999);
  int i = int(k); float f = k - float(i);
  vec3 wet = mix(rgb(RAIN[i]), rgb(RAIN[i + 1]), f), white = mix(rgb(SNOW[i]), rgb(SNOW[i + 1]), f);
  float on = smoothstep(7., 17., dbz) * mix(.72, .92, smoothstep(15., 30., dbz)) * alpha;
  vec2 edge = smoothstep(0., .02, uv) * smoothstep(0., .02, 1. - uv);
  color = vec4(mix(wet, white, smoothstep(.35, .65, k0.g)), 1.) * on * edge.x * edge.y;
}`

/** Thin cloud is a haze, a closed cover is nearly white. */
export const CLOUDY = `
void main() {
  trim();
  float c = mix(soft(a, uv), soft(b, uv), mixed).r;
  color = vec4(.80, .85, .93, 1.) * smoothstep(.15, 1.05, c) * .40 * alpha;
}`

export class Field {
  constructor(id, look) { this.id = id; this.look = look }
  type = 'custom'; renderingMode = '2d'
  alpha = 0; mixed = 0
  want = [null, null]; have = [null, null]

  /** Shows a mix of two hours of one window. Each hour is { px }. [move] says how the first becomes the second. */
  show(win, a, b, mixed, move = null) {
    this.move = move
    if (win !== this.win) { this.win = win; this.mesh = null }
    this.want = [a, b]; this.mixed = mixed
  }

  onAdd(map, gl) {
    this.gl = gl
    const part = (type, text) => {
      const s = gl.createShader(type)
      gl.shaderSource(s, text); gl.compileShader(s)
      if (!gl.getShaderParameter(s, gl.COMPILE_STATUS)) throw new Error(gl.getShaderInfoLog(s))
      return s
    }
    const g = this.program = gl.createProgram()
    gl.attachShader(g, part(gl.VERTEX_SHADER, VERT)); gl.attachShader(g, part(gl.FRAGMENT_SHADER, HEAD + this.look)); gl.linkProgram(g)
    this.at = Object.fromEntries(['m', 'a', 'b', 'c', 'mixed', 'alpha', 'size', 'grid', 'nodes'].map((n) => [n, gl.getUniformLocation(g, n)]))
    this.points = gl.createBuffer(); this.order = gl.createBuffer(); this.array = gl.createVertexArray()
    const made = [0, 1, 2].map(() => {
      const t = gl.createTexture()
      gl.bindTexture(gl.TEXTURE_2D, t)
      for (const [k, v] of [[gl.TEXTURE_MIN_FILTER, gl.LINEAR], [gl.TEXTURE_MAG_FILTER, gl.LINEAR], [gl.TEXTURE_WRAP_S, gl.CLAMP_TO_EDGE], [gl.TEXTURE_WRAP_T, gl.CLAMP_TO_EDGE]]) gl.texParameteri(gl.TEXTURE_2D, k, v)
      return t
    })
    this.moving = made.pop(); this.pictures = made
    this.have = [null, null]; this.sent = this.mesh = null
  }

  // The model grid is bent compared to the map, so it is laid over a fine mesh.
  build() {
    const gl = this.gl, N = 48, [w, s, e, n] = this.win.box
    const p0 = MercatorCoordinate.fromLngLat([w, n]), p1 = MercatorCoordinate.fromLngLat([e, s])
    this.mesh = [p0.x, p0.y]
    const v = new Float32Array((N + 1) * (N + 1) * 4), ix = new Uint16Array(N * N * 6)
    let k = 0
    for (let j = 0; j <= N; j++) for (let i = 0; i <= N; i++) {
      const c = new MercatorCoordinate(p0.x + (p1.x - p0.x) * i / N, p0.y + (p1.y - p0.y) * j / N), l = c.toLngLat()
      const [u, q] = this.win.at(w + (e - w) * i / N, l.lat)
      v.set([c.x - p0.x, c.y - p0.y, u, q], k); k += 4
    }
    k = 0
    for (let j = 0; j < N; j++) for (let i = 0; i < N; i++) {
      const o = j * (N + 1) + i
      ix.set([o, o + 1, o + N + 1, o + 1, o + N + 2, o + N + 1], k); k += 6
    }
    gl.bindVertexArray(this.array)
    gl.bindBuffer(gl.ARRAY_BUFFER, this.points); gl.bufferData(gl.ARRAY_BUFFER, v, gl.STATIC_DRAW)
    gl.bindBuffer(gl.ELEMENT_ARRAY_BUFFER, this.order); gl.bufferData(gl.ELEMENT_ARRAY_BUFFER, ix, gl.STATIC_DRAW)
    for (const [n, at] of [['p', 0], ['q', 8]]) {
      const l = gl.getAttribLocation(this.program, n)
      gl.enableVertexAttribArray(l); gl.vertexAttribPointer(l, 2, gl.FLOAT, false, 16, at)
    }
    this.count = ix.length
  }

  render(gl, args) {
    if (!this.win || !this.want[0] || this.alpha <= 0) return
    gl.useProgram(this.program)
    if (!this.mesh) this.build()
    gl.bindVertexArray(this.array)
    // Going one hour on, the second picture becomes the first: no need to send it again.
    if (this.want[0] !== this.have[0] && (this.want[0] === this.have[1] || this.want[1] === this.have[0])) { this.have.reverse(); this.pictures.reverse() }
    for (const i of [0, 1]) {
      gl.activeTexture(gl.TEXTURE0 + i); gl.bindTexture(gl.TEXTURE_2D, this.pictures[i])
      const d = this.want[i] ?? this.want[0]
      if (this.have[i] === d) continue
      gl.pixelStorei(gl.UNPACK_ALIGNMENT, 1); gl.pixelStorei(gl.UNPACK_FLIP_Y_WEBGL, false); gl.pixelStorei(gl.UNPACK_PREMULTIPLY_ALPHA_WEBGL, false)
      gl.texImage2D(gl.TEXTURE_2D, 0, gl.RG8, d.w ?? this.win.w, d.h ?? this.win.h, 0, gl.RG, gl.UNSIGNED_BYTE, d.px)
      gl.pixelStorei(gl.UNPACK_ALIGNMENT, 4)
      this.have[i] = d
    }
    const f = this.move
    gl.activeTexture(gl.TEXTURE2); gl.bindTexture(gl.TEXTURE_2D, this.moving)
    if (f && this.sent !== f) {
      gl.pixelStorei(gl.UNPACK_FLIP_Y_WEBGL, false); gl.pixelStorei(gl.UNPACK_PREMULTIPLY_ALPHA_WEBGL, false)
      gl.texImage2D(gl.TEXTURE_2D, 0, gl.RG16F, f.w, f.h, 0, gl.RG, gl.FLOAT, f.uv)
      this.sent = f
    }
    // The matrix is moved to the corner of the window first, or 32 bit numbers would make it shake.
    const m = Array.from(args.defaultProjectionData.mainMatrix), [x, y] = this.mesh
    for (let r = 0; r < 4; r++) m[12 + r] += m[r] * x + m[4 + r] * y
    gl.uniformMatrix4fv(this.at.m, false, m)
    gl.uniform1i(this.at.a, 0); gl.uniform1i(this.at.b, 1); gl.uniform1i(this.at.c, 2)
    gl.uniform2f(this.at.nodes, f ? f.w : 0, f ? f.h : 0)
    if (f) gl.uniform4f(this.at.grid, ...f.first, ...f.span)
    gl.uniform1f(this.at.mixed, this.mixed); gl.uniform1f(this.at.alpha, this.alpha)
    gl.uniform2f(this.at.size, this.want[0].w ?? this.win.w, this.want[0].h ?? this.win.h)
    gl.enable(gl.BLEND); gl.blendFunc(gl.ONE, gl.ONE_MINUS_SRC_ALPHA)
    gl.disable(gl.DEPTH_TEST); gl.disable(gl.STENCIL_TEST); gl.disable(gl.CULL_FACE)
    gl.drawElements(gl.TRIANGLES, this.count, gl.UNSIGNED_SHORT, 0)
    gl.bindVertexArray(null)
  }
}
