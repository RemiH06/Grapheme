"""
API de Grapheme.

Sirve el grafo estatico (radicales, caracteres compuestos, aristas,
generado por data/build_dataset.py a partir de Pictograms.xlsx) y las
notas personales por nodo, guardadas en SQLite. Si existe el frontend
compilado (frontend/dist), tambien lo sirve: asi en frambuesa-yi todo
sale por una sola direccion.

Variables de entorno:
    GRAPHEME_DB       ruta de notes.db (default: backend/app/data/notes.db)
    GRAPHEME_PUBLIC=1 version para internet: sin notas ni estudio, y sin abrir
                      la base. No se puede combinar con GRAPHEME_ADMIN.
    GRAPHEME_ADMIN=1  activa /api/admin/* (curacion) y /docs. Solo en desarrollo.

Ejecutar:
    cd backend
    pip install -r requirements.txt
    uvicorn app.main:app --reload --port 8055

Docs interactivas (con GRAPHEME_ADMIN=1): http://localhost:8055/docs
"""
import json
import os
from datetime import date
from pathlib import Path

from fastapi import APIRouter, FastAPI, HTTPException, Request
from fastapi.middleware.gzip import GZipMiddleware
from fastapi.responses import FileResponse, JSONResponse, Response
from fastapi.staticfiles import StaticFiles
from pydantic import BaseModel, Field

from . import db

DATA_PATH = Path(__file__).resolve().parent / "data" / "graph_data.json"
STROKES_PATH = Path(__file__).resolve().parent / "data" / "strokes.json"
_ROOT = Path(__file__).resolve().parent.parent.parent
_DATA_DIR = _ROOT / "data"
DIST_PATH = _ROOT / "frontend" / "dist"
RECOGNIZER_PATH = Path(__file__).resolve().parent / "data" / "recognizer.json"
ADMIN = os.environ.get("GRAPHEME_ADMIN") == "1"
PUBLIC = os.environ.get("GRAPHEME_PUBLIC") == "1"
if ADMIN and PUBLIC:
    raise RuntimeError("GRAPHEME_ADMIN y GRAPHEME_PUBLIC no van juntos: la curacion quedaria en internet")
MANUAL_COMPONENTS_PATH = _DATA_DIR / "radical_components_manual.json"
STROKE_DERIVATION_PATH = _DATA_DIR / "stroke_derivation_manual.json"

# Los del bloque oficial "CJK Strokes" (U+31C0-U+31E5) que ya NO
# duplican a un radical existente (unica fuente de verdad para esta
# lista: el frontend la consume via GET /admin/strokes, no tiene su
# propia copia). Excluidos hasta ahora, todos por duplicar visualmente
# un radical de un solo trazo: ㇐=一, ㇑=｜, ㇔=丶, ㇒=ノ, ㇚=亅 (horizontal,
# vertical, punto, diagonal-izquierda, gancho vertical), y ㇠=乙 (HXWG,
# el mismo doblez compuesto que 乙 -- confirmado visualmente).
CJK_STROKES = [
    '㇀', '㇁', '㇂', '㇃', '㇄', '㇅', '㇆', '㇇', '㇈', '㇉', '㇊', '㇋', '㇌', '㇍', '㇎', '㇏',
    '㇓', '㇕', '㇖', '㇗', '㇘', '㇙', '㇛', '㇜', '㇝', '㇞', '㇟',
    '㇡', '㇢', '㇣', '㇤', '㇥',
]

app = FastAPI(
    title="Grapheme API",
    description="Grafo de radicales kanji/hanzi y notas personales por nodo",
    version="1.0.0",
    docs_url="/docs" if ADMIN else None,
    redoc_url=None,
    openapi_url="/openapi.json" if ADMIN else None,
)
api = APIRouter(prefix="/api")
personal = APIRouter(prefix="/api")  # notas y estudio: nunca en la version publica
admin = APIRouter(prefix="/api/admin")

CSP = (
    "default-src 'self'; style-src 'self' 'unsafe-inline' https://fonts.bunny.net; "
    "font-src https://fonts.bunny.net; img-src 'self' data:; object-src 'none'; "
    "base-uri 'none'; form-action 'none'; frame-ancestors 'none'"
)

app.add_middleware(GZipMiddleware, minimum_size=1024, compresslevel=5)


