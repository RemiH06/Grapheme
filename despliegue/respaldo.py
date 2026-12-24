"""Copia coherente de notes.db aunque la app este escribiendo. Conserva las 14 mas nuevas.

Uso: respaldo.py BASE CARPETA
"""
import sqlite3
import sys
from datetime import date
from pathlib import Path

CONSERVAR = 14

base, carpeta = Path(sys.argv[1]), Path(sys.argv[2])
carpeta.mkdir(parents=True, exist_ok=True)
destino = carpeta / f"notes-{date.today().isoformat()}.db"
parcial = destino.with_suffix(".parcial")
parcial.unlink(missing_ok=True)

origen = sqlite3.connect(f"file:{base}?mode=ro", uri=True)
copia = sqlite3.connect(parcial)
origen.backup(copia)
origen.close()
estado = copia.execute("PRAGMA integrity_check").fetchone()[0]
repasos = copia.execute("SELECT count(*) FROM srs").fetchone()[0]
copia.close()
if estado != "ok":
    sys.exit(f"la copia salio danada: {estado}")
parcial.replace(destino)  # hasta aqui no se toca ningun respaldo anterior

for viejo in sorted(carpeta.glob("notes-*.db"))[:-CONSERVAR]:
    viejo.unlink()
print(f"{destino.name}: {repasos} repasos")
