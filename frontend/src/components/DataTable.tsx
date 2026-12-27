import { useId, type ReactNode } from 'react'

/** A table of numbers. The first cell names the row. When it is too wide, it scrolls and that cell stays. */
export function DataTable({ caption, columns, rows }: {
  caption: string
  columns: string[]
  rows: { key: string; cells: ReactNode[] }[]
}) {
  const id = useId()
  return (
    <div className="scroll" tabIndex={0} role="region" aria-labelledby={id}>
      <table className="data">
        <caption id={id} className="unseen">{caption}</caption>
        <thead>
          <tr>{columns.map((column) => <th key={column} scope="col">{column}</th>)}</tr>
        </thead>
        <tbody>
          {rows.map(({ key, cells: [name, ...values] }) => (
            <tr key={key}>
              <th scope="row">{name}</th>
              {values.map((value, column) => <td key={columns[column + 1]}>{value}</td>)}
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  )
}