@app.middleware("http")
async def protect(request, call_next):
    # No hay login (solo se ve en la tailnet), asi que otra pagina abierta
    # en el mismo navegador podria mandar escrituras. El navegador declara
    # el origen en Sec-Fetch-Site; un cliente que no es navegador no lo manda.
    if request.method not in ("GET", "HEAD") and request.headers.get(
        "sec-fetch-site", "same-origin"
    ) not in ("same-origin", "none"):
        return JSONResponse({"detail": "origen no permitido"}, status_code=403)
    response = await call_next(request)
    # no-cache = guardar pero revalidar: tras un despliegue no queda una version vieja
    response.headers["Cache-Control"] = "no-cache"
    response.headers["X-Content-Type-Options"] = "nosniff"
    response.headers["X-Frame-Options"] = "DENY"
    response.headers["Referrer-Policy"] = "no-referrer"
    if not ADMIN:  # /docs carga su interfaz de otro sitio
        response.headers["Content-Security-Policy"] = CSP
    if PUBLIC:
        response.headers["Strict-Transport-Security"] = "max-age=31536000"
    return response


_graph_cache = None


@app.on_event("startup")
def startup():
    if not PUBLIC:
        db.init_db()
    global _graph_cache
    if not DATA_PATH.exists():
        raise RuntimeError(
            f"No se encontro {DATA_PATH}. Corre 'python data/build_dataset.py' "
            "desde la raiz del proyecto antes de levantar la API."
        )
    if ADMIN:  # solo la curacion consulta el grafo; /graph manda el archivo tal cual
        with open(DATA_PATH, encoding="utf-8") as f:
            _graph_cache = json.load(f)


@api.get("/health")
def health():
    if not PUBLIC:
        db.list_due()  # falla si la base no se puede leer
    return {"status": "ok"}


@api.get("/config")
def config():
    """Le dice al frontend si hay notas y estudio en esta instancia."""
    return {"personal": not PUBLIC}


def _send_file(request, path):
    """Manda el JSON completo, o 304 si el navegador ya tiene esta version."""
    response = FileResponse(path, media_type="application/json", stat_result=path.stat())
    etag = response.headers["etag"]
    if request.headers.get("if-none-match", "").removeprefix("W/") == etag:
        return Response(status_code=304, headers={"etag": etag})
    return response


@api.get("/graph")
def get_graph(request: Request):
    """Radicales + caracteres compuestos + componentes fonéticos + aristas."""
    return _send_file(request, DATA_PATH)


@api.get("/strokes")
def get_strokes(request: Request):
    """Trazos reales (KanjiVG) por glifo del catalogo: {glifo: [[[x,y]x12] x trazos]},
    normalizados a un cuadrado 0-1 compartido por todo el glifo. Solo cubre
    los glifos que KanjiVG tiene (ver data/build_strokes.py); un glifo
    ausente aqui no tiene datos de trazo reales, no se debe inventar."""
    if not STROKES_PATH.exists():
        return {}
    return _send_file(request, STROKES_PATH)


@api.get("/recognizer")
def get_recognizer(request: Request):
    """Plantillas del identificador de escritura a mano (ver data/build_recognizer.py)."""
    return _send_file(request, RECOGNIZER_PATH)


class NoteIn(BaseModel):
    text: str


@personal.get("/notes")
def notes_list():
    """Todas las notas no vacias, mas recientes primero (la 'bóveda')."""
    return db.list_notes()


@personal.get("/notes/{glyph}")
def notes_get(glyph: str):
    note = db.get_note(glyph)
    if note is None:
        return {"glyph": glyph, "text": "", "updated_at": None}
    return note


@personal.put("/notes/{glyph}")
def notes_put(glyph: str, body: NoteIn):
    return db.upsert_note(glyph, body.text)


# ---------------------------------------------------------------------------
# Lista de estudio + repeticion espaciada. `today` es la fecha del
# navegador: la de la Pi puede ser otra si se estudia desde otro huso.
# ---------------------------------------------------------------------------
class StudyAddManyIn(BaseModel):
    glyphs: list[str]


class ReviewIn(BaseModel):
    grade: int  # 0 otra vez, 1 dificil, 2 bien, 3 facil


@personal.get("/study/list")
def study_list():
    """Todos los nodos en la lista de estudio, con su estado SM-2."""
    return db.list_study_list()


