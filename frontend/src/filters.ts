import type { Position } from './api'
import { POSITIONS } from './labels'

export const CHEAPEST = 4
/** The end of the slider means that any price will do. */
export const ANY_PRICE = 15

export interface Filters { position: Position | null; maxPrice: number; rare: boolean; withDoubts: boolean }

/** Reads the filters from the page's address. Someone may have edited it, so a wrong value counts as not set. */
export function readFilters(address: URLSearchParams): Filters {
  const position = address.get('position') ?? ''
  const maxPrice = Number(address.get('maxPrice') ?? ANY_PRICE)
  return {
    position: Object.hasOwn(POSITIONS, position) ? (position as Position) : null,
    maxPrice: maxPrice >= CHEAPEST && maxPrice <= ANY_PRICE ? Math.round(maxPrice * 2) / 2 : ANY_PRICE,
    rare: address.get('differential') === 'true',
    withDoubts: address.get('includeDoubtful') === 'true',
  }
}

/** The page's address uses the API's own names, and leaves out what is not set. */
export function writeFilters({ position, maxPrice, rare, withDoubts }: Filters): URLSearchParams {
  const address = new URLSearchParams()
  if (position) address.set('position', position)
  if (maxPrice < ANY_PRICE) address.set('maxPrice', String(maxPrice))
  if (rare) address.set('differential', 'true')
  if (withDoubts) address.set('includeDoubtful', 'true')
  return address
}
