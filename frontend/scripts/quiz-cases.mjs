// Genera los casos que obligan a la app de Android a calificar el
// significado igual que la web. Correr tras cambiar utils/quiz.js:
//   node frontend/scripts/quiz-cases.mjs
import { readFileSync, writeFileSync } from 'node:fs'
import { checkMeaning } from '../src/utils/quiz.js'

const root = new URL('../../', import.meta.url)
const graph = JSON.parse(readFileSync(new URL('backend/app/data/graph_data.json', root), 'utf8'))
const meanings = [...graph.radicals, ...graph.characters].map((n) => n.meaning).filter(Boolean)

const cases = [['', 'tree'], ['a', 'a'], ['CAFÉ', 'cafe'], ['cafe', 'café; tea'], ['tree', null]]
for (let i = 0; i < meanings.length; i += 41) {
  const m = meanings[i]
  const words = m.split(/[;,/ ]+/)
  cases.push([m, m], [` ${words[0].toUpperCase()} `, m], [words[words.length - 1].slice(0, 3), m], [meanings[(i + 7) % meanings.length], m])
}
const out = cases.map(([answer, meaning]) => [answer, meaning, checkMeaning(answer, meaning)])
writeFileSync(new URL('android/app/src/test/resources/quiz_cases.json', root), JSON.stringify(out))
console.log(`${out.length} casos, ${out.filter((c) => c[2]).length} correctos`)
