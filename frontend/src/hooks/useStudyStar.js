import { useEffect, useState } from 'react'
import { addToStudy, fetchStudyState, removeFromStudy } from '../api/client'

/** Estrella de "en mi lista de estudio" para un solo nodo. */
export function useStudyStar(glyph) {
  const [inStudy, setInStudy] = useState(false)

  useEffect(() => {
    if (!glyph) return
    let cancelled = false
    fetchStudyState(glyph).then((s) => {
      if (!cancelled) setInStudy(!!s && s.in_study !== false)
    })
    return () => {
      cancelled = true
    }
  }, [glyph])

  async function toggle() {
    if (inStudy) {
      setInStudy(false)
      await removeFromStudy(glyph)
    } else {
      setInStudy(true)
      await addToStudy(glyph)
    }
  }

  return { inStudy, toggle }
}
