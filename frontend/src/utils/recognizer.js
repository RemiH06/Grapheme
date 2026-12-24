// Identificador de caracteres escritos a mano. Usa la jerarquía del
// grafo: compara el dibujo como carácter completo, como piezas y como
// trazos sueltos, y junta las tres evidencias.
//
//   1. Forma: un histograma de direcciones de trazo sobre una cuadrícula.
//      No depende del orden ni de cuántas veces se levantó la pluma, y
//      descarta casi todo el catálogo en milisegundos.
//   2. Trazos: cada trazo dibujado se empareja con el que le toca.
//   3. Piezas: cada pieza se compara en su propio marco, así 侍 y 待 se
//      distinguen por 亻 contra 彳 aunque el resto sea idéntico.
//
// Los pesos se ajustaron con dibujos reales (ver docs/METODOLOGIA.md).
// Las plantillas vienen de data/build_recognizer.py.

const GRID = 8
const SIGNED = 8 // direcciones con sentido
const CHANNELS = 12 // más 4 sin sentido, para trazos hechos al revés
const FEATURES = GRID * GRID * CHANNELS
const DIRECTION_WEIGHT = 0.12
const STROKE_POINTS = 8
const SHORTLIST = 80
const REVERSED_PENALTY = 0.05

const WEIGHTS = { shape: 198, chamfer: -596, worst: -31, strokes: -167, count: -29, pieces: -117 }

/** Puntos a distancia pareja a lo largo de un trazo, con su dirección. */
function resample(stroke, step) {
  const out = []
  let [px, py] = stroke[0]
  let next = step / 2
  for (let i = 1; i < stroke.length; i++) {
    const dx = stroke[i][0] - px
    const dy = stroke[i][1] - py
    const len = Math.hypot(dx, dy)
    if (len < 1e-9) continue
    const angle = Math.atan2(dy, dx)
    while (next <= len) {
      out.push([px + (dx * next) / len, py + (dy * next) / len, angle])
      next += step
    }
    next -= len
    ;[px, py] = stroke[i]
  }
  if (!out.length) {
    const [a, b] = [stroke[0], stroke[stroke.length - 1]]
    out.push([(a[0] + b[0]) / 2, (a[1] + b[1]) / 2, Math.atan2(b[1] - a[1], b[0] - a[0])])
  }
  return out
}

/** Centra y escala por dispersión, no por caja: una cola larga no encoge
 * todo lo demás. La proporción se conserva a medias, para que 一 no se
 * estire hasta llenar el cuadro. */
function normalize(strokes) {
  const segs = []
  for (const s of strokes) {
    if (s.length === 1) segs.push([s[0][0], s[0][1], 1e-3, 0, 0])
    for (let i = 1; i < s.length; i++) {
      const dx = s[i][0] - s[i - 1][0]
      const dy = s[i][1] - s[i - 1][1]
      segs.push([(s[i][0] + s[i - 1][0]) / 2, (s[i][1] + s[i - 1][1]) / 2, Math.hypot(dx, dy) + 1e-6, dx, dy])
    }
  }
  let total = 0
  let mx = 0
  let my = 0
  for (const [x, y, w] of segs) {
    total += w
    mx += x * w
    my += y * w
  }
  mx /= total
  my /= total
  let vx = 0
  let vy = 0
  for (const [x, y, w, dx, dy] of segs) {
    vx += w * ((x - mx) ** 2 + dx ** 2 / 12)
    vy += w * ((y - my) ** 2 + dy ** 2 / 12)
  }
  const sx = Math.sqrt(vx / total)
  const sy = Math.sqrt(vy / total)
  const big = Math.max(sx, sy) || 1
  const ratio = Math.sqrt(Math.sin((Math.PI / 2) * (Math.min(sx, sy) / big)))
  const limit = 2 / big
  const kBig = 1 / (4 * big)
  const kSmall = Math.min(limit, ratio / (4 * Math.max(Math.min(sx, sy), 1e-6 * big)))
  const kx = sx >= sy ? kBig : kSmall
  const ky = sy >= sx ? kBig : kSmall
  return strokes.map((s) => s.map(([x, y]) => [(x - mx) * kx + 0.5, (y - my) * ky + 0.5]))
}

const BLUR = [0.25, 0.5, 0.25]

