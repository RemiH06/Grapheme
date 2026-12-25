import { CATEGORY_INFO, CATEGORY_ORDER, OTHER_CATEGORY_KEY } from '../graph/constants'

export default function Legend({ filters, setFilters, hasOther }) {
  function toggle(key) {
    setFilters((f) => {
      const next = new Set(f.activeCategories)
      if (next.has(key)) next.delete(key)
      else next.add(key)
      return { ...f, activeCategories: next }
    })
  }

  return (
    <div className="legend">
      {CATEGORY_ORDER.filter((key) => hasOther || key !== OTHER_CATEGORY_KEY).map((key) => {
        const info = CATEGORY_INFO[key]
        const off = !filters.activeCategories.has(key)
        return (
          <button key={key} className={`chip${off ? ' off' : ''}`} title={info.hint} onClick={() => toggle(key)}>
            <span className="dot" style={{ background: `var(${info.varName})` }} />
            {info.label}
          </button>
        )
      })}
    </div>
  )
}
