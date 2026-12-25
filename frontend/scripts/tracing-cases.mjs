// Genera los casos que obligan a la app de Android a calificar un trazado
// igual que la web. Correr tras cambiar scoreTracing() o strokes.json:
//   node frontend/scripts/tracing-cases.mjs
import { readFileSync, writeFileSync } from 'node:fs'
import { scoreTracing } from '../src/utils/strokeMatch.js'

const root = new URL('../../', import.meta.url)
const data = JSON.parse(readFileSync(new URL('backend/app/data/strokes.json', root), 'utf8'))

let seed = 20261224
const random = () => (seed = (seed * 48271) % 2147483647) / 2147483647
const noise = (size) => (random() + random() - 1) * size

// Lo que le pasa a un trazado real, además del pulso
const KINDS = {
  bien: (s) => s,
  partido: (s) => [s[0].slice(0, 6), s[0].slice(5), ...s.slice(1)],
  faltante: (s) => s.slice(0, -1),
  desorden: (s) => [...s].reverse(),
  dosInvertidos: (s) => (s[1] ? [s[1], s[0], ...s.slice(2)] : s),
  alReves: (s) => s.map((t) => [...t].reverse()),
  otro: (s, i, all) => all[(i + 1) % all.length][1],
}

const cases = []
const all = Object.entries(data).filter((_, i) => i % 149 === 0)
all.forEach(([glyph, reference], i) => {
  for (const [kind, change] of Object.entries(KINDS)) {
    const size = 0.02 + random() * 0.15
    const drawn = change(reference, i, all).map((s) => {
      const [dx, dy] = [noise(size), noise(size)]
      return s.map(([x, y]) => [x + dx + noise(size / 3), y + dy + noise(size / 3)].map((v) => Math.round(v * 1e3) / 1e3))
    })
    const { overall, perStroke } = scoreTracing(drawn, reference)
    cases.push({ glyph, kind, strokes: drawn.map((s) => s.flat()), overall, perStroke })
  }
})
writeFileSync(new URL('android/app/src/test/resources/tracing_cases.json', root), JSON.stringify(cases))
for (const kind of Object.keys(KINDS)) {
  const own = cases.filter((c) => c.kind === kind)
  console.log(kind, own.length, 'promedio', Math.round(own.reduce((a, c) => a + c.overall, 0) / own.length))
}
