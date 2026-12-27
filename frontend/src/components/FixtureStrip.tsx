import type { Match } from '../api'
import { DIFFICULTIES } from '../labels'

/** The next matches as small coloured boxes. The colour is also said in words, for people who can't see it. */
export function FixtureStrip({ matches }: { matches: Match[] }) {
  return (
    <ul role="list" className="fixtures">
      {matches.map((match) => {
        const { word, className } = DIFFICULTIES[match.difficulty]
        return (
          <li key={`${match.gameweek} ${match.opponent.shortName}`} className={className}>
            <span aria-hidden="true">{match.opponent.shortName}<br />{match.home ? 'H' : 'A'}</span>
            <span className="unseen">
              Gameweek {match.gameweek}: {match.opponent.name} {match.home ? 'at home' : 'away'}, {word.toLowerCase()}
            </span>
          </li>
        )
      })}
    </ul>
  )
}

export function FixtureLegend() {
  return (
    <p className="legend" aria-hidden="true">
      {Object.values(DIFFICULTIES).map(({ word, className }) => <span key={word} className={className}>{word}</span>)}
    </p>
  )
}