@personal.get("/study/due")
def study_due(today: date | None = None):
    """Los que ya tocan repasar hoy (next_review <= hoy)."""
    return db.list_due(today)


@personal.get("/study/{glyph}")
def study_get(glyph: str):
    srs = db.get_srs(glyph)
    return srs or {"glyph": glyph, "in_study": False}


@personal.post("/study/add-many")
def study_add_many(body: StudyAddManyIn, today: date | None = None):
    # declarada ANTES de /study/{glyph}: FastAPI matchea rutas en orden
    # de declaracion, asi que si esto fuera despues, "add-many" se leeria
    # como un glifo y nunca llegaria aqui.
    db.add_many_to_study(body.glyphs, today)
    return {"added": len(body.glyphs)}


@personal.post("/study/{glyph}")
def study_add(glyph: str, today: date | None = None):
    db.add_many_to_study([glyph], today)
    return db.get_srs(glyph)


@personal.delete("/study/{glyph}")
def study_remove(glyph: str):
    db.remove_from_study(glyph)
    return {"ok": True}


@personal.post("/study/{glyph}/review")
def study_review(glyph: str, body: ReviewIn, today: date | None = None):
    if body.grade not in (0, 1, 2, 3):
        raise HTTPException(status_code=422, detail="grade debe ser 0, 1, 2 o 3")
    return db.record_review(glyph, body.grade, today)


class SyncNote(BaseModel):
    glyph: str = Field(min_length=1, max_length=8)
    text: str
    changed_at: int = Field(ge=0)


class SyncCard(BaseModel):
    glyph: str = Field(min_length=1, max_length=8)
    ease: float = Field(ge=db.MIN_EASE, allow_inf_nan=False)
    interval_days: float = Field(ge=0, allow_inf_nan=False)
    reps: int = Field(ge=0)
    next_review: date
    last_reviewed: date | None
    added_at: date
    deleted: bool
    changed_at: int = Field(ge=0)


class SyncIn(BaseModel):
    notes: list[SyncNote]
    srs: list[SyncCard]


@personal.post("/sync")
def sync(body: SyncIn):
    """La app manda todas sus notas y repasos, y recibe como quedaron."""
    data = body.model_dump(mode="json")  # fechas como texto, igual que en la base
    return db.sync(data["notes"], data["srs"])


# ---------------------------------------------------------------------------
# Curacion manual de componentes de radicales (herramienta local, no para
# el usuario final: ver frontend/src/components/RadicalCurator.jsx, montada
# en /?curate=radicals). Guarda en data/radical_components_manual.json, que
# data/build_dataset.py lee en la siguiente corrida para reemplazar la
# descomposicion automatica de ese radical (ver seccion 11 de
# docs/METODOLOGIA.md: la fuente etimologica marca 111 de los 242 radicales
# como "pictograficos" y por eso atomicos, correcto para la mayoria pero no
# para todos, y no hay forma automatica de distinguir los dos casos).
# ---------------------------------------------------------------------------
def _nodes_by_id():
    by_id = {}
    for coll in ("radicals", "characters", "extras"):
        for n in _graph_cache.get(coll, []):
            by_id[n["id"]] = n
    return by_id


def _load_manual_components():
    if not MANUAL_COMPONENTS_PATH.exists():
        return {}
    with open(MANUAL_COMPONENTS_PATH, encoding="utf-8") as f:
        return json.load(f)


def _save_manual_components(data):
    MANUAL_COMPONENTS_PATH.parent.mkdir(parents=True, exist_ok=True)
    with open(MANUAL_COMPONENTS_PATH, "w", encoding="utf-8") as f:
        json.dump(data, f, ensure_ascii=False, indent=2, sort_keys=True)


@admin.get("/radicals")
def admin_radicals():
    """Los 242 radicales con sus componentes actuales (automaticos o ya
    curados a mano) y la entrada manual guardada, si existe (None = no
    revisado todavia; lista vacia = revisado y confirmado atomico)."""
    by_id = _nodes_by_id()
    manual = _load_manual_components()
    out = []
    for r in _graph_cache.get("radicals", []):
        comp_edges = [e for e in _graph_cache["edges"] if e["to"] == r["id"]]
        components = [
            {"id": other["id"], "glyph": other["glyph"], "role": e["role"]}
            for e in comp_edges
            if (other := by_id.get(e["from"]))
        ]
        out.append({
            "id": r["id"],
            "glyph": r["glyph"],
            "meaning": r["meaning"],
            "strokeCount": r["strokeCount"],
            "components": components,
            "manual": manual.get(r["glyph"]),
        })
    return out


