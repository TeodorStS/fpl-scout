import { Link } from 'react-router'
import type { Meta } from '../api'
import { PageHeading } from '../components/PageHeading'

export function About({ meta }: { meta?: Meta }) {
  const contact = meta?.contactEmail
    ? <a href={`mailto:${meta.contactEmail}`}>{meta.contactEmail}</a>
    : <a href="https://github.com/TeodorStS/fpl-scout" rel="noreferrer">the project on GitHub</a>
  return (
    <div className="text">
      <PageHeading title="How it works">How it works</PageHeading>
      <section>
        <h2>From data to a rank</h2>
        <ol>
          <li><strong>Clubs:</strong> how strong each attack and defence is, from the chances in past matches. Old matches count less.</li>
          <li><strong>Minutes:</strong> how likely a player is to start and stay on, from recent matches and the player’s status.</li>
          <li><strong>Chances:</strong> how many goals and assists a player’s chances are worth, and how often a keeper makes saves. With few minutes played, the estimate stays close to the average.</li>
          <li><strong>Points:</strong> all of this turned into points for each of the next 4 matches with the game’s own scoring rules.</li>
          <li><strong>Rank:</strong> 70% projected points, 25% value for the price and 5% what managers are buying, compared with players in the same position.</li>
        </ol>
      </section>
      <section>
        <h2>What it can’t do</h2>
        <ul>
          <li>It doesn’t know line-ups, tactics or anything a manager says.</li>
          <li>When a regular starter is out, it doesn’t give the replacement more minutes.</li>
          <li>Big scores are mostly unpredictable, also for this model.</li>
          <li>Its lead over simple methods is small. The <Link to="/track-record">track record</Link> shows how small.</li>
        </ul>
      </section>
      <section>
        <h2>When lists are made</h2>
        <p>
          Early picks are made from the daily data. The final list is made about an hour before the deadline and never
          changed afterwards. Only final lists count in the track record.
        </p>
      </section>
      <section>
        <h2 id="privacy" tabIndex={-1}>Privacy notice</h2>
        <h3>If you visit</h3>
        <p>
          There are no accounts, cookies, analytics or advertising, and nothing is loaded from other companies. Your
          browser sends your IP address to the server, which needs it to answer.
        </p>
        <h3>If you are a player</h3>
        <p>
          The site uses public Fantasy Premier League data: name, club, price, ownership, match statistics and whether a
          player is available, injured, suspended or doubtful. It does so to compare players for a free game, on the basis of legitimate interests
          (Article 6(1)(f) of the GDPR). It never stores the text of injury news, or photos.
        </p>
        <p>
          Exact copies of the source are deleted after 12 months, and everything else about players
          after 2 years. Names stay until their whole season is that old, which is almost 3 years at most.
        </p>
        <p>
          If you want to see or correct your data, or want to be left out, write to {contact}. You will get an answer
          within one month. You can also complain to the <a href="https://www.dataprotection.ie" rel="noreferrer">Data
          Protection Commission</a> in Ireland.
        </p>
      </section>
      <section>
        <h2>Source</h2>
        <p>
          The code is open: <a href="https://github.com/TeodorStS/fpl-scout" rel="noreferrer">TeodorStS/fpl-scout on GitHub</a>.
        </p>
      </section>
    </div>
  )
}
