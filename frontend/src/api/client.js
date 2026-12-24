const BASE = '/api'

async function req(path, options) {
  const res = await fetch(BASE + path, options)
  if (!res.ok) throw new Error(`${options?.method || 'GET'} ${path} -> ${res.status}`)
  return res.json()
}

export function fetchGraph() {
  return req('/graph')
}

// `personal` es false en la versión pública, que no tiene notas ni estudio.
export const session = { personal: true }

export async function loadConfig() {
  Object.assign(session, await req('/config'))
}

export function fetchRecognizer() {
  return req('/recognizer')
}

export function fetchStrokes() {
  return req('/strokes')
}

export function fetchAllNotes() {
  return req('/notes')
}

// Notas y estudio se guardan por glifo: los ids de nodo cambian al regenerar el grafo.
export function fetchNote(glyph) {
  return req(`/notes/${encodeURIComponent(glyph)}`)
}

export function saveNote(glyph, text) {
  return req(`/notes/${encodeURIComponent(glyph)}`, {
    method: 'PUT',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ text }),
  })
}

// ---- lista de estudio + repeticion espaciada ----

export function fetchStudyState(glyph) {
  return req(`/study/${encodeURIComponent(glyph)}`)
}

export function fetchDueCards() {
  return req('/study/due')
}

export function fetchStudyList() {
  return req('/study/list')
}

export function addToStudy(glyph) {
  return req(`/study/${encodeURIComponent(glyph)}`, { method: 'POST' })
}

export function addManyToStudy(glyphs) {
  return req('/study/add-many', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ glyphs }),
  })
}

export function removeFromStudy(glyph) {
  return req(`/study/${encodeURIComponent(glyph)}`, { method: 'DELETE' })
}

export function reviewCard(glyph, grade) {
  return req(`/study/${encodeURIComponent(glyph)}/review`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ grade }),
  })
}

// ---- curacion manual de componentes de radicales (herramienta local) ----

export function fetchAdminRadicals() {
  return req('/admin/radicals')
}

export function saveRadicalComponents(glyph, components) {
  return req(`/admin/radical-components/${encodeURIComponent(glyph)}`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ components }),
  })
}

export function clearRadicalComponents(glyph) {
  return req(`/admin/radical-components/${encodeURIComponent(glyph)}`, { method: 'DELETE' })
}

export function fetchAdminAuxiliares() {
  return req('/admin/auxiliares')
}

export function fetchAdminStrokes() {
  return req('/admin/strokes')
}

export function fetchAdminKanji() {
  return req('/admin/kanji')
}

export function saveStrokeDerivation(glyph, derivesFrom) {
  return req(`/admin/stroke-derivation/${encodeURIComponent(glyph)}`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ derivesFrom }),
  })
}
