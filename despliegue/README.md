# Hospedar Grapheme en una Raspberry Pi

Corren dos procesos del mismo código (FastAPI, web y API):

| Servicio | Puerto | Quién llega | Qué incluye |
|---|---|---|---|
| `grapheme` | `127.0.0.1:8055` | Solo la tailnet, con `tailscale serve` | Todo, con notas y repasos |
| `grapheme-publico` | `127.0.0.1:8155` | Internet, por un túnel de Cloudflare | Grafo e identificador |

No hay login, así que **nunca publiques el 8055**: cualquiera podría leer
y borrar las notas. La versión pública (`GRAPHEME_PUBLIC=1`) no registra
esas rutas ni abre la base, y systemd le impide leer `datos/` y
`respaldos/`.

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

## Publicar en internet

La web pública sale por un túnel saliente, sin abrir puertos. En
Cloudflare, el túnel de la Pi (`tabularium-frambuesa`, compartido con
Tabularium) lleva esta ruta:

- Nombre: `grapheme.remlam.dev`
- Servicio: `http://127.0.0.1:8155`

Para cortar el acceso: `systemctl --user disable --now grapheme-publico`.
El siguiente despliegue la vuelve a prender; para quitarla de verdad,
borra también la ruta del túnel.

## Sincronizar la app de Android

En la app, en "Sincronizar", se escribe la dirección de la versión
personal (`https://HOST.TAILNET.ts.net:8055`), con Tailscale activo en el
teléfono. La pública no sirve para esto: no tiene notas ni repasos.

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

Si un teléfono tiene cambios más recientes que el respaldo, los vuelve a
subir al sincronizar: gana lo último que se cambió.