function shapeFeature(strokes) {
  const raw = new Float32Array(FEATURES)
  for (const s of strokes) {
    for (const [x, y, angle] of resample(s, 0.03)) {
      const gx = Math.min(GRID - 1.001, Math.max(0, x * GRID - 0.5))
      const gy = Math.min(GRID - 1.001, Math.max(0, y * GRID - 0.5))
      const ix = gx | 0
      const iy = gy | 0
      const fx = gx - ix
      const fy = gy - iy
      const d = ((angle / (2 * Math.PI) + 1) * SIGNED) % SIGNED
      const d0 = d | 0
      const fd = d - d0
      for (let cy = 0; cy < 2; cy++) {
        for (let cx = 0; cx < 2; cx++) {
          const w = (cx ? fx : 1 - fx) * (cy ? fy : 1 - fy)
          const cell = ((iy + cy) * GRID + ix + cx) * CHANNELS
          for (let k = 0; k < 2; k++) {
            const dir = (d0 + k) % SIGNED
            const v = w * (k ? fd : 1 - fd)
            raw[cell + dir] += v
            raw[cell + SIGNED + (dir % 4)] += v
          }
        }
      }
    }
  }
  const out = new Float32Array(FEATURES)
  let norm = 0
  for (let y = 0; y < GRID; y++) {
    for (let x = 0; x < GRID; x++) {
      const cell = (y * GRID + x) * CHANNELS
      for (let j = -1; j < 2; j++) {
        for (let i = -1; i < 2; i++) {
          if (x + i < 0 || y + j < 0 || x + i >= GRID || y + j >= GRID) continue
          const w = BLUR[i + 1] * BLUR[j + 1]
          const from = ((y + j) * GRID + x + i) * CHANNELS
          for (let c = 0; c < CHANNELS; c++) out[cell + c] += w * raw[from + c]
        }
      }
      for (let c = 0; c < CHANNELS; c++) {
        out[cell + c] = Math.sqrt(out[cell + c])
        norm += out[cell + c] ** 2
      }
    }
  }
  norm = Math.sqrt(norm) || 1
  for (let i = 0; i < FEATURES; i++) out[i] /= norm
  return out
}

/** Nube de puntos con dirección; `owner` dice de qué trazo salió cada uno. */
function toCloud(strokes, step) {
  const pts = []
  const owner = []
  strokes.forEach((s, i) => {
    for (const [x, y, a] of resample(s, step)) {
      pts.push([x, y, DIRECTION_WEIGHT * Math.cos(2 * a), DIRECTION_WEIGHT * Math.sin(2 * a)])
      owner.push(i)
    }
  })
  return { pts, owner }
}

function nearest(a, b) {
  const dist = new Float32Array(a.length)
  const which = new Int32Array(a.length)
  let sum = 0
  for (let i = 0; i < a.length; i++) {
    let best = Infinity
    const p = a[i]
    for (let j = 0; j < b.length; j++) {
      const q = b[j]
      const d = (p[0] - q[0]) ** 2 + (p[1] - q[1]) ** 2 + (p[2] - q[2]) ** 2 + (p[3] - q[3]) ** 2
      if (d < best) {
        best = d
        which[i] = j
      }
    }
    dist[i] = Math.sqrt(best)
    sum += dist[i]
  }
  return { dist, which, mean: sum / a.length }
}

const cloudDistance = (a, b) => (nearest(a.pts, b.pts).mean + nearest(b.pts, a.pts).mean) / 2

function strokeKey(s) {
  const acc = [0]
  for (let i = 1; i < s.length; i++) acc.push(acc[i - 1] + Math.hypot(s[i][0] - s[i - 1][0], s[i][1] - s[i - 1][1]))
  const total = acc[acc.length - 1]
  const out = []
  let j = 1
  for (let k = 0; k < STROKE_POINTS; k++) {
    const t = (total * k) / (STROKE_POINTS - 1)
    while (j < s.length - 1 && acc[j] < t) j++
    const a = s[j - 1]
    const b = s[j] || a
    const span = (acc[j] || 0) - acc[j - 1]
    const f = span > 0 ? (t - acc[j - 1]) / span : 0
    out.push([a[0] + (b[0] - a[0]) * f, a[1] + (b[1] - a[1]) * f])
  }
  return out
}

function strokeDistance(a, b) {
  let forward = 0
  let backward = 0
  for (let i = 0; i < STROKE_POINTS; i++) {
    const r = b[STROKE_POINTS - 1 - i]
    forward += Math.hypot(a[i][0] - b[i][0], a[i][1] - b[i][1])
    backward += Math.hypot(a[i][0] - r[0], a[i][1] - r[1])
  }
  return Math.min(forward / STROKE_POINTS, backward / STROKE_POINTS + REVERSED_PENALTY)
}

/** Emparejamiento de costo mínimo (método húngaro). Filas <= columnas. */
function assign(cost) {
  const n = cost.length
  const m = cost[0].length
  const u = new Float64Array(n + 1)
  const v = new Float64Array(m + 1)
  const row = new Int32Array(m + 1)
  const way = new Int32Array(m + 1)
  for (let i = 1; i <= n; i++) {
    row[0] = i
    let j0 = 0
    const min = new Float64Array(m + 1).fill(Infinity)
    const used = new Uint8Array(m + 1)
    do {
      used[j0] = 1
      const i0 = row[j0]
      let delta = Infinity
      let j1 = 0
      for (let j = 1; j <= m; j++) {
        if (used[j]) continue
        const c = cost[i0 - 1][j - 1] - u[i0] - v[j]
        if (c < min[j]) {
          min[j] = c
          way[j] = j0
        }
        if (min[j] < delta) {
          delta = min[j]
          j1 = j
        }
      }
      for (let j = 0; j <= m; j++) {
        if (used[j]) {
          u[row[j]] += delta
          v[j] -= delta
        } else min[j] -= delta
      }
      j0 = j1
    } while (row[j0])
    do {
      row[j0] = row[way[j0]]
      j0 = way[j0]
    } while (j0)
  }
  const out = new Int32Array(n)
  for (let j = 1; j <= m; j++) if (row[j]) out[row[j] - 1] = j - 1
  return out
}

