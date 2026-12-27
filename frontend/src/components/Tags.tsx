import { DRIVERS, WARNINGS } from '../labels'

export function WarningTags({ codes }: { codes: string[] }) {
  const known = codes.filter((code) => WARNINGS[code])
  return known.length > 0 && (
    <ul role="list" className="tags">{known.map((code) => <li key={code} className="tag warn">{WARNINGS[code]!.word}</li>)}</ul>
  )
}

export function DriverTags({ codes }: { codes: string[] }) {
  const known = codes.filter((code) => DRIVERS[code])
  return known.length > 0 && (
    <ul role="list" className="tags">{known.map((code) => <li key={code} className="tag">{DRIVERS[code]}</li>)}</ul>
  )
}