class RadicalComponentsIn(BaseModel):
    components: list[str]


@admin.post("/radical-components/{glyph}")
def admin_set_radical_components(glyph: str, body: RadicalComponentsIn):
    manual = _load_manual_components()
    manual[glyph] = body.components
    _save_manual_components(manual)
    return {"glyph": glyph, "components": body.components}


@admin.delete("/radical-components/{glyph}")
def admin_clear_radical_components(glyph: str):
    manual = _load_manual_components()
    manual.pop(glyph, None)
    _save_manual_components(manual)
    return {"ok": True}


@admin.get("/auxiliares")
def admin_auxiliares():
    """Los nodos 'extra' que son componentes reales sin pronunciacion y
    fuera de los 242 (todos menos los 4 'isExample', que si tienen
    pronunciacion real: esos no son auxiliares, son ejemplos ilustrativos
    de radicales aislados, ver seccion 4.1 de docs/METODOLOGIA.md).
    Reusa /admin/radical-components/{glyph} para editar sus componentes
    (ya soporta cualquier glifo, no solo los 242, desde la seccion 11)."""
    by_id = _nodes_by_id()
    manual = _load_manual_components()
    out = []
    for x in _graph_cache.get("extras", []):
        if x.get("isExample") or x.get("pinyin"):
            continue
        comp_edges = [e for e in _graph_cache["edges"] if e["to"] == x["id"]]
        components = [
            {"id": other["id"], "glyph": other["glyph"], "role": e["role"]}
            for e in comp_edges
            if (other := by_id.get(e["from"]))
        ]
        out.append({
            "id": x["id"],
            "glyph": x["glyph"],
            "meaning": None,
            "strokeCount": None,
            "components": components,
            "manual": manual.get(x["glyph"]),
        })
    return out


def _load_stroke_derivations():
    if not STROKE_DERIVATION_PATH.exists():
        return {}
    with open(STROKE_DERIVATION_PATH, encoding="utf-8") as f:
        return json.load(f)


def _save_stroke_derivations(data):
    STROKE_DERIVATION_PATH.parent.mkdir(parents=True, exist_ok=True)
    with open(STROKE_DERIVATION_PATH, "w", encoding="utf-8") as f:
        json.dump(data, f, ensure_ascii=False, indent=2, sort_keys=True)


@admin.get("/strokes")
def admin_strokes():
    """Los 33 trazos del bloque oficial CJK Strokes (ver CJK_STROKES
    arriba), con el radical del que ya se dijo que derivan, si existe."""
    derivations = _load_stroke_derivations()
    return [{"glyph": g, "derivesFrom": derivations.get(g)} for g in CJK_STROKES]


class StrokeDerivationIn(BaseModel):
    derivesFrom: str | None = None


@admin.post("/stroke-derivation/{glyph}")
def admin_set_stroke_derivation(glyph: str, body: StrokeDerivationIn):
    derivations = _load_stroke_derivations()
    if body.derivesFrom:
        derivations[glyph] = body.derivesFrom
    else:
        derivations.pop(glyph, None)
    _save_stroke_derivations(derivations)
    return {"glyph": glyph, "derivesFrom": body.derivesFrom}


@admin.get("/kanji")
def admin_kanji():
    """Los 3668 caracteres del catalogo (jouyou+HSK), solo lo minimo
    para ofrecerlos como opcion en el buscador de componentes -- a
    veces la descomposicion real de un radical/auxiliar SI es un kanji
    completo, no solo otro radical (ej. 巷 usa 共, que ni es de los 242
    ni es un auxiliar sin pronunciacion: es un caracter real). No se
    revisan/editan aqui, solo se listan para poder elegirlos."""
    return [
        {"id": c["id"], "glyph": c["glyph"], "meaning": c["meaning"]}
        for c in _graph_cache.get("characters", [])
    ]


app.include_router(api)
if not PUBLIC:
    app.include_router(personal)
if ADMIN:
    app.include_router(admin)
# Al final: "/" atrapa todo lo que no sea de la API.
if DIST_PATH.exists():
    app.mount("/", StaticFiles(directory=DIST_PATH, html=True), name="web")
