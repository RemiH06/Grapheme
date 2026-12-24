import { useEffect, useState } from 'react'
import { fetchRecognizer } from '../api/client'
import { buildRecognizer } from '../utils/recognizer'

let loading = null // una sola carga por visita, sin importar cuántas veces se abra

/** Plantillas del identificador; se piden la primera vez que `active` es true. */
export function useRecognizer(active) {
  const [state, setState] = useState({ templates: null, error: false })

  useEffect(() => {
    if (!active || state.templates) return
    loading ??= fetchRecognizer().then((data) => buildRecognizer(data))
    let alive = true
    loading
      .then((templates) => alive && setState({ templates, error: false }))
      .catch(() => {
        loading = null // para poder reintentar al volver a abrir
        if (alive) setState({ templates: null, error: true })
      })
    return () => {
      alive = false
    }
  }, [active, state.templates])

  return state
}
