# De dónde sale cada dato del grafo

Este documento existe para que en 6 meses no haya que releer el código
para recordar por qué un campo dice lo que dice. Cubre el pipeline
completo: `docs/Pictograms.xlsx` → `data/fetch_sources.py` →
`data/build_dataset.py` → `backend/app/data/graph_data.json`, más el
pipeline paralelo de trazos: `data/build_strokes.py` →
`backend/app/data/strokes.json` (sección 8).

## 1. Qué viene de `Pictograms.xlsx` (tuyo) vs. de fuentes externas

| Campo | Origen | Dónde en el código |
|---|---|---|
| Los 243 radicales (glifo, variantes) | Excel, hoja "Kanji", tabla "Approach" | `parse_excel()` + `MERGE_INTO` |
| Conteo de trazos por radical | Excel (columna Type/Class) | `parse_excel()` |
| Dominio semántico (Personas/Cuerpo/Naturaleza...) | **Ya no viene del Excel** (ver sección 9), reclasificado a mano por significado real | `DOMAIN_MAP` en `build_dataset.py` |
| Significado en inglés de cada radical | **Escrito a mano por Claude**, la columna del Excel estaba vacía salvo 一 | `RADICAL_MEANING` |
| Tipo de trazo base (横/竖/点/撇/折/钩) | **Añadido por Claude**, no existía en el Excel; solo cubre los 6 radicales de 1 trazo | `STROKE_TYPES` |
| Lecturas on'yomi/kun'yomi/pinyin/JLPT/HSK/frecuencia de TODOS los caracteres | **100% fuentes externas** (sección 3) | `load_jouyou()`, `load_mega_hanzi()` |
| Descomposición en componentes | **100% fuentes externas** | `components_of()` |

**Importante**: el índice de nivel
(0-9) de la matriz semántica (tus nombres "Position/Base", "Unity",
"Mnemonic duality"...) NO llegan a la app hoy. El índice numérico de
nivel se parsea (`tier` en `radicals_raw`) pero no se conecta a ningún
nodo final ni se muestra en la UI; los nombres de nivel ni siquiera se
parsean ya (se cayeron en la reescritura que agregó el catálogo
externo). Si se quieren recuperar, es cuestión de volver a leerlos en
`parse_excel()` y agregar la UI que los muestre. Cubren 105 de los 240
radicales, y en el Excel los niveles 3 a 6 comparten un solo nombre
("Modifiers"). La columna "Mnemonic", en cambio, está vacía salvo en 一
("one"): no hay mnemónicos que recuperar. Los niveles se dejaron fuera a
propósito (2026-12-24), por cubrir menos de la mitad de los radicales.

## 2. Radicales: la fusión de variantes Unicode

El Excel repite el mismo radical dos veces cuando cambia de posición
(ej. "mano" aparece como ⺘ y como el 手 completo). Unicode además tiene
**el mismo radical dos veces** en bloques distintos: uno en "CJK
Radicals Supplement" (lo que trae el Excel, ej. ⺘) y otro en "CJK
Unified Ideographs" (lo que usan de verdad los datasets de
descomposición, ej. 扌). Sin fusionar esto, radicales tan comunes como
手/水/人/心/言 aparecían con cero conexiones. `MERGE_INTO` en
`build_dataset.py` es esa tabla de equivalencia, armada a mano
comparando los nodos con más conexiones "extra" (componentes fuera de
la lista de 243) contra los 243 radicales reales.

Caso especial: **阝** (oreja) es ambiguo sin ver la posición: a la
izquierda es 阜 (colina), a la derecha es 邑 (ciudad). Se resuelve en
`_resolve_ear()` viendo si la posición del componente dice "left" o no.

Mismo mecanismo para pares tradicional/simplificado que son el mismo
radical con dos codepoints (ej. `讲`→言, `户`→戸): el más reciente es
**齐→齊**: 济/剂/挤 (HSK) usan 齐 como fonético, pero el radical del
Excel es la forma tradicional 齊. Sin el merge, 齊 quedaba totalmente
aislado del grafo (ver sección 7).

## 3. El catálogo completo de caracteres (2136 jōyō + 3000 HSK)

Cuatro datasets abiertos, descargados una sola vez por
`data/fetch_sources.py` y cacheados en `data/sources/` (no se
versionan, ver `.gitignore`):

