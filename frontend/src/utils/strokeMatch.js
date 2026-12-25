// Compara trazos dibujados a mano (DrawCanvas) contra los trazos reales
// de KanjiVG (backend/app/data/strokes.json, generado por
// data/build_strokes.py). Ambos lados usan el mismo sistema de
// referencia: cada trazo se re-muestrea a POINTS_PER_STROKE puntos
// espaciados por longitud de arco, normalizados a un cuadrado 0-1
// compartido por todo el glifo.

const POINTS_PER_STROKE = 12

function resampleByArcLength(points, n) {
  if (points.length === 1) return Array(n).fill(points[0])
  const segLens = []
  let total = 0
  for (let i = 1; i < points.length; i++) {
    const dx = points[i][0] - points[i - 1][0]
    const dy = points[i][1] - points[i - 1][1]
    const d = Math.hypot(dx, dy)
    segLens.push(d)
    total += d
  }
  if (total === 0) return Array(n).fill(points[0])
  const out = [points[0]]
  const step = total / (n - 1)
  let segI = 0
  let acc = 0
  let segAcc = 0
  for (let k = 1; k < n - 1; k++) {
    const target = k * step
    while (segI < segLens.length && acc + segLens[segI] < target) {
      acc += segLens[segI]
      segAcc = acc
      segI++
    }
    if (segI >= segLens.length) {
      out.push(points[points.length - 1])
      continue
    }
    const remain = target - segAcc
    const frac = segLens[segI] > 0 ? remain / segLens[segI] : 0
    const p0 = points[segI]
    const p1 = points[segI + 1]
    out.push([p0[0] + (p1[0] - p0[0]) * frac, p0[1] + (p1[1] - p0[1]) * frac])
  }
  out.push(points[points.length - 1])
  return out
}

/** [[x,y],...] por trazo (coordenadas crudas del canvas) -> mismo formato
 * que strokes.json: re-muestreados y normalizados al cuadrado 0-1 del
 * glifo completo (todos los trazos juntos), igual que build_strokes.py. */
export function normalizeDrawnStrokes(rawStrokes) {
  const allPoints = rawStrokes.flat()
  if (allPoints.length === 0) return []
  const xs = allPoints.map((p) => p[0])
  const ys = allPoints.map((p) => p[1])
  const minX = Math.min(...xs)
  const maxX = Math.max(...xs)
  const minY = Math.min(...ys)
  const maxY = Math.max(...ys)
  const span = Math.max(maxX - minX, maxY - minY) || 1
  const cx = (minX + maxX) / 2
  const cy = (minY + maxY) / 2
  const norm = (p) => [(p[0] - cx) / span + 0.5, (p[1] - cy) / span + 0.5]
  return rawStrokes
    .filter((s) => s.length > 0)
    .map((s) => resampleByArcLength(s, POINTS_PER_STROKE).map(norm))
}

function pointsDistance(a, b) {
  let sum = 0
  for (let i = 0; i < a.length; i++) {
    sum += Math.hypot(a[i][0] - b[i][0], a[i][1] - b[i][1])
  }
  return sum / a.length
}

/** Distancia entre dos trazos normalizados, tolerante a que el trazo se
 * haya dibujado en sentido inverso (muy comun, no es un error real de
 * orden de trazo sino de por donde empezo a dibujar el usuario). */
function strokeDistance(a, b) {
  const forward = pointsDistance(a, b)
  const reversed = pointsDistance(a, [...b].reverse())
  return Math.min(forward, reversed)
}

// Distancia tipica entre dos trazos "parecidos" en este espacio 0-1 ronda
// 0.05-0.15; por arriba de esto ya se ve claramente distinto a simple
// vista. Se usa para convertir distancia cruda a un score 0-100 legible.
const DIST_FOR_ZERO_SCORE = 0.32

function distanceToScore(d) {
  return Math.max(0, Math.round(100 * (1 - d / DIST_FOR_ZERO_SCORE)))
}

