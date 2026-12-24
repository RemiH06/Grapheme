"""Correr desde backend/:  python -m pytest"""
import importlib
import json
import os
import sqlite3
import time
from itertools import product
from pathlib import Path

import pytest
from fastapi.testclient import TestClient

from app import db, main


@pytest.fixture
def client(tmp_path, monkeypatch):
    monkeypatch.setattr(db, "DB_PATH", tmp_path / "notes.db")
    with TestClient(main.app) as c:
        yield c


def test_health_y_datos(client):
    assert client.get("/api/health").json() == {"status": "ok"}
    graph = client.get("/api/graph").json()
    glyphs = [n["glyph"] for k in ("radicals", "characters", "extras") for n in graph[k]]
    assert len(glyphs) == len(set(glyphs))  # notas y repasos usan el glifo como clave
    assert "水" in client.get("/api/strokes").json()
    # toda plantilla del identificador lleva a un nodo que existe
    templates = client.get("/api/recognizer").json()
    assert {t[1] for t in templates} <= set(glyphs)
    assert ("氵", "水") in {(t[0], t[1]) for t in templates}


def test_no_reenvia_lo_que_el_navegador_ya_tiene(client):
    etag = client.get("/api/graph").headers["etag"]
    r = client.get("/api/graph", headers={"If-None-Match": etag})
    assert (r.status_code, r.content) == (304, b"")
    assert client.get("/api/graph", headers={"If-None-Match": '"otra"'}).status_code == 200


def test_nota_se_crea_edita_y_borra(client):
    assert client.get("/api/notes/木").json()["text"] == ""
    client.put("/api/notes/木", json={"text": "a"})
    client.put("/api/notes/木", json={"text": "b"})
    assert [(n["glyph"], n["text"]) for n in client.get("/api/notes").json()] == [("木", "b")]
    client.put("/api/notes/木", json={"text": ""})
    assert client.get("/api/notes").json() == []


def test_repaso_avanza_y_agregar_no_lo_reinicia(client):
    assert client.get("/api/study/木").json() == {"glyph": "木", "in_study": False}
    client.post("/api/study/木")
    assert [c["glyph"] for c in client.get("/api/study/due").json()] == ["木"]
    intervals = [
        client.post("/api/study/木/review", json={"grade": 2}).json()["interval_days"] for _ in range(3)
    ]
    assert intervals == [1, 6, 15]
    assert client.post("/api/study/add-many", json={"glyphs": ["木", "火"]}).json() == {"added": 2}
    assert client.get("/api/study/木").json()["reps"] == 3
    assert client.get("/api/study/due").json()[0]["glyph"] == "火"
    client.delete("/api/study/火")
    assert client.get("/api/study/火").json()["in_study"] is False


def test_quitar_y_volver_a_agregar_conserva_el_progreso(client):
    client.post("/api/study/木/review", json={"grade": 2})
    client.delete("/api/study/木")
    assert client.get("/api/study/list").json() == []
    client.post("/api/study/木")
    assert client.get("/api/study/木").json()["reps"] == 1


def test_hoy_es_la_fecha_de_quien_estudia(client):
    r = client.post("/api/study/木/review?today=2027-04-10", json={"grade": 2}).json()
    assert (r["last_reviewed"], r["next_review"]) == ("2027-04-10", "2027-04-11")
    assert client.get("/api/study/due?today=2027-04-10").json() == []
    assert len(client.get("/api/study/due?today=2027-04-11").json()) == 1


def test_casos_de_repaso_que_comparte_android():
    """Con REGENERAR=1 los escribe. StudyTest.kt exige lo mismo a la app."""
    path = Path(__file__).parents[2] / "android/app/src/test/resources/schedule_cases.json"
    cases = []
    for grades in product(range(4), repeat=5):
        state = (db.DEFAULT_EASE, 0, 0)
        for grade in grades:
            state = db.schedule(*state, grade)
        cases.append([list(grades), *state, round(state[1])])
    if os.environ.get("REGENERAR"):
        path.write_text(json.dumps(cases), encoding="utf-8")
    assert json.loads(path.read_text(encoding="utf-8")) == cases


