"""
Almacen de notas personales y de progreso de estudio por nodo (radical,
kanji/hanzi o componente).

Un archivo SQLite en disco (backend/app/data/notes.db), sin servidor de
base de datos aparte: el dataset del grafo es estatico (viene de
graph_data.json) y lo unico que de verdad necesita persistencia es lo
que el usuario escribe y su progreso de repaso.

La clave es el GLIFO, no el id del nodo: los ids (r014, c03417, x0052) son
posicionales y se recorren cuando build_dataset.py agrega o quita nodos,
asi que una nota guardada por id terminaba pegada a otro caracter.

Sincronizacion con la app de Android (ver sync()): cada fila lleva
changed_at, el momento del cambio en ms UTC, y gana el mas reciente. Por
eso nada se elimina: una nota borrada queda con texto vacio y un repaso
quitado queda con deleted=1; si no, el otro lado los volveria a subir.
"""
import os
import sqlite3
import time
from datetime import date, datetime, timezone
from pathlib import Path

DB_PATH = Path(os.environ.get("GRAPHEME_DB") or Path(__file__).resolve().parent / "data" / "notes.db")

# SM-2 simplificado (4 niveles en vez de la escala 0-5 original de
# SuperMemo): 0=otra vez, 1=dificil, 2=bien, 3=facil.
MIN_EASE = 1.3
DEFAULT_EASE = 2.5


def get_connection():
    DB_PATH.parent.mkdir(parents=True, exist_ok=True)
    conn = sqlite3.connect(DB_PATH)
    conn.row_factory = sqlite3.Row
    return conn


def _stamp(previous=0):
    """Momento de un cambio nuevo. Nunca queda antes que el que reemplaza,
    aunque el reloj de alguno de los lados este atrasado."""
    return max(int(time.time() * 1000), (previous or 0) + 1)


def _add_sync_columns(conn):
    """Bases creadas antes de la sincronizacion (2026-12-24)."""
    def columns(table):
        return {r["name"] for r in conn.execute(f"PRAGMA table_info({table})")}

    if "changed_at" not in columns("notes"):
        conn.execute("ALTER TABLE notes ADD COLUMN changed_at INTEGER NOT NULL DEFAULT 0")
        conn.execute("UPDATE notes SET changed_at = CAST(strftime('%s', updated_at) AS INTEGER) * 1000")
    if "changed_at" not in columns("srs"):
        conn.execute("ALTER TABLE srs ADD COLUMN deleted INTEGER NOT NULL DEFAULT 0")
        conn.execute("ALTER TABLE srs ADD COLUMN changed_at INTEGER NOT NULL DEFAULT 0")
        conn.execute(
            "UPDATE srs SET changed_at = CAST(strftime('%s', COALESCE(last_reviewed, added_at)) AS INTEGER) * 1000"
        )


def init_db():
    conn = get_connection()
    conn.execute(
        """
        CREATE TABLE IF NOT EXISTS notes (
            glyph TEXT PRIMARY KEY,
            text TEXT NOT NULL DEFAULT '',
            updated_at TEXT NOT NULL
        )
        """
    )
    conn.execute(
        f"""
        CREATE TABLE IF NOT EXISTS srs (
            glyph TEXT PRIMARY KEY,
            ease REAL NOT NULL DEFAULT {DEFAULT_EASE},
            interval_days REAL NOT NULL DEFAULT 0,
            reps INTEGER NOT NULL DEFAULT 0,
            next_review TEXT NOT NULL,
            last_reviewed TEXT,
            added_at TEXT NOT NULL
        )
        """
    )
    _add_sync_columns(conn)
    conn.commit()
    conn.close()


def list_notes():
    conn = get_connection()
    rows = conn.execute(
        "SELECT glyph, text, updated_at FROM notes WHERE text != '' ORDER BY updated_at DESC"
    ).fetchall()
    conn.close()
    return [dict(r) for r in rows]


def get_note(glyph):
    conn = get_connection()
    row = conn.execute(
        "SELECT glyph, text, updated_at FROM notes WHERE glyph = ?", (glyph,)
    ).fetchone()
    conn.close()
    return dict(row) if row else None


def _put_note(conn, glyph, text, changed_at):
    updated_at = datetime.fromtimestamp(changed_at / 1000, timezone.utc).isoformat()
    conn.execute(
        "INSERT OR REPLACE INTO notes (glyph, text, updated_at, changed_at) VALUES (?, ?, ?, ?)",
        (glyph, text, updated_at, changed_at),
    )
    return {"glyph": glyph, "text": text, "updated_at": updated_at}


def upsert_note(glyph, text):
    conn = get_connection()
    row = conn.execute("SELECT changed_at FROM notes WHERE glyph = ?", (glyph,)).fetchone()
    note = _put_note(conn, glyph, text, _stamp(row and row["changed_at"]))
    conn.commit()
    conn.close()
    return note


# ---------------------------------------------------------------------------
# Lista de estudio + repeticion espaciada (SM-2 simplificado: 4 niveles en
# vez de la escala 0-5 original -- 0=otra vez, 1=dificil, 2=bien, 3=facil).
# ---------------------------------------------------------------------------
# today: la fecha de quien estudia, no la de la Pi (importa entre husos horarios).
SRS_COLUMNS = (
    "glyph", "ease", "interval_days", "reps", "next_review", "last_reviewed", "added_at", "deleted", "changed_at",
)


def _put_srs(conn, card):
    conn.execute(
        f"INSERT OR REPLACE INTO srs ({', '.join(SRS_COLUMNS)}) VALUES ({', '.join('?' * len(SRS_COLUMNS))})",
        [card[c] for c in SRS_COLUMNS],
    )