// Costo de saltar un trazo de cualquiera de los dos lados en
// alignStrokes(): ni tan barato que el algoritmo prefiera saltarse
// trazos mediocres en vez de emparejarlos (perderia la sensibilidad al
// contenido), ni tan caro que un trazo partido por accidente arrastre
// mal a todo lo que sigue. A medio camino entre un trazo "bien" (dist
// 0.05-0.15) y el umbral de score cero (DIST_FOR_ZERO_SCORE).
const SKIP_COST = 0.22

/** Alinea trazos dibujados contra los reales permitiendo saltar un
 * trazo de cualquiera de los dos lados (tipo distancia de edicion:
 * emparejar, insertar o borrar), en vez de solo comparar por posicion
 * fija. Arregla el caso reportado: levantar el lapiz a mitad de un
 * trazo lo parte en dos, y con emparejamiento estricto por indice todo
 * lo que sigue se desalineaba con el trazo siguiente (real) y el
 * puntaje se desplomaba aunque el dibujo real estuviera casi bien.
 * Sigue siendo sensible al orden: no se permite reordenar trazos, solo
 * saltarse alguno de cualquiera de los dos lados. */
function alignStrokes(drawn, reference) {
  const n = drawn.length
  const m = reference.length
  const dp = Array.from({ length: n + 1 }, () => new Array(m + 1).fill(0))
  for (let i = 1; i <= n; i++) dp[i][0] = i * SKIP_COST
  for (let j = 1; j <= m; j++) dp[0][j] = j * SKIP_COST
  for (let i = 1; i <= n; i++) {
    for (let j = 1; j <= m; j++) {
      const matchCost = dp[i - 1][j - 1] + strokeDistance(drawn[i - 1], reference[j - 1])
      const insertCost = dp[i - 1][j] + SKIP_COST // drawn[i-1] no corresponde a nada real
      const deleteCost = dp[i][j - 1] + SKIP_COST // reference[j-1] no se dibujo
      dp[i][j] = Math.min(matchCost, insertCost, deleteCost)
    }
  }
  const pairs = []
  let i = n
  let j = m
  while (i > 0 || j > 0) {
    if (i > 0 && j > 0 && dp[i][j] === dp[i - 1][j - 1] + strokeDistance(drawn[i - 1], reference[j - 1])) {
      pairs.push({ drawnIdx: i - 1, refIdx: j - 1 })
      i--
      j--
    } else if (i > 0 && dp[i][j] === dp[i - 1][j] + SKIP_COST) {
      pairs.push({ drawnIdx: i - 1, refIdx: null })
      i--
    } else {
      pairs.push({ drawnIdx: null, refIdx: j - 1 })
      j--
    }
  }
  return pairs.reverse()
}

/** Califica un trazado contra los trazos reales de un glifo. Alinea con
 * alignStrokes() en vez de emparejar por indice fijo, y penaliza cada
 * trazo que quedo sin pareja (saltado, de sobra o en mal orden, que SI
 * importa para aprender a escribir bien), pero no deja que un salto
 * tumbe la comparacion de todo lo que sigue. */
export function scoreTracing(drawnRawStrokes, referenceStrokes) {
  const drawn = normalizeDrawnStrokes(drawnRawStrokes)
  const pairs = alignStrokes(drawn, referenceStrokes)
  const perStroke = new Array(drawn.length).fill(0)
  const matchedScores = []
  for (const p of pairs) {
    if (p.drawnIdx == null) continue // trazo real sin trazo dibujado correspondiente
    if (p.refIdx == null) continue // trazo dibujado extra: se deja en 0 (rojo)
    const d = strokeDistance(drawn[p.drawnIdx], referenceStrokes[p.refIdx])
    const score = distanceToScore(d)
    perStroke[p.drawnIdx] = score
    matchedScores.push(score)
  }
  // Cuentan los de sobra y los faltantes por separado: un trazo en mal orden
  // es uno de cada uno, y con solo la diferencia de cantidad salía gratis.
  const unmatched = drawn.length + referenceStrokes.length - 2 * matchedScores.length
  const penalty = Math.min(40, unmatched * 15)
  const base = matchedScores.length ? matchedScores.reduce((a, b) => a + b, 0) / matchedScores.length : 0
  const overall = Math.max(0, Math.round(base - penalty))
  return { overall, perStroke, drawnCount: drawn.length, referenceCount: referenceStrokes.length }
}
