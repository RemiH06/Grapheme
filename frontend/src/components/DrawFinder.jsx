import { useEffect, useRef, useState } from 'react'
import { KIND_LABEL } from '../graph/constants'
import { useRecognizer } from '../hooks/useRecognizer'
import { recognize } from '../utils/recognizer'
import DrawCanvas from './DrawCanvas'
import { CloseIcon, PencilIcon } from './icons'

const MAX_WITH_PIECE = 40

/** Piezas por las que vale la pena filtrar: el mejor candidato (quizá
 * solo se dibujó esa parte) y las piezas de los dos primeros. Se omiten
 * los trazos sueltos, que están en casi todo. */
function piecesFrom(results, nodesByGlyph, nodesById, adjacency) {
  const found = new Map()
  const add = (n) => {
    if (n && n.strokeCount !== 1 && adjacency.get(n.id).some((c) => c.direction === 'owner')) found.set(n.glyph, n)
  }
  results.slice(0, 2).forEach((r, i) => {
    const n = nodesByGlyph.get(r.node)
    if (!n) return
    if (i === 0) add(n)
    adjacency.get(n.id).forEach((c) => c.direction === 'component' && add(nodesById.get(c.id)))
  })
  return [...found.values()].slice(0, 6)
}

/** Dibujar para encontrar: reconoce lo dibujado al levantar la pluma y,
 * si solo se recuerda una parte, lista los caracteres que la contienen. */
export default function DrawFinder({ open, onClose, nodesById, nodesByGlyph, adjacency, onSelect }) {
  const canvasRef = useRef(null)
  const { templates, error } = useRecognizer(open)
  const [strokes, setStrokes] = useState([])
  const [piece, setPiece] = useState(null)
  const [results, setResults] = useState([])

  useEffect(() => {
    if (!open) {
      setStrokes([])
      setPiece(null)
    }
  }, [open])

  useEffect(() => {
    setResults(templates ? recognize(templates, strokes) : [])
    setPiece(null)
  }, [templates, strokes])

  // Ctrl/Cmd+Z para deshacer, Backspace/Delete para borrar todo -- solo
  // mientras este modal esta abierto, y sin input de texto de por medio
  // (es puro dibujo) asi que no hay conflicto con atajos nativos.
  useEffect(() => {
    if (!open) return
    function onKeyDown(e) {
      if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === 'z') {
        e.preventDefault()
        canvasRef.current?.undo()
      } else if (e.key === 'Backspace' || e.key === 'Delete') {
        e.preventDefault()
        canvasRef.current?.clear()
      }
    }
    window.addEventListener('keydown', onKeyDown)
    return () => window.removeEventListener('keydown', onKeyDown)
  }, [open])

  if (!open) return null

  const pieces = piecesFrom(results, nodesByGlyph, nodesById, adjacency)

  function withPiece() {
    const owners = adjacency.get(piece.id).filter((c) => c.direction === 'owner').map((c) => nodesById.get(c.id))
    const unique = [...new Set(owners)]
    // Si lo dibujado es la pieza misma, parecerse a ella no ordena nada: van los más usados primero
    if (piece.glyph === results[0]?.node) {
      const use = (n) => Math.max(n.freqJa || 0, n.freqZh || 0)
      return unique.sort((a, b) => use(b) - use(a)).slice(0, MAX_WITH_PIECE)
    }
    const glyphs = new Set(unique.map((n) => n.glyph))
    return recognize(templates.filter((t) => glyphs.has(t.node)), strokes, MAX_WITH_PIECE).map((r) =>
      nodesByGlyph.get(r.node),
    )
  }

  const rows = piece
    ? withPiece().map((n) => ({ n, glyph: n.glyph }))
    : results.map((r) => ({ n: nodesByGlyph.get(r.node), glyph: r.glyph, share: r.share }))

  return (
    <div className="modal-backdrop open" onClick={(e) => e.target === e.currentTarget && onClose()}>
      <div className="modal draw-finder-modal">
        <div className="modal-head">
          <h2>
            <PencilIcon size={17} /> Encontrar por dibujo
          </h2>
          <button className="panel-close" aria-label="Cerrar" onClick={onClose}>
            <CloseIcon />
          </button>
        </div>
        <div className="study-body">
          <DrawCanvas ref={canvasRef} onChange={setStrokes} />
          <div className="draw-tools">
            <button className="draw-tool-btn" onClick={() => canvasRef.current?.undo()} title="Deshacer (Ctrl+Z)">
              Deshacer <kbd>Ctrl+Z</kbd>
            </button>
            <button className="draw-tool-btn" onClick={() => canvasRef.current?.clear()} title="Borrar todo (Retroceso)">
              Borrar <kbd>⌫</kbd>
            </button>
          </div>

          {error && <div className="draw-missing">No se pudo cargar el identificador. Recarga la página.</div>}
          {!error && !templates && <div className="draw-missing">Preparando el identificador...</div>}
          {templates && !strokes.length && (
            <div className="draw-missing">Dibuja un carácter, o solo la parte que recuerdas.</div>
          )}

          {pieces.length > 0 && (
            <div className="piece-filter">
              <span>Que contenga</span>
              {pieces.map((p) => (
                <button
                  key={p.glyph}
                  className={piece?.glyph === p.glyph ? 'active' : ''}
                  aria-pressed={piece?.glyph === p.glyph}
                  title={p.meaning || undefined}
                  onClick={() => setPiece(piece?.glyph === p.glyph ? null : p)}
                >
                  {p.glyph}
                </button>
              ))}
            </div>
          )}

          {rows.length > 0 && (
            <div className="conn-list" style={{ width: '100%' }}>
              {rows.map(({ n, glyph, share }) => (
                <button
                  className="conn-item"
                  key={n.glyph}
                  onClick={() => {
                    onSelect(n.id)
                    onClose()
                  }}
                >
                  <span className="g">{glyph}</span>
                  <span className="info">
                    <div className="m">
                      {glyph !== n.glyph && `forma de ${n.glyph} · `}
                      {n.meaning || KIND_LABEL[n.kind]}
                    </div>
                    <div className="r">{[n.onyomi, n.kunyomi, n.pinyin].filter(Boolean).join(' · ')}</div>
                  </span>
                  {share >= 0.01 && <span className="role-tag">{Math.round(share * 100)} %</span>}
                </button>
              ))}
            </div>
          )}
        </div>
      </div>
    </div>
  )
}
