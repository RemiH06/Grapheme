import { useEffect, useRef, useState } from 'react'
import { fetchNote, saveNote } from '../api/client'

const SAVE_DELAY = 650

/** Nota personal de un nodo: carga al seleccionar, guarda con debounce. */
export function useNotes(glyph) {
  const [text, setText] = useState('')
  const [status, setStatus] = useState('')
  const timer = useRef(null)
  const pending = useRef(null) // guardado que aún espera

  useEffect(() => {
    setText('')
    setStatus('')
    if (!glyph) return
    let cancelled = false
    fetchNote(glyph).then((note) => {
      if (!cancelled) setText(note.text || '')
    })
    return () => {
      cancelled = true
      clearTimeout(timer.current)
      pending.current?.() // salir de la ficha no pierde lo último escrito
    }
  }, [glyph])

  function onChange(value) {
    setText(value)
    setStatus('Escribiendo...')
    clearTimeout(timer.current)
    pending.current = async () => {
      pending.current = null
      try {
        await saveNote(glyph, value)
        setStatus(value ? 'Guardado' : 'Nota borrada')
      } catch {
        setStatus('No se pudo guardar')
      }
    }
    timer.current = setTimeout(() => pending.current?.(), SAVE_DELAY)
  }

  return { text, status, onChange }
}