# ---- sincronizacion ----
NOW = int(time.time() * 1000)


def card(glyph="木", **changes):
    return {
        "glyph": glyph, "ease": 2.5, "interval_days": 0, "reps": 0, "next_review": "2026-12-24",
        "last_reviewed": None, "added_at": "2026-12-24", "deleted": False, "changed_at": NOW, **changes,
    }


def sync(client, notes=(), srs=()):
    r = client.post("/api/sync", json={"notes": list(notes), "srs": list(srs)})
    assert r.status_code == 200, r.text
    return {n["glyph"]: n for n in r.json()["notes"]}, {c["glyph"]: c for c in r.json()["srs"]}


def test_sync_lleva_y_trae(client):
    client.put("/api/notes/水", json={"text": "de la web"})
    client.post("/api/study/水")
    notes, srs = sync(client, [{"glyph": "木", "text": "del telefono", "changed_at": NOW}], [card("木", reps=3)])
    assert {g: n["text"] for g, n in notes.items()} == {"水": "de la web", "木": "del telefono"}
    assert set(srs) == {"水", "木"}
    assert client.get("/api/notes/木").json()["text"] == "del telefono"
    assert client.get("/api/study/木").json()["reps"] == 3
    # repetir lo que ya se tiene no cambia nada
    assert sync(client, notes.values(), srs.values()) == (notes, srs)


def test_sync_gana_el_cambio_mas_reciente(client):
    old, new = NOW - 90_000, NOW - 1_000
    sync(client, [{"glyph": "木", "text": "nueva", "changed_at": new}], [card(reps=5, last_reviewed="2026-12-24", changed_at=new)])
    notes, srs = sync(client, [{"glyph": "木", "text": "vieja", "changed_at": old}], [card(reps=1, last_reviewed="2026-12-20", changed_at=old)])
    assert (notes["木"]["text"], srs["木"]["reps"]) == ("nueva", 5)


def test_sync_los_borrados_no_reviven(client):
    before = NOW - 90_000
    note = {"glyph": "木", "text": "x", "changed_at": before}
    sync(client, [note], [card(changed_at=before)])
    client.put("/api/notes/木", json={"text": ""})
    client.delete("/api/study/木")
    notes, srs = sync(client, [note], [card(changed_at=before)])
    assert (notes["木"]["text"], srs["木"]["deleted"]) == ("", 1)
    assert client.get("/api/study/list").json() == client.get("/api/notes").json() == []
    # y al reves: borrado en el telefono
    client.post("/api/study/火")
    later = client.get("/api/study/火").json()["changed_at"]
    time.sleep(0.01)
    sync(client, srs=[card("火", deleted=True, changed_at=later + 5)])
    assert client.get("/api/study/list").json() == []


def test_sync_agregar_de_nuevo_no_borra_el_progreso(client):
    reviewed = card(reps=4, last_reviewed="2026-12-01", changed_at=NOW - 90_000)
    sync(client, srs=[reviewed])
    assert sync(client, srs=[card(changed_at=NOW)])[1]["木"]["reps"] == 4


def test_sync_reloj_adelantado_no_gana_para_siempre(client):
    notes, _ = sync(client, [{"glyph": "木", "text": "futuro", "changed_at": NOW + 10**9}])
    assert notes["木"]["changed_at"] <= int(time.time() * 1000) + 1
    client.put("/api/notes/木", json={"text": "despues"})
    assert sync(client, notes.values())[0]["木"]["text"] == "despues"


@pytest.mark.parametrize("bad", [{"ease": 0}, {"next_review": "ayer"}, {"glyph": ""}, {"reps": -1}])
def test_sync_rechaza_datos_rotos_sin_guardar_nada(client, bad):
    r = client.post("/api/sync", json={"notes": [], "srs": [card("火"), card(**{"glyph": "木", **bad})]})
    assert r.status_code == 422
    assert client.get("/api/study/list").json() == []


