# Hospedar Grapheme en una Raspberry Pi

Un solo proceso (FastAPI) sirve la web y la API en `127.0.0.1:8055`, y
`tailscale serve` lo publica con HTTPS **solo dentro de la tailnet**. No
hay login: no lo publiques en internet así (ni Funnel ni otro túnel).

## Qué queda en la Pi

```
~/grapheme/versiones/FECHA/   cada despliegue (se conservan 3)
~/grapheme/actual             enlace a la versión vigente
~/grapheme/venv/              entorno de Python
~/grapheme/datos/notes.db     notas y repasos; ningún despliegue la toca
~/grapheme/respaldos/         una copia diaria, 14 días
```

## Desplegar

Desde Git Bash, en la compu de desarrollo:

```bash
./despliegue/desplegar.sh            # o ./despliegue/desplegar.sh otro-host
```

Corre las pruebas, compila, copia y reinicia. Si la versión nueva no
responde, regresa sola a la anterior.

Solo la primera vez, para que arranque sin sesión abierta y publicarlo:

```bash
ssh frambuesa-yi 'loginctl enable-linger'
ssh frambuesa-yi 'sudo tailscale serve --bg --https=8055 http://127.0.0.1:8055'
```

## Copia en otra máquina

`respaldo-local.ps1` baja el respaldo más nuevo a
`~/respaldos/grapheme` en Windows y comprueba que se pueda leer. Está
pensado para una tarea programada diaria (`Grapheme respaldo`).

## Operar

```bash
systemctl --user status grapheme                    # estado
journalctl --user -u grapheme -n 50                 # registro
sudo tailscale serve --https=8055 off               # dejar de publicarlo
systemctl --user stop grapheme                      # apagarlo
systemctl --user start grapheme-respaldo.service    # respaldar ahora
```

Regresar a una versión anterior: `ln -sfn versiones/FECHA ~/grapheme/actual`
y `systemctl --user restart grapheme`.

## Restaurar un respaldo

```bash
systemctl --user stop grapheme
cp ~/grapheme/datos/notes.db ~/grapheme/datos/notes.antes-de-restaurar.db
cp ~/grapheme/respaldos/notes-FECHA.db ~/grapheme/datos/notes.db
systemctl --user start grapheme
```
