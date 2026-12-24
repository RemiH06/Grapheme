// Genera los casos que obligan a la app de Android a reconocer igual que
// la web: dibujos deformados a partir de las plantillas, con lo que
// responde recognizer.js. Correr tras cambiar el identificador o sus datos:
//   node frontend/scripts/recognizer-cases.mjs
import { readFileSync, writeFileSync } from 'node:fs'
import { buildRecognizer, recognize } from '../src/utils/recognizer.js'

const root = new URL('../../', import.meta.url)
const data = JSON.parse(readFileSync(new URL('backend/app/data/recognizer.json', root), 'utf8'))
const templates = await buildRecognizer(data, async () => {})

let seed = 20261224
const random = () => (seed = (seed * 48271) % 2147483647) / 2147483647
const noise = (size) => (random() + random() - 1) * size

function deform(flat, dx, dy) {
  return flat.map((v, i) => Math.round((v + (i % 2 ? dy : dx) + noise(6)) * 10) / 10)
}

const cases = []
for (let i = 0; i < data.length; i += 177) {
  const strokes = data[i][2].map((s) => deform(s, noise(16), noise(16)))
  // en uno de cada tres, el primer trazo va ligado con el segundo
  if (i % 3 === 0 && strokes.length > 2) strokes.splice(0, 2, [...strokes[0], ...strokes[1]])
  const points = strokes.map((s) => s.reduce((o, v, k) => (k % 2 ? o[o.length - 1].push(v) : o.push([v]), o), []))
  const found = recognize(templates, points)
  cases.push({ strokes, nodes: found.map((r) => r.node), share: Math.round(found[0].share * 1e4) / 1e4 })
}
writeFileSync(new URL('android/app/src/test/resources/recognizer_cases.json', root), JSON.stringify(cases))
console.log(`${cases.length} casos`)