def test_migra_una_base_anterior(tmp_path, monkeypatch):
    path = tmp_path / "vieja.db"
    old = sqlite3.connect(path)
    old.executescript("""
        CREATE TABLE notes (glyph TEXT PRIMARY KEY, text TEXT NOT NULL DEFAULT '', updated_at TEXT NOT NULL);
        CREATE TABLE srs (glyph TEXT PRIMARY KEY, ease REAL NOT NULL DEFAULT 2.5, interval_days REAL NOT NULL DEFAULT 0,
            reps INTEGER NOT NULL DEFAULT 0, next_review TEXT NOT NULL, last_reviewed TEXT, added_at TEXT NOT NULL);
        INSERT INTO notes VALUES ('木', 'hola', '2026-09-20T10:00:00.123456+00:00');
        INSERT INTO srs VALUES ('木', 2.6, 6, 2, '2026-09-26', '2026-09-20', '2026-09-15');
        INSERT INTO srs VALUES ('火', 2.5, 0, 0, '2026-09-15', NULL, '2026-09-15');
    """)
    old.commit()
    old.close()
    monkeypatch.setattr(db, "DB_PATH", path)
    for _ in range(2):  # arrancar dos veces no vuelve a migrar
        with TestClient(main.app) as c:
            notes, srs = sync(c)
            assert notes["木"] == {"glyph": "木", "text": "hola", "changed_at": 1789898400000}
            assert (srs["木"]["reps"], srs["木"]["ease"], srs["木"]["deleted"]) == (2, 2.6, 0)
            assert 0 < srs["火"]["changed_at"] < srs["木"]["changed_at"]


def test_calificacion_invalida(client):
    assert client.post("/api/study/木/review", json={"grade": 9}).status_code == 422


def test_rechaza_escrituras_de_otro_sitio(client):
    r = client.post("/api/study/木", headers={"Sec-Fetch-Site": "cross-site"})
    assert r.status_code == 403
    assert client.get("/api/study/list").json() == []
    assert client.post("/api/study/木", headers={"Sec-Fetch-Site": "same-origin"}).status_code == 200


def test_version_publica_no_toca_lo_personal(tmp_path, monkeypatch):
    base = tmp_path / "notes.db"
    monkeypatch.setenv("GRAPHEME_PUBLIC", "1")
    monkeypatch.setattr(db, "DB_PATH", base)
    try:
        with TestClient(importlib.reload(main).app) as c:
            assert c.get("/api/health").status_code == 200
            assert c.get("/api/config").json() == {"personal": False}
            assert c.get("/api/graph").status_code == 200
            for ruta in ("notes", "notes/木", "study/list", "study/due", "study/木", "admin/radicals"):
                assert c.get(f"/api/{ruta}").status_code == 404, ruta
            assert c.put("/api/notes/木", json={"text": "x"}).status_code in (404, 405)
            assert c.post("/api/study/木").status_code in (404, 405)
            assert c.post("/api/sync", json={"notes": [], "srs": []}).status_code in (404, 405)
            assert c.delete("/api/study/木").status_code in (404, 405)
        assert not base.exists()
        monkeypatch.setenv("GRAPHEME_ADMIN", "1")
        with pytest.raises(RuntimeError):
            importlib.reload(main)
    finally:
        monkeypatch.undo()
        importlib.reload(main)


@pytest.mark.parametrize("valor, esperado", [("0", 404), ("1", 200)])
def test_admin_solo_si_se_pide(client, monkeypatch, valor, esperado):
    monkeypatch.setenv("GRAPHEME_ADMIN", valor)
    try:
        with TestClient(importlib.reload(main).app) as c:
            assert c.get("/api/admin/radicals").status_code == esperado
            assert c.get("/docs").status_code == esperado
    finally:
        monkeypatch.undo()
        importlib.reload(main)
