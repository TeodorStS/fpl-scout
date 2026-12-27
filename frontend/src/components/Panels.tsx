import type { ReactNode } from 'react'

export function Panel({ children }: { children: ReactNode }) {
  return <div className="panel message">{children}</div>
}

export function FailedPanel({ what, retry }: { what: string; retry: () => void }) {
  return (
    <div className="panel message" role="alert">
      <h2>{what} did not load</h2>
      <p>The scout’s server did not answer. Please try again in a minute.</p>
      <button type="button" className="button" onClick={retry}>Try again</button>
    </div>
  )
}

/** Grey shapes in place of rows. The words for it are in the status line of the page. */
export function LoadingRows({ rows = 6 }: { rows?: number }) {
  return (
    <div className="panel loading" aria-hidden="true">
      {Array.from({ length: rows }, (_, row) => <div key={row}><span /><span /></div>)}
    </div>
  )
}
