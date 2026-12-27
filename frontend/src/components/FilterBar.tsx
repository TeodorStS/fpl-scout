import { useEffect, useState } from 'react'
import type { Position } from '../api'
import { ANY_PRICE, CHEAPEST, type Filters } from '../filters'
import { POSITIONS, price } from '../labels'

const WAIT_MS = 250

export function FilterBar({ filters, onChange }: { filters: Filters; onChange: (filters: Filters) => void }) {
  return (
    <search className="panel filters">
      <fieldset className="choices">
        <legend className="unseen">Position</legend>
        <label><input type="radio" name="position" checked={!filters.position}
                      onChange={() => onChange({ ...filters, position: null })} />All</label>
        {(Object.keys(POSITIONS) as Position[]).map((code) => (
          <label key={code}>
            <input type="radio" name="position" checked={filters.position === code}
                   onChange={() => onChange({ ...filters, position: code })} />
            <span aria-hidden="true">{code}</span>
            <span className="unseen">{POSITIONS[code].many}</span>
          </label>
        ))}
      </fieldset>
      <PriceFilter value={filters.maxPrice} onChange={(maxPrice) => onChange({ ...filters, maxPrice })} />
      <label className="check">
        <input type="checkbox" checked={filters.rare} onChange={(event) => onChange({ ...filters, rare: event.target.checked })} />
        Owned by 10% or less
      </label>
      <label className="check">
        <input type="checkbox" checked={filters.withDoubts}
               onChange={(event) => onChange({ ...filters, withDoubts: event.target.checked })} />
        Include injured and doubtful
      </label>
    </search>
  )
}

/** Moving the slider passes many prices, so this waits until it rests before the list is asked for. */
function PriceFilter({ value, onChange }: { value: number; onChange: (price: number) => void }) {
  const [shown, setShown] = useState(value)
  useEffect(() => setShown(value), [value])
  useEffect(() => {
    if (shown === value) return
    const timer = setTimeout(() => onChange(shown), WAIT_MS)
    return () => clearTimeout(timer)
  }, [shown, value, onChange])

  const text = shown >= ANY_PRICE ? 'Any price' : price(shown)
  return (
    <div className="price">
      <label htmlFor="price">Highest price</label>
      <output htmlFor="price" aria-hidden="true">{text}</output>
      <input id="price" type="range" min={CHEAPEST} max={ANY_PRICE} step={0.5} value={shown} aria-valuetext={text}
             onChange={(event) => setShown(Number(event.target.value))} />
    </div>
  )
}
