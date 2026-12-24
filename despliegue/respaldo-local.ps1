# Baja el respaldo mas nuevo de la Pi. Conserva los 14 mas nuevos.
param([string]$Servidor = 'frambuesa-yi')
$ErrorActionPreference = 'Stop'
$destino = Join-Path $HOME 'respaldos\grapheme'
New-Item -ItemType Directory -Force $destino | Out-Null

$nombre = ssh -n -o BatchMode=yes -o ConnectTimeout=20 $Servidor 'ls -1 ~/grapheme/respaldos/notes-*.db | tail -n 1 | xargs -n 1 basename'
if ($LASTEXITCODE -or $nombre -notmatch '^notes-\d{4}-\d{2}-\d{2}\.db$') { throw "no se pudo leer la lista de respaldos ($nombre)" }

$parcial = Join-Path $destino 'nuevo.parcial'
scp -q -o BatchMode=yes "${Servidor}:grapheme/respaldos/$nombre" $parcial
if ($LASTEXITCODE) { throw 'scp fallo; las copias anteriores siguen intactas' }
$repasos = python -c "import sqlite3,sys; c=sqlite3.connect(sys.argv[1]); assert c.execute('PRAGMA integrity_check').fetchone()[0]=='ok'; print(c.execute('SELECT count(*) FROM srs').fetchone()[0])" $parcial
if ($LASTEXITCODE) { throw 'la copia no es una base valida; las anteriores siguen intactas' }
Move-Item -Force $parcial (Join-Path $destino $nombre)

Get-ChildItem $destino -Filter 'notes-*.db' | Sort-Object Name -Descending | Select-Object -Skip 14 | Remove-Item
"$(Get-Date -f s) $nombre, $repasos repasos"