| Fuente | Repo | Para qué | Licencia |
|---|---|---|---|
| kanji-data | [davidluzgouveia/kanji-data](https://github.com/davidluzgouveia/kanji-data) | Los 2136 kanji jōyō oficiales: JLPT (escala no oficial post-2010, la única que existe hoy), grado escolar, frecuencia real (corpus de periódico), on'yomi/kun'yomi, significado en inglés | MIT (el código); los datos vienen de KANJIDIC, © EDRDG, CC BY-SA 4.0 |
| chinese-hsk-and-frequency-lists | [alyssabedard/...](https://github.com/alyssabedard/chinese-hsk-and-frequency-lists) | Los 3000 hanzi HSK 3.0 oficiales (niveles 1-9), pinyin, frecuencia real (Jun Da, corpus moderno de ~200M caracteres) | MIT / CC BY-SA 4.0 |
| makemeahanzi | [skishore/makemeahanzi](https://github.com/skishore/makemeahanzi) | Descomposición posicional (IDS, Ideographic Description Sequences) + etimología con rol semántico/fonético, para ~9500 caracteres | `dictionary.txt`: LGPL-3.0 o posterior; `graphics.txt`: Arphic Public License |
| KanjiVG | [KanjiVG/kanjivg](https://github.com/KanjiVG/kanjivg) | Descomposición de trazos específica de Japón (`kvg:element`/`kvg:position`/`kvg:phon`), único respaldo que sí conoce la forma *shinjitai* | CC BY-SA 3.0 |

`components_of()` en `build_dataset.py` prueba las fuentes en cascada,
en este orden, y usa la primera que tenga datos para el glifo:

1. **makemeahanzi** (IDS + etimología con rol semántico/fonético):
   fuente principal, la más confiable.
2. **`mega_hanzi_compilation.csv`** (dentro del repo de HSK), respaldo
   cuando makemeahanzi no tiene el carácter: lista plana de componentes
   sin posición ni rol (se le asigna `role='sem'` por default, con
   menos confianza que la fuente principal).
3. **KanjiVG**: segundo respaldo, solo entra cuando ni makemeahanzi ni
   mega_hanzi tienen nada. Es de origen japonés (no chino como las
   otras dos), así que es la única que cubre los kanji jōyō en su forma
   *shinjitai* (図, 対, 労, 営, 実...), que las fuentes chinas no
   indexan bajo ningún codepoint. Trae posición (`kvg:position`,
   términos de caligrafía japonesa: kamae/tare/nyo/etc., mapeados a las
   mismas etiquetas que IDS en `KANJIVG_POSITION_MAP`) y a veces un
   hint fonético (`kvg:phon`) que se usa igual que el `phonetic` de
   makemeahanzi para decidir el rol de la arista. `load_kanjivg()`
   baja recursivamente por los envoltorios de agrupación visual sin su
   propio `kvg:element` (ver sección 10.3): sin eso, algunos caracteres
   perdían componentes reales enteros.

## 4. Cómo se decide si un radical "ya no se descompone más"

Esto fue un bug real que el usuario encontró (色 no se conectaba a 巴
a pesar de que sí se compone de él). La causa: el código trataba
"es uno de los 243 radicales" como sinónimo de "es átomo". Falso:
色 es radical Y se compone de otras piezas.

La regla correcta usa la **etimología** que trae makemeahanzi
(`is_pictographic()` en `build_dataset.py`): si el tipo es
`pictographic` (un dibujo de una sola pieza, como 木 水 火 人 口), su
campo de "descomposición" describe cómo se traza el glifo en trazos
sueltos, no componentes reales, así que se ignora. Si el tipo es
`ideographic` o `pictophonetic` (o no hay etimología registrada), se
confía en la descomposición porque el propio registro etimológico dice
que el carácter se construyó combinando partes con sentido.

Esta regla es imperfecta en el margen: 大, 小 y 川 están etiquetados
`ideographic` en la fuente y por eso sí se descomponen en trazos
sueltos (大 = 一+人, "una persona con los brazos abiertos"), aunque
para un radical tan básico eso raye en trivial. Se dejó así por ser
una regla explicable y consistente en vez de una lista de excepciones
a mano.

Caso de verificación: **龠** (flauta de pan) sigue sin aristas de
entrada aunque KanjiVG sí trae un desglose gráfico de sus trazos. Es
correcto que se quede así: makemeahanzi clasifica su etimología como
`pictographic` ("Panpipes": un dibujo de una sola pieza), así que
`is_pictographic()` lo protege igual que a 木 o 水. No es un hueco de
cobertura, es la regla funcionando como debe.

### 4.1 Radicales pictográficos sin ningún compuesto real en el catálogo

Que `is_pictographic()` proteja correctamente a un radical de una
descomposición falsa no significa que ese radical tenga uso real en el
catálogo jōyō+HSK: 韭, 鹵, 黽, 鼎, 鼠 y 龠 son radicales Kangxi legítimos
(misma categoría que 木/水/火/人/口), pero a diferencia de esos, no
aparecen como componente de NINGÚN carácter jōyō/HSK: quedaban como
nodos totalmente aislados (ni una arista, ni entrante ni saliente), lo
que en el lienzo se ve indistinguible de un nodo roto.

`pick_illustrative_example()` en `build_dataset.py` les agrega **una**
arista de ejemplo hacia un compuesto real (aunque quede fuera del
catálogo oficial 2136+3000), usando el campo `component_in` que
mega_hanzi ya trae por cada radical/carácter (ej. 韭 → 谶, "prophecy/
omen"; 鼎 → 鼐, "incense tripod"). Ese nodo extra se marca
`isExample: true` y se etiqueta "ejemplo real" en la UI (en vez de
"significado"/"fonético") para dejar claro que es una ilustración fuera
del alcance oficial del proyecto, no un carácter jōyō/HSK más. Si
mega_hanzi no tiene ni siquiera una fila para el radical (caso de 鹵 y
黽), no hay ningún ejemplo que agregar: se quedan aislados de verdad,
por falta total de datos, no por una regla mal aplicada.

## 5. Dirección de las aristas y rol semántico/fonético

Cada arista va **del componente hacia lo que lo contiene** (nunca al
revés): `{from: componente, to: contenedor}`. Esto se decidió porque
así se lee la jerarquía real (una pieza simple es usada por muchas
palabras; una palabra compleja no es usada por nada). El rol
(`sem`/`phon`) sale directo de `etymology.phonetic` /
`etymology.semantic` cuando makemeahanzi lo trae: es dato real de la
fuente, no inferido. En el lienzo esto se ve como flecha (hacia el
contenedor) y línea punteada cuando el rol es `phon`, pero solo en las
aristas resaltadas del nodo seleccionado (dibujar flechas en las ~7400
aristas a la vez sería puro ruido visual).

## 6. El campo "qué tan común es" (0-100%)

Percentil de una posición de frecuencia **real** dentro de su propio
corpus: no un número inventado, y japonés/chino no son comparables
1 a 1 porque son corpus distintos (`pct_rank()` en `build_dataset.py`):

- Japonés: el campo `freq` de kanji-data, un ranking 1-2495 basado en
  un corpus de periódico. ~97 de los 2136 jōyō no tienen ranking (son
  demasiado raros para ese corpus) y quedan sin porcentaje.
- Chino: `frequency_junda`, el ranking de Jun Da sobre ~9933
  caracteres de un corpus moderno de ~200 millones de caracteres. Se
  usa el rango completo de esa lista como denominador, no solo los 3000
  HSK, para que el percentil signifique "qué tan común en chino en
  general", no solo "qué tan común dentro de HSK".

## 7. Límites conocidos (ver también `steps.md`)

- **Caracteres sin ninguna arista de entrada: 0.** El hueco de ~194
  kanji jōyō en forma *shinjitai* (図, 対, 労, 営, 実...) que las
  fuentes chinas no cubrían quedó resuelto al agregar KanjiVG como
  tercer nivel de respaldo en `components_of()` (sección 3).
- **Radicales totalmente aislados (ni una arista, entrante ni
  saliente): 5** (de 242): todos verificados como correctos, no como
  huecos, y sin ningún dato en ninguna de las cuatro fuentes que
  permita conectarlos a nada:
  - マ, ユ: marcadores mnemotécnicos propios (no son radicales Unicode
    reales, no hay fuente externa que pueda cubrirlos).
  - ヨ: variante rara de "hocico de cerdo", sin uso como componente en
    el catálogo actual.
  - 鹵, 黽: radicales Kangxi legítimos pero tan raros que mega_hanzi ni
    siquiera trae una fila propia para ellos (ver sección 4.1). A
    diferencia de 韭/鼎/鼠/龠, que sí tienen una arista de ejemplo hacia
    un compuesto real fuera de catálogo.
  - 齊 dejó de estar aislado: se fusionó con su forma simplificada 齐
    (sección 2), que sí es HSK 3 y aparece en 济/剂/挤.
- **Nodos sin dominio semántico: 0.** Los últimos 26 componentes "extra"
  se asignaron a mano (sección 10.4).
- **Tier / nombres de nivel del Excel**: parseados parcialmente,
  no conectados a la UI (ver sección 1).
- **La marca "remove" (鬥)** del Excel original nunca se resolvió:
  sigue en la lista de radicales sin cambios, por instrucción explícita
  (no se elimina ningún radical del mapeo aunque el Excel lo marcara
  para quitar).

## 8. Trazado a mano y encontrador de símbolos por dibujo

`data/build_strokes.py` extrae, para cada glifo del catálogo, sus
trazos reales en el orden de escritura correcto (3921 de 3926 glifos,
99.9%; los 5 que faltan son formas-variante de radicales sin entrada
propia como carácter completo, ej. 𠂉 y ｜, que ninguna de las dos
fuentes cubre porque no son caracteres escribibles por sí solas).

Dos fuentes en cascada:

- **KanjiVG** (primaria, 2865 glifos): dibuja cada carácter como un
  `<path>` de SVG por trazo (curvas de Bezier cúbicas, comando `C`) en
  el orden real de escritura. `path_to_polyline()` evalúa esa curva a
  mano (sin librerías de SVG) porque las ~80,000 rutas del dataset
  completo usan únicamente los comandos `M` y `C`, verificado
  escaneando el XML completo antes de escribir el parser. Es de origen
  japonés y no cubre bien los simplificados que se alejaron mucho de
  su forma tradicional (ej. 飞, 3 trazos, contra 飛, 9 trazos: formas
  sin relación visual real, fusionarlas habría sido peor que no tener
  dato).
- **makemeahanzi/graphics.txt** (respaldo, 1056 glifos): campo
  `medians`, la línea central de cada trazo ya como lista de puntos
  (no hace falta evaluar curvas). Es un dataset de origen chino, así
  que cubre justo el hueco que deja KanjiVG (permitió encontrar 飞,
  entre muchos otros). Sus coordenadas vienen con el eje Y invertido
  (documentado en su propio README: "the y-axes DECREASES as you move
  downwards"); se corrige con `y_final = 900 - y_fuente` antes de
  normalizar (verificado con las esquinas documentadas del cuadro:
  (0,900) y (1024,-124) en la fuente deben mapear a (0,0) y
  (1024,1024)).
- **Normalización**: cada trazo se re-muestrea a 12 puntos espaciados
  por longitud de arco, y todos los trazos de un mismo glifo se
  escalan/centran juntos en un cuadrado 0-1 compartido (para que la
  posición y tamaño relativo de cada trazo dentro del carácter se
  conserve). El frontend (`utils/strokeMatch.js`,
  `normalizeDrawnStrokes()`) le hace exactamente lo mismo a lo que el
  usuario dibuja en `DrawCanvas.jsx`, para que ambos lados sean
  comparables sin importar el tamaño real del canvas ni la velocidad
  de trazo.
- **Quiz de trazado** (`StudyMode.jsx`, modo "Dibujar"): compara el
  trazo dibujado contra el trazo real, **a propósito sensible al
  orden**: el objetivo es evaluar si el orden de escritura es el
  correcto, no solo si la forma final se parece. `alignStrokes()` en
  `utils/strokeMatch.js` alinea ambas secuencias con una variante de
  distancia de edición (emparejar, insertar o borrar un trazo, nunca
  reordenar) en vez de comparar por índice fijo. Esto arregla un caso
  real: levantar el lápiz a mitad de un trazo lo parte en dos, y con
  índice fijo todo lo que seguía se comparaba contra el trazo real
  equivocado (desde ahí en adelante, incluso trazos bien dibujados
  cruzaban por completo el conteo, y el último trazo real ni siquiera
  llegaba a compararse: el bucle antiguo se detenía en
  `min(dibujados, reales)`). Con la alineación, el trazo de sobra se
  detecta como tal (se pinta en rojo, cuenta como trazo extra) y el
  resto de la secuencia se re-sincroniza sola. Cada trazo sin pareja
  resta 15 puntos, hasta 40, sin arruinar la comparación de lo que
  sigue. Un trazo en mal orden cuenta doble: sobra donde se dibujó y
  falta donde iba. Antes solo se restaba la diferencia en cantidad, y
  dibujar 口 con dos trazos invertidos daba 99 %. En Android la misma
  calificación está en `Tracing.kt` y se prueba con los casos de
  `frontend/scripts/tracing-cases.mjs`; ahí el resultado se muestra
  junto a los trazos reales numerados.
- **Identificador de símbolos escritos a mano**: ver la sección 8.1.

### 8.1 Identificador de símbolos escritos a mano

El sentido inverso del quiz: qué carácter es, a partir del dibujo. Aquí
el orden y el número de trazos no deben importar, porque quien escribe
ligado junta varios en uno.

Corre en el dispositivo, sin red: `utils/recognizer.js` en la web y
`Recognizer.kt` en Android. Los dos dan los mismos resultados;
`frontend/scripts/recognizer-cases.mjs` genera los casos con que se
prueba.

**Plantillas** (`data/build_recognizer.py`, `recognizer.json`): 7075, que
cubren 4221 de los 4231 nodos. Un carácter que está en KanjiVG y en
makemeahanzi lleva dos, porque la forma japonesa y la china pueden
diferir. Hay 79 formas variantes que llevan a su nodo (氵 a 水). Cada
plantilla dice qué trazos forman cada pieza del grafo.

**Comparación**, en dos pasos:

1. Un filtro rápido: en cada celda de una rejilla de 8×8, cuánta tinta
   va en cada dirección. Deja 80 candidatos.
2. Una comparación fina que suma seis medidas: esa misma forma, la
   distancia entre los dos dibujos como nubes de puntos con dirección, el
   punto que peor coincide, el mejor emparejamiento entre trazos (método
   húngaro, sin importar el orden), la diferencia en número de trazos y
   el parecido de cada pieza por separado, en su propio marco.

Los pesos se ajustaron con dibujos reales de Tomoe (LGPL), que se usan
solo para ajustar y medir, y no se redistribuyen.

**Resultados**, con dibujos japoneses que no se usaron al ajustar. Acierto
a la primera:

| Letra | Buscador anterior | Identificador |
|---|---|---|
| Normal | 58.8 % | 97 a 98 % |
| Ligada (simulada) | 12.9 % | 93 a 95 % |
| Descuidada (simulada) | 12.5 % | 91 a 93 % |

Entre los 8 primeros, de 97 a 100 %. "Ligada" y "descuidada" son
deformaciones hechas por código sobre los dibujos reales, no letra de
personas escribiendo así. Con los dibujos chinos el acierto fue de 100 %,
pero no se da por bueno: quizá no sean independientes de las plantillas.

**Qué aportó el grafo.** Comparar trazo por trazo ayuda mucho. Comparar por
piezas mejora poco cuando se dibuja el carácter completo (de 0.2 a 0.7
puntos), pero permite dibujar solo la parte que se recuerda y pedir los
caracteres que la contienen. Una pieza sola se reconoce a la primera el
91.4 % de las veces.

**Sin plantilla** (ninguna fuente trae sus trazos): ⺁ ⺺ ⻭ 㐅 龴 𠀎 𠀔 𠂈
𰀁 𱍸.

El buscador anterior comparaba solo nubes de 24 puntos, sin dirección ni
trazos. Antes de ese hubo otro que descartaba por número de trazos, y por
eso fallaba con letra ligada.

## 9. Dominios semánticos: clasificación directa, no clustering

Las categorías originales (Humano, Cuerpo, Naturaleza, Comida,
Animales, Objetos, Vida, Estructural...) venían de una matriz que el
usuario llenó a mano en `Pictograms.xlsx`, y solo cubrían 131 de 242
radicales: era una clasificación subjetiva de una versión temprana del
proyecto, nunca completada, y los caracteres compuestos no tenían
categoría en absoluto (todos los nodos compuestos se pintaban del
mismo gris en el lienzo).

### 9.1 Por qué no terminamos usando clustering

El primer intento fue detección de comunidades sobre el grafo real
(Louvain, `networkx.community.louvain_communities`), probado en dos
variantes: comunidades sobre los 242 radicales directamente, y sobre
una proyección ponderada (Newman) del grafo bipartito
radical-carácter, agrupando así los ~3700 caracteres compuestos por
similitud de qué radicales comparten. Se revisaron los resultados en
un documento publicado con los 52-53 clusters encontrados.

El usuario rechazó el resultado explícitamente tras revisarlo: los
clusters salían de tamaño muy desigual (algunos con un solo carácter,
otros enormes), varias agrupaciones no eran intuitivas para alguien
estudiando el idioma (mezclaba dominios que no tienen relación de
significado real, solo coincidencia estructural en el grafo), y de
todos modos habría necesitado ajuste manual para los casos borde. La
conclusión fue que un clustering automático optimiza por estructura
del grafo (qué tan conectados están los nodos entre sí), no por
significado real, que es lo que de verdad importa para organizar el
aprendizaje. Louvain no se descartó por un error de implementación:
se descartó porque optimiza la pregunta equivocada para este caso de
uso.

### 9.2 El mecanismo adoptado: clasificar radicales, heredar caracteres

En vez de inferir dominios de la estructura del grafo, se clasifican
los 242 radicales directamente por su significado real en inglés
(`RADICAL_MEANING`), a mano, uno por uno, en 9 dominios fijos:
Personas, Cuerpo, Lugares, Naturaleza, Comida, Animales, Objetos,
Acciones, Abstracto (`DOMAIN_MAP` en `build_dataset.py`, y
`CATEGORY_INFO` en `frontend/src/graph/constants.js` para las
etiquetas en español y el color de cada uno). Esta clasificación se
revisó primero a nivel de conteo de radicales por dominio, y después a
nivel de conteo de CARACTERES por dominio (no solo radicales), porque
un dominio con pocos radicales pero que son componentes muy usados
(ej. 水, agua) puede terminar representando a cientos de caracteres:
la distribución final por caracteres fue Naturaleza 868, Cuerpo 778,
Objetos 595, Personas 431, Lugares 261, Abstracto 240, Comida 149,
Animales 148, Acciones 138.

Cada carácter compuesto hereda su dominio del radical que
**dictionary-wise** lo indexa, no del primer componente que aparezca
en su descomposición: `resolve_anchor_radical()` usa primero el campo
`radical` que el propio makemeahanzi trae por carácter (el radical
tradicional de diccionario, el mismo criterio que usaría un diccionario
de papel), resuelto a su forma canónica vía `MERGE_INTO` cuando
corresponde. Solo si ese campo no existe o no resuelve a uno de los
242 radicales reales, cae de regreso al primer componente real con rol
`sem` en la descomposición (`components_of()`, sección 3). Ejemplo
verificado: 河 (río) se compone de 水 (semántico, "agua") y 可
(fonético, "poder"); el radical de diccionario es 水, así que 河
hereda Naturaleza de 水, no de 可.

`MERGE_INTO` se extendió con 11 pares adicionales específicamente
porque el campo `radical` de makemeahanzi a veces usa la forma
simplificada donde el catálogo de 242 radicales solo tiene la
tradicional (o viceversa): `马→馬, 车→車, 见→見, 贝→貝, 龙→竜, 耂→⺹,
⺗→心, 攴→攵, 肀→聿, 玉→王, ⺊→卜`. Sin estos, esos caracteres se habrían
quedado sin dominio aunque su radical real sí esté clasificado, solo
que bajo el otro codepoint.

El residuo bajó primero a 12 caracteres con lo de esta sección, y
después a **6 (0.16%)** con la sección 10 (resolución recursiva +
arreglo de KanjiVG): son casos donde ni el campo `radical` de
makemeahanzi resuelve a uno de los 242 canónicos, ni la recursión
encuentra un ancla real, ni hay ningún componente real con rol
semántico registrado en ninguna fuente (刁, 匹, 匿, 己, 巻, 网): se
dejan sin `category` (`null`) en vez de forzar una categoría
arbitraria; la UI (`DetailPanel.jsx`, `StudyMode.jsx`) simplemente no
muestra el badge de dominio cuando `category` es `null`, sin caerse ni
mostrar un valor inventado. Los 6 que quedan son puros radicales
ausentes de los 242 (匸 para 匹/匿, 己 para 巻, 网) o casos sin ningún
componente real en ninguna fuente (刁): cerrarlos a cero significaría
agregar radicales nuevos a `DOMAIN_MAP` a mano, una decisión de
clasificación, no un bug que arreglar con más código.

Esa decisión ya se tomó, carácter por carácter, en `CHARACTER_DOMAIN`
(`build_dataset.py`), que solo se consulta cuando no hay ancla. Cada uno
usa el dominio del radical equivalente que sí está clasificado: 刁
(radical Kangxi 18, 刀), 匹 y 匿 (匸, gemelo de 匚) y 网 (la forma
completa de ⺲) son Objetos; 己 ("uno mismo", como 自) y 巻 (radical 己,
igual que su forma china 卷) son Personas. Los caracteres sin dominio
quedan en 0; los componentes extra que faltaban se cerraron después
(sección 10.4).

Este residuo bajó de ~70 (1.9%) a 20 en una segunda pasada: revisando
uno por uno por qué fallaban, la mayoría (50 de 70) resultó ser el
mismo caso ya conocido (campo `radical` apuntando a la forma
simplificada cuando el catálogo de 242 solo tiene la tradicional o la
shinjitai japonesa), así que se resolvió extendiendo `MERGE_INTO` con
10 pares más: `门→門, 页→頁, 风→風, 鱼→魚, 鸟→鳥, 氺→水, 㔾→卩, 齿→歯,
龟→亀, 飞→飛`. 飞/飛 es el mismo caso que 齐/齊 (sección 2): misma
identidad léxica aunque las formas no se parezcan nada visualmente (por
eso el trazo de 飞 sigue viniendo de makemeahanzi y no de KanjiVG, ver
sección 8; para dominio semántico lo que importa es que es el mismo
carácter, no el trazo). Una tercera pasada, al agregar la resolución
recursiva de ancla (sección 10), encontró dos pares más del mismo tipo
(`黑→黒, 卤→鹵`) y bajó el residuo de 20 a 12.

**Bug real encontrado al hacer esta extensión** (no exclusivo de los 10
pares nuevos: ya afectaba a los 6 pares anteriores de la sección 2,
`马/馬, 车/車, 见/見, 贝/貝, 龙/竜, 齐/齊`): cuando un carácter se funde en
un nodo radical vía `MERGE_INTO` (`build()`, bloque "el carácter ES uno
de nuestros 243 radicales"), los campos `jlpt`/`hsk`/`freqJa`/`freqZh`
se sobreescribían sin condición. Si el mismo nodo recibía una pasada
japonesa y otra china (el orden depende del codepoint, no está
garantizado), la segunda pasada podía borrar con `None` lo que la
primera ya había puesto. Confirmado con 馬: antes de este arreglo se
quedaba con `jlpt=None` a pesar de ser N3, porque la pasada de 马
(sin datos de jouyou) se procesaba después y pisaba el campo. Arreglado
usando guardas (`if jlpt:`, `if zh_level is not None:`, etc.) en vez de
asignación directa. De paso, estos merges tampoco guardaban la forma
alterna en `variants`, así que buscar "马" en la app no encontraba nada
(la búsqueda en `TopBar.jsx` no incluía `variants` en el texto
comparado): ambos arreglos hicieron falta juntos para que 马, 车, 见,
贝, 龙, 齐 y los 10 pares nuevos queden completos y encontrables por
cualquiera de sus dos formas.

### 9.3 El toggle "Sin categoría" y por qué hacía falta

En el lienzo (`RadicalGraph.jsx`), apagar un dominio en la leyenda no
solo opaca sus nodos: los quita del todo salvo que sean un puente
directo hacia algún nodo que sigue visible con normalidad
(`dropUnnecessaryDimmed()`). El residuo sin dominio (sección 9.2) y los
~319 componentes "extra" (fonéticos fuera de la lista de 242 radicales)
no traen ningún `category` en absoluto, así que al principio quedaban
fuera de este mecanismo por completo: `isCategoryDimmed()` los daba
siempre por "no apagados" sin importar qué dominios estuvieran activos.
El efecto reportado por el usuario fue justo ese: radicales de un
dominio apagado seguían apareciendo, "pegados" a alguno de estos ~389
nodos sin relación real con el dominio que sí quería ver, y con los 9
dominios apagados a la vez el grafo nunca llegaba a vaciarse del todo.

El arreglo trata a estos ~389 nodos como un dominio virtual más
(`OTHER_CATEGORY_KEY` en `constants.js`, con su propia entrada en
`CATEGORY_INFO` y su chip "Sin categoría" en la leyenda,
`--cat-other` en `theme/tokens.css`): `categoryKeyOf(n)` resuelve
`n.category || OTHER_CATEGORY_KEY`, y tanto el apagado por opacidad
como el filtro de "puente necesario" usan esa clave de forma uniforme,
sin ningún caso especial. Apagar "Sin categoría" ahora los oculta igual
que cualquier otro dominio (salvo que sean puente real), y apagar los
10 dominios a la vez vacía el lienzo por completo.

(La sección 10 le dio dominio real a la mayoría de los extras después
de esto, así que el bucket "Sin categoría" hoy es mucho más chico que
los ~389 originales: 26 extras + 6 caracteres = 32 nodos. El mecanismo
del toggle no cambió, solo cuántos nodos caen en él por default. Desde
la sección 10.4 no cae ninguno, y el chip se esconde mientras siga así.)

## 10. Los nodos "extra" tampoco son átomos: descomposición recursiva

Los ~317 nodos "extra" (componentes fuera de los 242 radicales Y fuera
del catálogo jōyō+HSK, ej. 冎, 垔) se creaban en `resolve_component_id()`
y ahí se quedaban: `add_edges_for()` nunca corría sobre ellos, así que
nunca ganaban aristas propias ni dominio, sin importar que
`components_of()` sí tuviera datos reales para casi todos. Un
diagnóstico antes de tocar código confirmó la magnitud: **296 de 317
(93%) sí tenían descomposición real disponible**, y **273 de esos 296
(92%) habrían resuelto a un dominio real** con la misma lógica de un
solo salto que ya existía. Solo 21 eran hojas genuinas sin ningún dato.

### 10.1 Descomponer los extras: cola, no una sola pasada

Al final de `build()`, después de que radicales/caracteres/ejemplos
ilustrativos ya agregaron todo lo que iban a agregar a `extra_nodes`,
una cola procesa cada extra con `add_edges_for()` igual que a un
radical o carácter: `components_of(glyph, ...)` le da sus piezas
reales, y cada pieza se resuelve a un nodo (radical, carácter, o un
extra nuevo si nadie lo había visto todavía). Es una cola y no una
sola pasada porque descomponer un extra puede revelar un "nieto" que
todavía no existe como nodo, que a su vez hay que descomponer. En la
práctica esto satura rápido: 317 extras iniciales pasaron a 325 (solo
8 nietos nuevos), confirmando que el espacio real de componentes CJK
es finito y la mayoría de las cadenas cierran en 1-2 niveles.

Se aplica el mismo criterio que a los radicales (`is_pictographic()`,
sección 4): si el extra es un pictograma puro, su "descomposición" es
solo el trazo, no componentes reales, y se salta. Sin este cuidado
varios extras habrían ganado aristas falsas hacia trazos sueltos.

Resultado: casi todos los 317 puntos huecos del grafo ahora tienen
conexiones reales en vez de aparecer como átomos sueltos (el conteo
final de aristas está al final de la sección 10.3, después del arreglo
de KanjiVG).

### 10.2 Resolución de ancla recursiva y su efecto en el residuo de caracteres

`resolve_anchor_radical()` (sección 9.2) solo intentaba un salto: el
campo `radical` del carácter, y si no resolvía, su primer componente
semántico directo. Eso dejaba fuera casos reales donde el radical de
indexación está a 2 saltos (ej. 舎 → 吉, que no es canónico → los
componentes de 吉 son 士+口, y 士 sí es canónico). Se extendió para
recursar hasta `MAX_ANCHOR_DEPTH = 4` saltos, con dos guardas: un
`_seen` que corta cualquier ciclo (no debería haberlos en una
descomposición real, pero es una red de seguridad barata), y el mismo
chequeo `is_pictographic()` que ya se usa en todos lados, aplicado
esta vez al glifo raíz completo, no solo a los saltos intermedios.

**Ese último chequeo corrigió un bug que ya existía, no solo habilitó
la recursión**: antes, `resolve_anchor_radical()` nunca revisaba si el
carácter mismo era pictográfico antes de caer a `components_of()`. Para
un puñado de caracteres (己, 网, 匹, 卤, 默...) eso significaba usar su
descomposición de TRAZO (no componentes reales) como si fuera una
descomposición semántica real, y por pura coincidencia esos trazos a
veces "resolvían" a un radical canónico que no tenía nada que ver.
Confirmado con 己: `is_pictographic('己')` es `True`, así que su
"componente" (乚) es solo cómo se dibuja el trazo, no una pieza real.
Con el chequeo agregado, esos casos correctamente devuelven `None` en
vez de una categoría inventada por casualidad, así que el residuo
subió transitoriamente en 5 (己, 网, 匹, 卤, 默) al mismo tiempo que la
recursión resolvía otros 10 automáticamente. Revisando esos 5 uno por
uno, dos resultaron ser el mismo caso de siempre (卤→鹵, 默 vía su
propio radical 黑→黒, sección 9.2), y los otros tres (己, 网, 匹→匸) son
radicales genuinamente ausentes de los 242, no un bug.

Efecto neto: el residuo de caracteres bajó de 20 a **12** (0.3%).

### 10.3 KanjiVG perdía componentes enteros por no bajar en envoltorios de agrupación

Encontrado por el usuario comparando 黙 ("silencio") contra sus piezas
reales: el panel solo mostraba 黒 ("black", vía línea punteada,
fonético), nunca 犬 ("dog"), aunque a simple vista el kanji es
claramente 黒+犬 (la etimología real: "un perro que no ladra" ~
silencio). El bug estaba en `load_kanjivg()`: solo miraba los hijos
DIRECTOS del grupo `<g>` raíz del carácter, y si un hijo no tenía su
propio `kvg:element` lo saltaba por completo sin bajar a ver qué había
adentro.

El XML real de 黙 (verificado en `data/sources/kanjivg.xml`) tiene esta
forma:

```
<g kvg:element="黙">
  <g kvg:position="top">                          <!-- SIN kvg:element -->
    <g kvg:element="黒" kvg:part="1" kvg:position="left" kvg:phon="黒1">...</g>
    <g kvg:element="犬" kvg:position="right">...</g>
  </g>
  <g kvg:element="黒" kvg:part="2" kvg:position="bottom" kvg:phon="黒2">...</g>
</g>
```

KanjiVG parte el trazo de 黒 en dos bloques visuales no contiguos (el
"里" arriba, el "灬" abajo) y agrupa el de arriba junto con 犬 bajo un
envoltorio puramente posicional (`kvg:position="top"`) sin su propio
elemento. El parser viejo veía ese envoltorio, no encontraba
`kvg:element`, y se lo saltaba entero -- perdiendo tanto la mitad de
黒 como el único 犬 real. Solo quedaba el segundo bloque de 黒 (el
directo hijo de la raíz), de ahí que SIEMPRE apareciera como fonético
y NUNCA apareciera 犬.

Un escaneo del `kanjivg.xml` completo encontró **819 caracteres** con
al menos un envoltorio así (de ~6700 totales), pero como KanjiVG es
solo el tercer respaldo (sección 3), el impacto real en nuestro catálogo
es menor: **63 caracteres** de los que sí usan KanjiVG como fuente
perdían al menos un componente real (ej. 労, 徳, 栄, 観, 騒, 壱, 営,
帯, 発, 舗, 黙...).

`_kvg_named_parts()` baja recursivamente por estos envoltorios,
heredando la posición del envoltorio solo si el hijo real no trae la
suya propia (en 黙, 犬 sí trae `position="right"` propia, así que esa
es la que se usa). Deduplicado por componente: un mismo radical puede
aparecer partido en 2+ bloques visuales del SVG (como el 黒 de 黙), pero
para el grafo es un solo componente real, no dos aristas iguales hacia
el mismo carácter.

Efecto neto: **6 de los 63 caracteres afectados** eran parte del
residuo sin dominio (営, 壱, 帯, 発, 舗, 黙: todas formas kyūjitai
japonesas que dependían 100% de KanjiVG), y se resolvieron solos al
recuperar su componente semántico real. El residuo final de caracteres
bajó de 12 a **6**.

Conteo final del catálogo después de las tres secciones (9, 10.1,
10.2, 10.3): 242 radicales, 3668 caracteres, 326 extras, ~8444
aristas.

### 10.4 Los últimos 26 extras, asignados a mano

La curación manual dejó 26 extras sin ancla. Se asignaron uno por uno en
`EXTRA_DOMAIN` (`build_dataset.py`), que solo se consulta cuando no hay
ancla, con esta regla:

- **Variante o parte de un carácter con significado**: el dominio de ese
  carácter. ⺈ (刀), 匸 (匚), ⺺ (聿), 㐮 (襄), 𧘇 y 𱍸 (衣) son Objetos; 㑒
  (radical 人), Personas; 忩 (radical 心) y ⻭ (歯), Cuerpo; 龍 (竜), 黾 (黽)
  y ⺕ (ヨ), Animales; ⺁ (厂), Lugares; 𠂇, la mano izquierda, va con 又 en
  Acciones; 㠯 hace aquí de 𠂤, la forma de 阜, y 㐅 es la forma antigua de
  五: los dos en Abstracto.
- **Forma sin significado propio**: Abstracto, igual que マ, ノ y ハ. Son ⺀,
  龶, 𠂊, 龴, コ, 𰀁, ヰ, 𠀎, 𠀔 y 𠂈. コ, ヰ y 𠀎 se parecen a 己 y 井, pero
  solo prestan la forma, así que no heredan su dominio.

Si una curación nueva agrega otro extra sin ancla, `build_dataset.py` lo
avisa al terminar.

## 11. Curación manual de componentes de radicales

`is_pictographic()` (sección 4) marca 111 de los 242 radicales como
"pictográficos" y por eso los trata como átomos. Investigando por qué
竜, 魚 y 岡 se veían como su propia pieza mínima, se confirmó que la
regla SÍ es correcta para la enorme mayoría: de 88 radicales
pictográficos con "componentes" disponibles si se ignorara la regla,
**80 resultaron ser puramente descripciones visuales** (ej. 木 = "十"+
"八", nadie diría que "árbol" está hecho de "diez" y "ocho"; hasta 魚 =
"⺈"+"田"+"灬" es la misma clase de descripción, "así se ve la forma
dibujada", no una composición real), verificado comparando cada
componente contra el propio texto del `hint` etimológico. Ninguna
heurística automática (ni "el hint menciona el glifo", ni "cuántos
componentes tendría") separa limpiamente los pocos casos reales de los
muchos falsos: hasta 鬲 y 豆, cuyos hints SÍ nombran sus piezas
("a cauldron 口 with three legs 冂丷"), son igual de "solo descripción
visual" que 木. La única forma honesta de completar esto es revisando
radical por radical a mano.

**Herramienta**: `frontend/src/components/RadicalCurator.jsx`, montada
aparte de la app normal en `http://localhost:5190/?curate=radicals`
(nunca enlazada desde la UI). Lista los 242 radicales, prioriza los que
no tienen ningún componente (137 al momento de escribir esto, muy por
encima de los "2-3 de un trazo" que deberían quedar así), y deja elegir
de qué otros radicales del catálogo está compuesto cada uno mediante un
buscador. Guarda en `data/radical_components_manual.json` vía dos
endpoints nuevos en el backend (`GET/POST/DELETE /admin/radicals` y
`/admin/radical-components/{glyph}`, sección "Curación manual" de
`backend/app/main.py`): son endpoints de administración locales, no
pensados para el usuario final de la app.

`data/build_dataset.py` (`load_manual_radical_components()`) lee ese
archivo en cada corrida: si un radical tiene una entrada manual,
**reemplaza por completo** su descomposición automática (incluyendo el
chequeo `is_pictographic`) por la lista curada, con `role='sem'` fijo
(el objetivo es completar estructura real, no distinguir fonético de
semántico para estos casos). Una lista vacía `[]` es una confirmación
explícita de "sí lo revisé, es atómico de verdad" (distinto de `null`,
que significa "no revisado todavía"), para poder darle seguimiento al
avance de la revisión en la propia herramienta.

Primer caso confirmado y guardado como ejemplo: 岡 → 山 + 冂 (coincide
con el propio hint de la fuente, "clouds forming over a mountain").
