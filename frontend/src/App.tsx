import { Link, NavLink, Route, Routes } from 'react-router'
import { useApi, type Meta } from './api'
import { moment } from './labels'
import { About } from './pages/About'
import { NotFound } from './pages/NotFound'
import { Picks } from './pages/Picks'
import { Player } from './pages/Player'
import { TrackRecord } from './pages/TrackRecord'

export function App() {
  const { data: meta } = useApi<Meta>('/meta')
  return (
    <div className="app">
      <a className="skip" href="#heading">Skip to main content</a>
      <header className="site-header">
        <div className="wrap">
          <Link className="site-name" to="/">FPL Scout</Link>
          <nav aria-label="Main">
            <ul>
              <li><NavLink to="/" end>Picks</NavLink></li>
              <li><NavLink to="/track-record">Track record</NavLink></li>
              <li><NavLink to="/about">How it works</NavLink></li>
            </ul>
          </nav>
        </div>
      </header>
      {meta?.stale && (
        <aside className="stale" aria-label="Out of date">
          <p className="wrap">
            <strong>These picks may be out of date.</strong> The last update was {moment(meta.dataAsOf)}, and the newest
            one has not arrived. Check prices in the game before you use them.
          </p>
        </aside>
      )}
      <main className="wrap">
        <Routes>
          <Route path="/" element={<Picks />} />
          <Route path="/players/:code" element={<Player />} />
          <Route path="/track-record" element={<TrackRecord />} />
          <Route path="/about" element={<About meta={meta} />} />
          <Route path="*" element={<NotFound />} />
        </Routes>
      </main>
      <footer>
        <div className="wrap">
          <p>
            Calculated by FPL Scout from public <a href="https://fantasy.premierleague.com" rel="noreferrer">Fantasy
            Premier League</a> data. Not affiliated with or endorsed by the Premier League. Free and non-commercial.
            Projections can be wrong.
          </p>
          {meta && <p>Data from {moment(meta.dataAsOf)}. Model {meta.modelVersion}.</p>}
          <p className="footer-links">
            <Link to="/about#privacy">Privacy notice</Link>
            {meta?.contactEmail && <a href={`mailto:${meta.contactEmail}`}>{meta.contactEmail}</a>}
          </p>
        </div>
      </footer>
    </div>
  )
}
