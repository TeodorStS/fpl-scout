import type { CSSProperties } from 'react'
import { Link, useParams } from 'react-router'
import { useApi, type Pick, type PlayerAnswer } from '../api'
import { PageHeading } from '../components/PageHeading'
import { FailedPanel, LoadingRows } from '../components/Panels'
import { DriverTags } from '../components/Tags'
import { COMPONENTS, DIFFICULTIES, POSITIONS, WARNINGS, price } from '../labels'

export function Player() {
  const { code } = useParams()
  // A new page for each player, so that nobody's numbers stay under another name.
  return <PlayerPage key={code} code={code!} />
}

function PlayerPage({ code }: { code: string }) {
  const { status, data, retry } = useApi<PlayerAnswer>(`/players/${encodeURIComponent(code)}`)
  if (status === 'failed') {
    return (
      <>
        <PageHeading title="Player">Player</PageHeading>
        <FailedPanel what="This player" retry={retry} />
      </>
    )
  }
  if (status === 'missing') return <Missing />
  return (
    <>
      <p role="status" className="unseen">{data ? '' : 'Loading player'}</p>
      {data ? <Details pick={data.pick} gameweek={data.asOfGameweek} /> : <LoadingRows />}
    </>
  )
}

/** The same words for every reason, so that nobody can tell who asked to be left out. */
function Missing() {
  return (
    <div className="panel message">
      <PageHeading title="Player not available">This player is not available</PageHeading>
      <p>The scout has no page for this player. The link may be old, or the player is not in the current list.</p>
      <Link to="/">See the current picks</Link>
    </div>
  )
}

function Details({ pick, gameweek }: { pick: Pick; gameweek: number }) {
  const { player, reason, upcoming, components } = pick
  const { one, many } = POSITIONS[player.position]
  const parts = COMPONENTS.filter(({ key }) => components[key])
  return (
    <>
      <Link className="back" to="/">All picks</Link>
      <div className="player-head">
        <div>
          <PageHeading title={player.name}>{player.name}</PageHeading>
          <p>{one}, {player.team.name}</p>
        </div>
        <dl className="facts">
          <div><dt>Projected, next {upcoming.length}</dt><dd>{pick.projectedPoints.toFixed(1)}</dd></div>
          <div><dt>Price</dt><dd>{price(pick.price)}</dd></div>
          <div><dt>Owned</dt><dd>{pick.ownershipPct}%</dd></div>
          <div><dt>Rank, {many.toLowerCase()}</dt><dd>{pick.rank}</dd></div>
        </dl>
      </div>
      {reason.warnings.filter((warning) => WARNINGS[warning]).map((warning) => (
        <p key={warning} className="warning"><strong>{WARNINGS[warning]!.word}.</strong> {WARNINGS[warning]!.meaning}</p>
      ))}
      <div className="columns">
        <section>
          <h2>Why this rank</h2>
          <p className="lead">{reason.summary}</p>
          <DriverTags codes={reason.drivers} />
          {parts.length > 0 && (
            <>
              <h3>Compared with other {many.toLowerCase()}</h3>
              <ul role="list" className="parts">
                {parts.map(({ key, name, value }) => {
                  const part = components[key]!
                  return (
                    <li key={key}>
                      <p><strong>{name}</strong> <span>{value(part.value, pick)}</span></p>
                      <div className="bar" aria-hidden="true"><div style={{ '--share': `${part.percentile}%` } as CSSProperties} /></div>
                      <p className="muted">Ahead of {part.percentile}% of likely starters</p>
                    </li>
                  )
                })}
              </ul>
            </>
          )}
        </section>
        <section>
          <h2>Next {upcoming.length} matches</h2>
          <ol role="list" className="panel matches">
            {upcoming.map((match) => {
              const { word, className } = DIFFICULTIES[match.difficulty]
              return (
                <li key={`${match.gameweek} ${match.opponent.shortName}`}>
                  <span className="muted"><abbr title="Gameweek">GW</abbr> {match.gameweek}</span>
                  <span><strong>{match.opponent.name}</strong> {match.home ? 'at home' : 'away'}</span>
                  <span className={`tag ${className}`}>{word}</span>
                </li>
              )
            })}
          </ol>
          <p className="muted">
            Easier and harder come from the goals and chances of both clubs, and not from the game’s own rating. From the
            list for gameweek {gameweek}.
          </p>
        </section>
      </div>
    </>
  )
}
