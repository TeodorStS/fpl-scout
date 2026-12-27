import { useCallback } from 'react'
import { useSearchParams } from 'react-router'
import { useApi, type ScoutAnswer } from '../api'
import { FilterBar } from '../components/FilterBar'
import { FixtureLegend } from '../components/FixtureStrip'
import { PageHeading } from '../components/PageHeading'
import { FailedPanel, LoadingRows, Panel } from '../components/Panels'
import { PicksTable } from '../components/PicksTable'
import { readFilters, writeFilters, type Filters } from '../filters'
import { moment } from '../labels'

const SHOWN = 20

export function Picks() {
  const [address, setAddress] = useSearchParams()
  const filters = readFilters(address)
  const query = writeFilters(filters)
  query.set('limit', String(SHOWN))
  const { status, data, retry } = useApi<ScoutAnswer>(`/scout?${query}`)

  // Replaced and not added, so that Back leaves the page instead of undoing one filter after the other.
  const change = useCallback((next: Filters) => setAddress(writeFilters(next), { replace: true }), [setAddress])
  const loading = status === 'loading'

  return (
    <>
      <div className="intro">
        <PageHeading title="Picks">{data ? `Picks for gameweek ${data.asOfGameweek}` : 'Picks'}</PageHeading>
        {data && (
          <p>
            Deadline {moment(data.deadline)} your time. Ranked by projected points over the next {data.horizonFixtures}{' '}
            matches, value for the price and what managers are buying.{' '}
            {data.type === 'FINAL' ? 'This is the final list for this gameweek.'
              : 'These are early picks. The final list is made shortly before the deadline.'}
          </p>
        )}
      </div>
      <FilterBar filters={filters} onChange={change} />
      <div className="list-head">
        <p role="status">{loading ? 'Loading picks' : data ? count(data) : ''}</p>
        <FixtureLegend />
      </div>
      {status === 'failed' && <FailedPanel what="The picks" retry={retry} />}
      {loading && !data && <LoadingRows />}
      {data && data.picks.length === 0 && (
        <Panel>
          <h2>No player matches these filters</h2>
          <p>Try a higher price, another position, or players that more managers own.</p>
          <button type="button" className="button" onClick={() => setAddress({}, { replace: true })}>Clear filters</button>
        </Panel>
      )}
      {data && data.picks.length > 0 && (
        <div aria-busy={loading}>
          <PicksTable picks={data.picks} caption={`Ranked picks for gameweek ${data.asOfGameweek}`} />
        </div>
      )}
      {!filters.withDoubts && <p className="note">Injured, suspended and doubtful players are left out.</p>}
    </>
  )
}

function count({ total, picks }: ScoutAnswer) {
  if (total > picks.length) return `The best ${picks.length} of ${total} players`
  return total === 1 ? '1 player' : `${total} players`
}