function matchStrokes(drawn, real) {
  const swap = drawn.length > real.length
  const [few, many] = swap ? [real, drawn] : [drawn, real]
  const cost = few.map((a) => many.map((b) => strokeDistance(a, b)))
  const to = assign(cost)
  let sum = 0
  to.forEach((j, i) => (sum += cost[i][j]))
  // con el mismo número de trazos, el emparejamiento dice cuál es cuál
  const realOf = drawn.length === real.length ? to : null
  return { mean: sum / few.length, realOf }
}

function describe(rawStrokes) {
  const strokes = normalize(rawStrokes)
  return { strokes, shape: shapeFeature(strokes), cloud: toCloud(strokes, 0.07), keys: strokes.map(strokeKey) }
}

function unpack(flat) {
  const out = []
  for (let i = 0; i < flat.length; i += 2) out.push([flat[i], flat[i + 1]])
  return out
}

/** Qué trazos dibujados forman la pieza `idx` de la plantilla. */
function drawnPart(query, template, idx, realOf, fromDrawn) {
  const wanted = new Set(idx)
  if (realOf) return query.strokes.filter((_, i) => wanted.has(realOf[i]))
  // trazos ligados: decide la mayoría de sus puntos
  const inside = new Float32Array(query.strokes.length)
  const total = new Float32Array(query.strokes.length)
  query.cloud.owner.forEach((stroke, i) => {
    total[stroke]++
    if (wanted.has(template.cloud.owner[fromDrawn.which[i]])) inside[stroke]++
  })
  return query.strokes.filter((_, i) => inside[i] > total[i] / 2)
}

function compare(query, template, shape) {
  const there = nearest(query.cloud.pts, template.cloud.pts)
  const back = nearest(template.cloud.pts, query.cloud.pts)
  const chamfer = (there.mean + back.mean) / 2
  const strokes = matchStrokes(query.keys, template.keys)
  const n = query.keys.length
  const m = template.keys.length

  let sum = 0
  let weight = 0
  for (const piece of template.pieces) {
    piece.cloud ??= toCloud(normalize(piece.idx.map((i) => template.strokes[i])), 0.1)
    const part = drawnPart(query, template, piece.idx, strokes.realOf, there)
    const d = part.length ? cloudDistance(toCloud(normalize(part), 0.1), piece.cloud) : 0.3
    sum += d * piece.idx.length
    weight += piece.idx.length
  }
  return (
    WEIGHTS.shape * shape +
    WEIGHTS.chamfer * chamfer +
    WEIGHTS.worst * Math.max(...back.dist) +
    WEIGHTS.strokes * strokes.mean +
    WEIGHTS.count * (Math.abs(n - m) / Math.max(n, m)) +
    WEIGHTS.pieces * (weight ? sum / weight : chamfer * 1.15)
  )
}

/** Prepara las plantillas por tandas, para no congelar la pantalla. */
export async function buildRecognizer(data, pause = () => new Promise((r) => setTimeout(r))) {
  const templates = []
  for (let i = 0; i < data.length; i++) {
    const [glyph, node, strokes, pieces] = data[i]
    templates.push({
      glyph,
      node,
      ...describe(strokes.map(unpack)),
      pieces: pieces.map(([piece, idx]) => ({ node: piece, idx })),
    })
    if (i % 250 === 249) await pause()
  }
  return templates
}

/**
 * Los nodos que más se parecen a lo dibujado, del mejor al peor:
 * [{ node, glyph, share }]. `share` (0 a 1) reparte la confianza entre
 * los candidatos, y `glyph` es la forma reconocida (氵 para el nodo 水).
 */
export function recognize(templates, rawStrokes, topK = 8) {
  const drawn = rawStrokes.filter((s) => s.length)
  if (!drawn.length) return []
  const query = describe(drawn)
  const shapes = templates.map((t) => {
    let dot = 0
    for (let i = 0; i < FEATURES; i++) dot += query.shape[i] * t.shape[i]
    return dot
  })
  const order = shapes.map((_, i) => i).sort((a, b) => shapes[b] - shapes[a])
  const best = new Map()
  for (const i of order.slice(0, SHORTLIST)) {
    const t = templates[i]
    const score = compare(query, t, shapes[i])
    if (!best.has(t.node) || best.get(t.node).score < score) best.set(t.node, { node: t.node, glyph: t.glyph, score })
  }
  const ranked = [...best.values()].sort((a, b) => b.score - a.score)
  const weights = ranked.map((r) => Math.exp(r.score - ranked[0].score))
  const total = weights.reduce((a, b) => a + b, 0)
  return ranked.slice(0, topK).map(({ node, glyph }, i) => ({ node, glyph, share: weights[i] / total }))
}
