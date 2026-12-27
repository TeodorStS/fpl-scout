import { Link } from 'react-router'
import type { Pick } from '../api'
import { POSITIONS, price } from '../labels'
import { FixtureStrip } from './FixtureStrip'
import { WarningTags } from './Tags'

/**
 * One table for all sizes. On a narrow screen the style sheet turns each row into a card. The roles are
 * written out because browsers forget that it is a table once its rows are laid out in another way.
 */
export function PicksTable({ picks, caption }: { picks: Pick[]; caption: string }) {
  return (
    <table className="picks" role="table">
      <caption className="unseen">{caption}</caption>
      <thead role="rowgroup">
        <tr role="row">
          <th scope="col" role="columnheader">Rank</th>
          <th scope="col" role="columnheader">Player</th>
          <th scope="col" role="columnheader">Why</th>
          <th scope="col" role="columnheader">Next 4 matches</th>
          <th scope="col" role="columnheader" className="number">Price</th>
          <th scope="col" role="columnheader" className="number">Owned</th>
          <th scope="col" role="columnheader" className="number">Projected</th>
        </tr>
      </thead>
      <tbody role="rowgroup">
        {picks.map(({ rank, player, reason, upcoming, ...pick }) => (
          <tr key={player.code} role="row">
            <td role="cell" className="rank big">{rank}</td>
            <th scope="row" role="rowheader" className="name">
              <Link to={`/players/${player.code}`}>{player.name}</Link>
              <span>{POSITIONS[player.position].one}, {player.team.name}</span>
            </th>
            <td role="cell" className="why">{reason.summary}<WarningTags codes={reason.warnings} /></td>
            <td role="cell" className="next"><FixtureStrip matches={upcoming} /></td>
            <td role="cell" className="number cost">{price(pick.price)}</td>
            <td role="cell" className="number owned">{pick.ownershipPct}%</td>
            <td role="cell" className="number points big">{pick.projectedPoints.toFixed(1)}</td>
          </tr>
        ))}
      </tbody>
    </table>
  )
}
