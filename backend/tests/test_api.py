"""Correr desde backend/:  python -m pytest"""
import importlib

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
