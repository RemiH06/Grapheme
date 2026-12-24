# -*- coding: utf-8 -*-
"""
Genera backend/app/data/recognizer.json: las plantillas del identificador
de caracteres escritos a mano (frontend/src/utils/recognizer.js).

Cada plantilla es [glifo, nodo, trazos, piezas]:
  - glifo: lo que se dibujo (puede ser una variante, ej. 氵).
  - nodo: el nodo del grafo al que lleva (氵 -> 水).
  - trazos: [x0, y0, x1, y1, ...] por trazo, enteros 0-255, ya simplificados.
  - piezas: [nodo de la pieza, [indices de sus trazos]]. Solo las que el
    grafo reconoce como piezas de ese nodo, a cualquier profundidad.

De donde salen los trazos, en este orden: KanjiVG, makemeahanzi, y si
ninguno trae la pieza suelta, se recorta de un caracter que la contiene.
Los caracteres que estan en ambas fuentes llevan dos plantillas, porque
la forma japonesa y la china de un mismo caracter pueden diferir.

Uso (despues de build_dataset.py):
    cd data
    python build_recognizer.py
"""
import json
import xml.etree.ElementTree as ET
from collections import defaultdict

from build_dataset import MERGE_INTO
from build_strokes import GRAPH_PATH, KANJIVG_NS, ROOT, SOURCES_DIR, path_to_polyline

OUT_PATH = ROOT / "backend" / "app" / "data" / "recognizer.json"
IDS_ARITY = {**{c: 2 for c in '⿰⿱⿴⿵⿶⿷⿸⿹⿺⿻'}, '⿲': 3, '⿳': 3}
SIMPLIFY_EPS = 1.6  # en unidades de 0-255


def load_kanjivg():
    """glifo -> (trazos, [(nombre, indices)]), y variante -> forma original."""
    glyphs, originals = {}, {}
    for kanji in ET.parse(SOURCES_DIR / 'kanjivg.xml').getroot():
        root = kanji.find('g')
        glyph = root.get(KANJIVG_NS + 'element') if root is not None else None
        if not glyph or glyph in glyphs:
            continue
        strokes, groups = [], {}

        def walk(el):
            own = []
            for child in el:
                tag = child.tag.split('}')[-1]
                if tag == 'path':
                    own.append(len(strokes))
                    strokes.append(path_to_polyline(child.get('d')))
                elif tag == 'g':
                    own += walk(child)
            name = el.get(KANJIVG_NS + 'element')
            if name:
                original = el.get(KANJIVG_NS + 'original')
                if original and original != name:
                    originals.setdefault(name, original)
                # kvg:part parte un mismo componente en varios grupos (丁 en 可)
                part = el.get(KANJIVG_NS + 'part')
                key = (name, el.get(KANJIVG_NS + 'number')) if part else (name, id(el))
                groups.setdefault(key, []).extend(own)
            return own

        walk(root)
        if strokes:
            glyphs[glyph] = (strokes, [(k[0], sorted(set(v))) for k, v in groups.items()])
    return glyphs, originals


def parse_ids(s):
    pos = 0

    def step():
        nonlocal pos
        if pos >= len(s):
            return '？'
        c = s[pos]
        pos += 1
        return [step() for _ in range(IDS_ARITY[c])] if c in IDS_ARITY else c

    return step()


def load_makemeahanzi():
    """glifo -> (trazos, [(nombre, indices)]) a partir de medians y matches."""
    groups = {}
    with open(SOURCES_DIR / 'makemeahanzi_dictionary.txt', encoding='utf-8') as f:
        for line in f:
            d = json.loads(line)
            tree, by_path, named = parse_ids(d['decomposition']), defaultdict(list), []
            for i, path in enumerate(d['matches']):
                for depth in range(1, len(path or []) + 1):
                    by_path[tuple(path[:depth])].append(i)
            for path, idx in by_path.items():
                node = tree
                for step in path:
                    node = node[step] if isinstance(node, list) and step < len(node) else None
                if isinstance(node, str) and node != '？':
                    named.append((node, idx))
            groups[d['character']] = named
    glyphs = {}
    with open(SOURCES_DIR / 'makemeahanzi_graphics.txt', encoding='utf-8') as f:
        for line in f:
            d = json.loads(line)
            strokes = [[(x, 900 - y) for x, y in s] for s in d['medians']]
            glyphs[d['character']] = (strokes, groups.get(d['character'], []))
    return glyphs