def _new_card(glyph, today):
    return {
        "glyph": glyph, "ease": DEFAULT_EASE, "interval_days": 0, "reps": 0, "next_review": today,
        "last_reviewed": None, "added_at": today, "deleted": 0, "changed_at": _stamp(),
    }


def add_many_to_study(glyphs, today=None):
    """Agrega a la lista de estudio sin reiniciar el progreso: ni el de uno
    que ya se repasa, ni el de uno que se habia quitado."""
    today = (today or date.today()).isoformat()
    conn = get_connection()
    for glyph in glyphs:
        row = conn.execute("SELECT * FROM srs WHERE glyph = ?", (glyph,)).fetchone()
        if row is None:
            _put_srs(conn, _new_card(glyph, today))
        elif row["deleted"]:
            _put_srs(conn, {**dict(row), "deleted": 0, "changed_at": _stamp(row["changed_at"])})
    conn.commit()
    conn.close()


def remove_from_study(glyph):
    conn = get_connection()
    row = conn.execute("SELECT * FROM srs WHERE glyph = ? AND deleted = 0", (glyph,)).fetchone()
    if row:
        _put_srs(conn, {**dict(row), "deleted": 1, "changed_at": _stamp(row["changed_at"])})
    conn.commit()
    conn.close()


def get_srs(glyph):
    conn = get_connection()
    row = conn.execute("SELECT * FROM srs WHERE glyph = ? AND deleted = 0", (glyph,)).fetchone()
    conn.close()
    return dict(row) if row else None


def list_study_list():
    conn = get_connection()
    rows = conn.execute("SELECT * FROM srs WHERE deleted = 0 ORDER BY next_review ASC").fetchall()
    conn.close()
    return [dict(r) for r in rows]


def list_due(today=None):
    today = (today or date.today()).isoformat()
    conn = get_connection()
    rows = conn.execute(
        "SELECT * FROM srs WHERE deleted = 0 AND next_review <= ? ORDER BY next_review ASC", (today,)
    ).fetchall()
    conn.close()
    return [dict(r) for r in rows]


def schedule(ease, interval, reps, grade):
    """grade: 0 otra vez, 1 dificil, 2 bien, 3 facil. SM-2 simplificado:
    "otra vez" resetea reps y castiga la facilidad; el resto avanza el
    intervalo (1 dia -> 6 dias -> intervalo*facilidad...) y solo mueve
    la facilidad hacia arriba o abajo segun que tan facil resulto.

    Portado en android/.../Study.kt: un cambio aqui va tambien alla."""
    if grade <= 0:
        return max(MIN_EASE, ease - 0.2), 1, 0
    if reps == 0:
        interval = 1
    elif reps == 1:
        interval = 6
    else:
        interval = round(interval * ease, 1)
    if grade == 1:
        ease = max(MIN_EASE, ease - 0.15)
    elif grade == 3:
        ease = ease + 0.15
    return ease, interval, reps + 1


def record_review(glyph, grade, today=None):
    today = today or date.today()
    conn = get_connection()
    row = conn.execute("SELECT * FROM srs WHERE glyph = ?", (glyph,)).fetchone()
    card = dict(row) if row else _new_card(glyph, today.isoformat())
    ease, interval, reps = schedule(card["ease"], card["interval_days"], card["reps"], grade)
    card.update(
        ease=ease, interval_days=interval, reps=reps, deleted=0,
        next_review=date.fromordinal(today.toordinal() + round(interval)).isoformat(),
        last_reviewed=today.isoformat(), changed_at=_stamp(card["changed_at"]),
    )
    _put_srs(conn, card)
    conn.commit()
    conn.close()
    return card


# ---------------------------------------------------------------------------
# Sincronizacion con la app
# ---------------------------------------------------------------------------
def _wins(theirs, ours):
    """Gana el cambio mas reciente. Excepcion: una tarjeta recien agregada
    en un lado no borra el progreso que ya tenia en el otro."""
    if ours is None:
        return True
    if "ease" in theirs and not theirs["deleted"] and not ours["deleted"]:
        if (theirs["last_reviewed"] is None) != (ours["last_reviewed"] is None):
            return ours["last_reviewed"] is None
    return theirs["changed_at"] > ours["changed_at"]


def sync(notes, cards):
    """Mezcla lo que manda el telefono y regresa todo como quedo. Se manda
    todo cada vez, no solo lo nuevo: son pocas filas, y asi no hay cuenta de
    cambios que se descuadre al restaurar un respaldo."""
    now = _stamp()
    conn = get_connection()
    conn.isolation_level = None  # para abrir la transaccion a mano
    try:
        conn.execute("BEGIN IMMEDIATE")  # nadie escribe entre leer y mezclar
        ours = {r["glyph"]: dict(r) for r in conn.execute("SELECT * FROM notes")}
        for n in notes:
            # un reloj adelantado no debe ganar para siempre
            n = {**n, "changed_at": min(n["changed_at"], now)}
            if _wins(n, ours.get(n["glyph"])):
                _put_note(conn, n["glyph"], n["text"], n["changed_at"])
        ours = {r["glyph"]: dict(r) for r in conn.execute("SELECT * FROM srs")}
        for c in cards:
            c = {**c, "changed_at": min(c["changed_at"], now)}
            if _wins(c, ours.get(c["glyph"])):
                _put_srs(conn, c)
        merged = {
            "notes": [dict(r) for r in conn.execute("SELECT glyph, text, changed_at FROM notes")],
            "srs": [dict(r) for r in conn.execute(f"SELECT {', '.join(SRS_COLUMNS)} FROM srs")],
        }
        conn.execute("COMMIT")
        return merged
    finally:
        conn.close()  # sin COMMIT, SQLite deshace todo
