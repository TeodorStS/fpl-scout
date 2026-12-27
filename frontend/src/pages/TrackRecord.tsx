import { Link, useSearchParams } from 'react-router'
import { useApi, type Backtest, type BacktestAnswer, type MethodResult, type Position, type RunAnswer, type RunsAnswer } from '../api'
import { DataTable } from '../components/DataTable'
import { PageHeading } from '../components/PageHeading'
import { FailedPanel, LoadingRows, Panel } from '../components/Panels'
import { METHODS, POSITIONS, gap, season } from '../labels'

export function TrackRecord() {
  const [address] = useSearchParams()
  const runs = useApi<RunsAnswer>('/scout/runs')
  const backtest = useApi<BacktestAnswer>('/backtest/summary')
  const list = runs.data?.runs
  // The address may name a gameweek without a list, so only one of these counts.
  const chosen = list?.find((run) => String(run.gameweek) === address.get('gameweek')) ?? list?.[0]

  return (
    <>
      <div className="intro">
        <PageHeading title="Track record">Track record</PageHeading>
        <p>
          Each final list is saved before the deadline and never changed. Its best five players per position are then
          compared with the points they really got.
        </p>
      </div>
      <section>
        <h2>This season</h2>
        <p role="status" className="unseen">{runs.status === 'loading' ? 'Loading lists' : ''}</p>
        {runs.status === 'failed' && <FailedPanel what="The lists" retry={runs.retry} />}
        {runs.status === 'loading' && <LoadingRows rows={3} />}
        {list?.length === 0 && (
          <Panel>
            <h3>No list to check yet</h3>
            <p>A list counts when it was saved before the deadline. Its result appears once all its matches are played.</p>
          </Panel>
        )}
        {list && list.length > 0 && (
          <DataTable caption="Average points per pick for each final list" columns={['Gameweek', 'Projected', 'Real']}
                     rows={list.map((run) => ({
                       key: String(run.gameweek),
                       cells: [
                         <Link to={`?gameweek=${run.gameweek}`} replace preventScrollReset
                               aria-current={run === chosen || undefined}>Gameweek {run.gameweek}</Link>,
                         run.averageProjectedPoints.toFixed(1),
                         run.averagePoints?.toFixed(1) ?? 'Not finished',
                       ],
                     }))} />
        )}
        {chosen && <PastList key={chosen.gameweek} gameweek={chosen.gameweek} />}
      </section>
      <section>
        <h2>Tested on a full past season</h2>
        {backtest.status === 'failed' && <FailedPanel what="The test results" retry={backtest.retry} />}
        {backtest.status === 'loading' && <LoadingRows rows={5} />}
        {backtest.data?.results.map((result) => <PastSeason key={result.testSeason} result={result} />)}
      </section>
    </>
  )
}

function PastList({ gameweek }: { gameweek: number }) {
  const { status, data, retry } = useApi<RunAnswer>(`/scout/runs/${gameweek}`)
  if (status === 'failed') return <FailedPanel what="This list" retry={retry} />
  if (status === 'missing') return null
  if (!data) return <LoadingRows />
  return (
    <>
      <h3>The best of gameweek {gameweek}</h3>
      <p>
        {data.complete ? 'All matches of this list are played.'
          : 'Points so far. The result counts once all matches of this list are played.'}
      </p>
      <DataTable caption={`The best five players per position of gameweek ${gameweek}`}
                 columns={['Player', 'Projected', 'Real', 'Matches played']}
                 rows={data.picks.map(({ player, ...pick }) => ({
                   key: String(player.code),
                   cells: [
                     <><Link to={`/players/${player.code}`}>{player.name}</Link> <span className="muted">{POSITIONS[player.position].one}</span></>,
                     pick.projectedPoints.toFixed(1), pick.points ?? '–', pick.matchesPlayed,
                   ],
                 }))} />
    </>
  )
}

function PastSeason({ result }: { result: Backtest }) {
  const overall = result.methods.filter((row) => row.position === 'ALL')
    .toSorted((one, other) => other.pointsPerPick - one.pointsPerPick)
  const unsure = overall.filter((row) => row.modelAdvantage && row.modelAdvantage.low <= 0 && row.modelAdvantage.high >= 0)
  return (
    <>
      <p>
        The model replayed {season(result.testSeason)} from gameweek {result.firstGameweek} to {result.lastGameweek} and
        saw only what was known before each deadline, except that it had the final dates of moved matches. Its settings
        came from earlier seasons. These are the real points per pick over the next {result.horizon} matches.
      </p>
      <DataTable caption={`Points per pick in ${season(result.testSeason)}`}
                 columns={['Method', 'Points per pick', 'FPL Scout’s lead', '95% range of the lead']}
                 rows={overall.map((row) => ({
                   key: row.method,
                   cells: [METHODS[row.method] ?? row.method, row.pointsPerPick.toFixed(1),
                     row.modelAdvantage ? gap(row.modelAdvantage.mean) : '–',
                     row.modelAdvantage ? `${gap(row.modelAdvantage.low)} to ${gap(row.modelAdvantage.high)}` : '–'],
                 }))} />
      {unsure.length > 0 && (
        <p>
          <strong>The lead over {unsure.map((row) => METHODS[row.method]?.toLowerCase()).join(' and ')} could be
          luck,</strong> because its range includes zero.
        </p>
      )}
      <h3>By position</h3>
      <ByPosition methods={result.methods} order={overall.map((row) => row.method)} />
      <ul role="list" className="explained">
        <li><strong>The crowd:</strong> the players whom most managers were buying.</li>
        <li><strong>Points per game:</strong> the best average of the season so far.</li>
        <li><strong>Form:</strong> the best average of the last matches.</li>
        <li><strong>Random starter:</strong> any regular starter at a similar price.</li>
      </ul>
      {result.testSeason === '2025-26' && (
        <p className="muted">
          This is the second run. The first gave 15.0 points per pick, because missing defensive numbers from an earlier
          season were read as zero. That was repaired and no setting was changed.
        </p>
      )}
    </>
  )
}

function ByPosition({ methods, order }: { methods: MethodResult[]; order: string[] }) {
  return (
    <DataTable caption="Points per pick by position" columns={['Position', ...order.map((method) => METHODS[method] ?? method)]}
               rows={(Object.keys(POSITIONS) as Position[]).map((position) => ({
                 key: position,
                 cells: [POSITIONS[position].many, ...order.map((method) => methods
                   .find((row) => row.position === position && row.method === method)?.pointsPerPick.toFixed(1) ?? '–')],
               }))} />
  )
}