def simplify(points):
    """Douglas-Peucker: quita los puntos que no cambian la forma."""
    if len(points) < 3:
        return points
    (x0, y0), (x1, y1) = points[0], points[-1]
    dx, dy = x1 - x0, y1 - y0
    length = (dx * dx + dy * dy) ** 0.5

    def off(p):
        if length < 1e-9:
            return ((p[0] - x0) ** 2 + (p[1] - y0) ** 2) ** 0.5
        return abs(dy * (p[0] - x0) - dx * (p[1] - y0)) / length

    k = max(range(1, len(points) - 1), key=lambda i: off(points[i]))
    if off(points[k]) <= SIMPLIFY_EPS:
        return [points[0], points[-1]]
    return simplify(points[:k + 1])[:-1] + simplify(points[k:])


def pack(strokes):
    xs = [p[0] for s in strokes for p in s]
    ys = [p[1] for s in strokes for p in s]
    k = 255 / (max(max(xs) - min(xs), max(ys) - min(ys)) or 1)
    out = []
    for s in strokes:
        pts = simplify([((x - min(xs)) * k, (y - min(ys)) * k) for x, y in s])
        out.append([round(v) for p in pts for v in p])
    return out


def main():
    graph = json.loads(GRAPH_PATH.read_text(encoding='utf-8'))
    glyph_of = {n['id']: n['glyph'] for k in ('radicals', 'characters', 'extras') for n in graph[k]}
    nodes = set(glyph_of.values())
    pieces_of = defaultdict(set)
    for e in graph['edges']:
        pieces_of[glyph_of[e['to']]].add(glyph_of[e['from']])

    kvg, originals = load_kanjivg()
    mmh = load_makemeahanzi()
    radicals = {r['glyph'] for r in graph['radicals']}
    variants = {v: r['glyph'] for r in graph['radicals'] for v in r['variants'] if v not in nodes}
    variants |= {v: r for v, r in MERGE_INTO.items() if r in nodes and v not in nodes}
    variants |= {v: o for v, o in originals.items() if o in radicals and v not in nodes and v not in variants}

    def node_of(name):
        return name if name in nodes else variants.get(name)

    def all_pieces(glyph):
        seen, todo = set(), [glyph]
        while todo:
            for p in pieces_of[todo.pop()]:
                if p not in seen:
                    seen.add(p)
                    todo.append(p)
        return seen

    templates, covered = [], set()

    def add(name, strokes, groups):
        node = node_of(name)
        valid, pieces, seen = all_pieces(node), [], set()
        for piece, idx in groups:
            piece = node_of(piece)
            key = (piece, tuple(idx))
            if piece in valid and 1 < len(idx) < len(strokes) and key not in seen:
                seen.add(key)
                pieces.append([piece, idx])
        templates.append([name, node, pack(strokes), pieces])
        covered.add(name)

    wanted = sorted(nodes | set(variants))
    for name in wanted:
        for source in (kvg, mmh):
            if name in source:
                add(name, *source[name])

    # Piezas que ninguna fuente trae sueltas: se recortan del caracter mas simple que las contiene
    crops = {}
    for source in (kvg, mmh):
        for strokes, groups in source.values():
            for piece, idx in groups:
                if piece in covered or node_of(piece) is None or len(idx) >= len(strokes):
                    continue
                if piece not in crops or len(strokes) < crops[piece][0]:
                    crops[piece] = (len(strokes), [strokes[i] for i in idx])
    for piece, (_, strokes) in sorted(crops.items()):
        add(piece, strokes, [])

    OUT_PATH.write_text(json.dumps(templates, ensure_ascii=False, separators=(',', ':')), encoding='utf-8')
    reachable = {t[1] for t in templates}
    print(f"plantillas={len(templates)} variantes={len(set(variants) & covered)} recortadas={len(crops)} "
          f"nodos={len(reachable)}/{len(nodes)} sin plantilla={sorted(nodes - reachable)} "
          f"{OUT_PATH.stat().st_size / 1e6:.1f} MB -> {OUT_PATH}")


if __name__ == '__main__':
    main()
