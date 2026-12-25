[![Made with Python](https://raw.githubusercontent.com/RemiH06/ReadMyWidgets/main/badges/made-with-python.svg)](https://github.com/RemiH06/Grapheme)
[![React](https://img.shields.io/badge/-React-61DAFB?style=for-the-badge&logo=react&logoColor=white)](https://github.com/RemiH06/Grapheme)
[![Kotlin](https://img.shields.io/badge/-Kotlin-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white)](https://github.com/RemiH06/Grapheme)

```ascii
 ██████╗ ██████╗  █████╗ ██████╗ ██╗  ██╗███████╗███╗   ███╗███████╗
██╔════╝ ██╔══██╗██╔══██╗██╔══██╗██║  ██║██╔════╝████╗ ████║██╔════╝
██║  ███╗██████╔╝███████║██████╔╝███████║█████╗  ██╔████╔██║█████╗  
██║   ██║██╔══██╗██╔══██║██╔═══╝ ██╔══██║██╔══╝  ██║╚██╔╝██║██╔══╝  
╚██████╔╝██║  ██║██║  ██║██║     ██║  ██║███████╗██║ ╚═╝ ██║███████╗
 ╚═════╝ ╚═╝  ╚═╝╚═╝  ╚═╝╚═╝     ╚═╝  ╚═╝╚══════╝╚═╝     ╚═╝╚══════╝
        by RemLam (@RemiH06)          version 0.3
```

[![Maintained](https://img.shields.io/badge/Maintained%3F-yes-green.svg?style=for-the-badge)](https://grapheme.remlam.dev)
[![AGPL-3.0](https://img.shields.io/badge/License-AGPL--3.0-blue.svg?style=for-the-badge)](LICENSE)

## Overview

### General Description

**Grapheme** conecta 240 radicales con los 2136 kanji jōyō y los 3000
hanzi del HSK 3.0 en un solo grafo, para estudiar japonés y chino viendo
qué componentes comparten los caracteres. También sirve al revés: dibujas
un carácter, o solo la parte que recuerdas, y te dice cuál es.

Se puede usar en [grapheme.remlam.dev](https://grapheme.remlam.dev), sin
cuenta. Esa versión trae el grafo y el identificador; las notas y los
repasos están en la versión que corres tú y en la app de Android, que
funciona sin conexión.

El grafo va del componente al carácter que lo contiene y distingue si
aporta significado o sonido. La mayoría de los hanzi combinan ambos, y
confundir "suena igual" con "significa algo relacionado" es un error común
al aprender. Todo empezó con una clasificación de radicales que hice a
mano en Excel hace años; varios datasets abiertos le agregaron lecturas,
frecuencia real de uso, descomposición y trazos. De dónde sale cada dato
está en [docs/METODOLOGIA.md](docs/METODOLOGIA.md).

```diff
- La versión que corres tú no tiene login: no la publiques en internet, porque cualquiera podría leer y borrar tus notas.
- Los significados están en inglés, como vienen en las fuentes.
```

## Installation

### Web

Los datos ya vienen en el repo. Hace falta Python 3 y Node.js.

1. Clonar y levantar el backend (puerto 8055):
   ```bash
   git clone https://github.com/RemiH06/Grapheme.git
   cd Grapheme/backend
   pip install -r requirements.txt
   uvicorn app.main:app --port 8055
   ```
2. En otra terminal, desde `Grapheme/`, levantar el frontend (puerto 5190):
   ```bash
   cd frontend
   npm install
   npm run dev
   ```
3. Abrir `http://localhost:5190`.

Para tenerlo siempre prendido en un servidor propio, ver
[despliegue/README.md](despliegue/README.md).

### Android

Pide Android 13 o posterior. No hay APK publicado, así que se compila con
el SDK de Android, desde Android Studio (abriendo `android/`) o desde la
terminal con un teléfono conectado:

```bash
cd android
./gradlew installDebug
```

Para compartir notas y repasos con la web, escribe en "Sincronizar" la
dirección HTTPS de tu servidor.

### Regenerar los datos

Solo si cambias los scripts de `data/`. `build_dataset.py` lee además
`docs/Pictograms.xlsx`, el Excel original, que no está en el repo; los
otros dos parten del grafo ya generado.

```bash
cd data
pip install openpyxl
python fetch_sources.py
python build_dataset.py
python build_strokes.py
python build_recognizer.py
```

## Launch arguments

El backend se configura con variables de entorno:

- `GRAPHEME_DB` ruta de la base de notas y repasos.
- `GRAPHEME_PUBLIC=1` versión para internet: sin notas ni repasos, y sin
  abrir la base.
- `GRAPHEME_ADMIN=1` activa la herramienta de curación
  (`/?curate=radicals`) y la documentación de la API (`/docs`). Solo para
  desarrollo; no se combina con `GRAPHEME_PUBLIC`.

## Features

**Grafo (web)**

- 240 radicales, 3668 caracteres, 323 componentes auxiliares y 9080
  conexiones, con línea sólida para las semánticas y punteada para las
  fonéticas.
- Filtros por idioma, por nivel (de inicio, JLPT N5 a N3 y HSK 1 a 6) y por
  9 dominios semánticos. Cada carácter hereda el dominio de su radical.
- Búsqueda por glifo, lectura o significado.
- Ficha con lecturas, significado, qué tan común es según corpus reales, de
  qué se compone y en qué caracteres aparece.

**Identificador a mano (web y Android)**

- Reconoce el carácter sin importar el orden de los trazos ni si se
  escriben ligados, y permite pedir los que contienen cierta pieza.
- Corre en el dispositivo: el dibujo no sale de ahí.
- Acierta a la primera entre 97 y 98 % con dibujos japoneses reales que no
  se usaron para ajustarlo. Cómo se midió está en la sección 8.1 de la
  metodología.

**Estudio (versión propia y Android)**

- Repetición espaciada (SM-2 simplificado) con tres técnicas: ver la
  respuesta, escribir el significado o trazar el carácter.
- El trazado se compara con los trazos reales y su orden, disponibles para
  el 99.9 % del catálogo.
- Notas personales por carácter y lectura en voz alta.

**App de Android**

- Diccionario sin conexión, con índice de radicales por número de trazos.
- Sincroniza notas y repasos solo con tu propio servidor, y solo si pones
  su dirección. Si algo cambió en los dos lados, gana lo más reciente.

**Fuentes de datos**

- [KanjiVG](https://github.com/KanjiVG/kanjivg): CC BY-SA 3.0.
- [Make Me a Hanzi](https://github.com/skishore/makemeahanzi): LGPL-3.0 o
  posterior (descomposición) y Arphic Public License (trazos).
- [kanji-data](https://github.com/davidluzgouveia/kanji-data): MIT; sus
  datos vienen de KANJIDIC, © EDRDG, CC BY-SA 4.0.
- [chinese-hsk-and-frequency-lists](https://github.com/alyssabedard/chinese-hsk-and-frequency-lists):
  MIT y CC BY-SA 4.0.

## Future Features

- Recuperar los niveles y mnemónicos del Excel original, una progresión de
  aprendizaje hecha a mano que todavía no llega a la app.
- Asignar dominio a los 25 componentes auxiliares que siguen en "Sin
  categoría".

## Autoría

por RemLam ([@RemiH06](https://github.com/RemiH06))
