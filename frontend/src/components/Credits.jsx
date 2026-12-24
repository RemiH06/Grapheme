import { CloseIcon } from './icons'

// Las licencias de los datos piden este crédito; la AGPL pide ofrecer el código a quien usa la web.
const SOURCES = [
  ['KanjiVG', 'https://github.com/KanjiVG/kanjivg', 'CC BY-SA 3.0', 'Trazos y piezas de los caracteres japoneses. © Ulrich Apel.'],
  ['makemeahanzi', 'https://github.com/skishore/makemeahanzi', 'LGPL-3.0 y Arphic Public License', 'Piezas y trazos de los caracteres chinos. Deriva de Unihan, CJKlib y las fuentes de Arphic Technology.'],
  ['KANJIDIC', 'https://www.edrdg.org/wiki/index.php/KANJIDIC_Project', 'CC BY-SA 4.0', 'Lecturas, significados y frecuencia de los kanji. © Electronic Dictionary Research and Development Group.'],
  ['kanji-data', 'https://github.com/davidluzgouveia/kanji-data', 'MIT', 'KANJIDIC en JSON, con los niveles JLPT de Jonathan Waller.'],
  ['chinese-hsk-and-frequency-lists', 'https://github.com/alyssabedard/chinese-hsk-and-frequency-lists', 'MIT y CC BY-SA 4.0', 'Hanzi HSK 3.0, pinyin y frecuencia.'],
]

export default function Credits({ open, onClose }) {
  if (!open) return null
  return (
    <div className="modal-backdrop open" onClick={(e) => e.target === e.currentTarget && onClose()}>
      <div className="modal credits">
        <div className="modal-head">
          <h2>Acerca de Grapheme</h2>
          <button className="panel-close" aria-label="Cerrar" onClick={onClose}>
            <CloseIcon />
          </button>
        </div>
        <div className="modal-body">
          <p>
            Hecho por RemLam. El <a href="https://github.com/RemiH06/Grapheme">código</a> es libre, bajo AGPL-3.0. Lo que
            dibujas se reconoce en tu navegador y no se envía a ningún lado.
          </p>
          <h3>De dónde salen los datos</h3>
          <ul>
            {SOURCES.map(([name, url, license, use]) => (
              <li key={name}>
                <a href={url}>{name}</a> ({license}). {use}
              </li>
            ))}
          </ul>
          <p>Los datos están adaptados: se combinaron, se corrigieron a mano y se simplificaron los trazos.</p>
        </div>
      </div>
    </div>
  )
}
