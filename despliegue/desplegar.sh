#!/usr/bin/env bash
# Compila aqui y despliega en la Pi. Uso, desde Git Bash:  ./despliegue/desplegar.sh [host]
# Cada despliegue es una carpeta en ~/grapheme/versiones; `actual` apunta a la vigente.
# Si la nueva no responde, regresa sola a la anterior. Nunca toca ~/grapheme/datos.
set -euo pipefail
cd "$(dirname "$0")/.."
host=${1:-frambuesa-yi}
version=$(date +%Y%m%d-%H%M%S)

(cd backend && python -m pytest -q)
(cd frontend && npx --no-install vite build)

ssh "$host" "mkdir -p -m 700 ~/grapheme/versiones/$version ~/grapheme/datos ~/grapheme/respaldos"
tar cf - --exclude=__pycache__ --exclude='*.db' \
  backend/app backend/requirements.txt frontend/dist despliegue |
  ssh "$host" "tar xf - -C ~/grapheme/versiones/$version"

ssh "$host" bash -s -- "$version" <<'REMOTO'
set -euo pipefail
cd ~/grapheme
version=$1
previa=$(readlink actual || true)
[[ -d venv ]] || python3 -m venv venv
venv/bin/pip install -q --disable-pip-version-check -r "versiones/$version/backend/requirements.txt"

cp "versiones/$version"/despliegue/grapheme*.{service,timer} ~/.config/systemd/user/
systemctl --user daemon-reload
ln -sfn "versiones/$version" actual
systemctl --user enable -q grapheme.service
systemctl --user enable -q --now grapheme-respaldo.timer
systemctl --user restart grapheme.service

responde() {
  for _ in $(seq 20); do
    curl -fs http://127.0.0.1:8055/api/health >/dev/null && return 0
    sleep 1
  done
  return 1
}
if ! responde; then
  journalctl --user -u grapheme -n 20 --no-pager >&2
  if [[ -n $previa ]]; then
    ln -sfn "$previa" actual
    systemctl --user restart grapheme.service
    echo "La version $version no responde; se regreso a $previa" >&2
  fi
  exit 1
fi
# Se conservan las 3 versiones mas nuevas (los nombres son fechas: ordenan solos).
ls -1 versiones | head -n -3 | while read -r v; do rm -rf "versiones/${v:?}"; done
echo "Desplegado $version"
REMOTO
