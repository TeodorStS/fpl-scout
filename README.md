# FPL Scout

Ranks Fantasy Premier League players for the next four matches and says why, in one sentence each. It collects public FPL data every day, projects every player's points with its own model, and keeps a list from before each deadline so that the picks can be checked afterwards.

Built with Java 17, Spring Boot, MongoDB and React.

![The ranked list with the reason, the next matches, price and ownership of each pick](docs/images/picks.png)

*From the demo below. All players and clubs in it are invented.*

## Try it

You need only Docker.

```shell
git clone https://github.com/TeodorStS/fpl-scout.git
cd fpl-scout
docker compose up --build
```

Then open <http://localhost:8080>. The first start takes a few minutes. The demo uses invented players, never contacts FPL and keeps nothing: `docker compose down` removes it. Only the test on a full past season, on the Track record page, is real.

All Java tests, also without Java on your computer:

```shell
docker compose run --rm tests
```

## How good is it?

Tested on 2025/26, a season the model had never seen. Real points per pick over the next four matches:

| Method | Points per pick | 95% range of the model's lead |
| --- | --- | --- |
| **FPL Scout** | **15.41** | |
| The most transferred-in players | 14.98 | -0.11 to 0.98 |
| Best points per game | 14.84 | -0.26 to 1.42 |
| Best form | 13.98 | 0.85 to 2.03 |
| A random starter at a similar price | 12.39 | 2.06 to 3.97 |

So it clearly beats form and random picks. It is also ahead of points per game and the crowd, but that lead could be luck.

This is the second run of the test. In the first one (14.99 points per pick) a gap in the 2024/25 data was read as zero. That was repaired without changing any setting. How this was measured, and its limits, are in [the backtest notes](docs/notes/milestone-7.md).

## How it works

```text
FPL's public data -> raw copies -> players, matches and a snapshot before each deadline   (MongoDB)
                                                        |
        club strength -> minutes -> player rates -> projected points -> score and reason
                                                        |
                                       ranked lists -> read-only API -> website
```

- **Club strength:** ratings from expected goals, in which old matches count less.
- **Minutes:** the chance of starting, from recent matches and the player's status.
- **Player rates:** chances, saves and more per 90 minutes, pulled towards the average while a player has few minutes.
- **Score:** 70% projected points, 25% value for the price, 5% transfers, compared within the position.

## Architecture

One Spring Boot app does everything: it collects, calculates and serves the website. It runs in 384 MB on a small server, next to MongoDB.

| Package | Job |
| --- | --- |
| `fplclient` | Talks to FPL: about one request per second, and it waits longer after an error |
| `ingestion` | The jobs: daily copies, matches, the snapshot before each deadline, lists, deleting old data |
| `domain`, `scoring` | The model, in plain Java without Spring or MongoDB |
| `persistence` | MongoDB |
| `api` | The read-only API |
| `backtest`, `cli` | Replays past seasons with the same model. Never runs on the server |

Four decisions that shaped it:

- **The model can't see the future.** It gets one view of the data, which holds only what was known before a deadline. The live app and the backtest use the same view and the same code, and tests check it.
- **Snapshots before each deadline.** FPL overwrites prices, transfers and injuries, so they are saved an hour before. A missed snapshot is lost for good, which is why failures send an alert.
- **A final list never changes.** It is saved before the deadline and compared with the real points later. Only a player who objects is taken out.
- **Every job can run twice.** Each document has a unique key, so a restart or a second run repairs instead of duplicating.

## The website

Four pages: the picks with their filters, one player, the track record and how it works. It is made with React and TypeScript, and the same app serves it. It works on a phone, with a keyboard and in light and dark. It sets no cookies and loads nothing from other sites.

## The API

| Address | Answer |
| --- | --- |
| `/api/v1/scout` | The ranked list, with filters for position, price and ownership |
| `/api/v1/players/{code}` | One player |
| `/api/v1/scout/runs` | Past lists with their average points |
| `/api/v1/scout/runs/{gameweek}` | A past list with the points its picks really got |
| `/api/v1/backtest/summary` | The full test results |
| `/api/v1/meta` | Which list is shown and when the next deadline is |

## Working on it

You need Java 17, and Docker for the tests. Commands are for PowerShell; on Linux and macOS use `sh mvnw` instead of `.\mvnw.cmd`.

```powershell
.\mvnw.cmd test              # all tests
.\mvnw.cmd spring-boot:run   # the app on http://localhost:8080
```

That runs the API. The website needs Node 22 and is in `frontend`:

```powershell
cd frontend
npm ci --ignore-scripts
npm run dev                  # the website on http://localhost:5173, with the API from port 8080
npm test                     # types and components
npx playwright install chromium
npm run build
npm run e2e                  # all pages in a real browser, with a made-up API
```

`docker build -t fplscout .` makes one image with both.

The app reads its settings from environment variables:

| Variable | Meaning |
| --- | --- |
| `MONGODB_URI` | Address of the database. Required |
| `FPL_CONTACT_EMAIL` | Sent to FPL with every request. Without it nothing is fetched |
| `FPLSCOUT_ARCHIVE_ENABLED` | `true` turns on collecting data. Off by default |
| `FPLSCOUT_ALERT_URL` | A Healthchecks.io address for alerts. Optional |
| `FPLSCOUT_PUBLIC_EMAIL` | The contact address that the website shows. Without it the website links to this repository |

## Known limits

- **One season is not proof.** The lead over the crowd and over points per game could be luck. The final lists of 2026/27 are the second test.
- **The replay isn't perfect.** The archive doesn't say who was injured, and it has the final dates of moved matches.
- **It is slow to notice change.** A new manager, signing or role shows up only after some matches. It knows nothing about line-ups or press conferences.
- **Replacements.** When a regular starter is out, the replacement's minutes don't rise. This matters most for goalkeepers.
- **Promoted clubs** start as average, which flatters them in August.
- **Most of a score is luck.** Tuning brought the typical miss over four matches from 6.93 only to 6.84 points.

## What I would change

- **Minutes first.** They decide most of a projection. I would model who replaces whom, instead of each player alone.
- **Save the snapshots from the first gameweek.** They start at gameweek 17 of 2026/27, and what was missed can't be fetched again.
- **Think about PostgreSQL.** The raw copies fit MongoDB well, but players, clubs and matches are relations. Joins and unique keys would be simpler there.
- **Split collecting from serving** if many people used it. In one app, a busy website and the snapshot before a deadline share the same memory.
- **Calculate past results once.** They are worked out again every few minutes, although a finished list can't change.

## Legal and data

- **Source:** the public Fantasy Premier League API. Past seasons come from [vaastav/Fantasy-Premier-League](https://github.com/vaastav/Fantasy-Premier-League) and are not part of this repository.
- **Permission:** the [terms of the FPL game](https://fantasy.premierleague.com/help/terms) don't allow collecting data automatically without permission. I asked the Premier League in writing on 27 December 2026 and have no answer yet. Until then the site is private, and if the answer is no, collecting stops.
- **Free and non-commercial.** No ads, no badges, no player photos, and FPL's answers are not passed on. The website shows a player's price, ownership and points beside our own calculations.
- **Personal data:** injury news texts and birth dates are never stored, only whether a player is fit to play. Exact copies are deleted after 12 months and other player data after 2 years, names with the end of their season. A player who objects is removed at once, and from the encrypted backups on the server within 14 days.
- **Visitors:** no accounts, cookies or analytics.
- **Papers:** [record of processing](docs/privacy/record-of-processing.md), [legitimate interests](docs/privacy/legitimate-interests.md), [if a player objects](docs/privacy/player-objects.md), [if data leaks](docs/privacy/data-leak.md).
- **The code** has no open-source licence for now. You may read it and run it to try it out, but please ask before you reuse it.

FPL Scout is not affiliated with the Premier League or Fantasy Premier League. Projections can be wrong.

## Read more

- [Design document](docs/design.md)
- What was built and why, step by step: [1 raw data](docs/notes/milestone-1.md), [2 automation](docs/notes/milestone-2.md), [3 match stats](docs/notes/milestone-3.md), [4 snapshots](docs/notes/milestone-4.md), [5 the model](docs/notes/milestone-5.md), [6 lists and API](docs/notes/milestone-6.md), [7 the backtest](docs/notes/milestone-7.md), [8 the website](docs/notes/milestone-8.md), [9 demo, backups and privacy](docs/notes/milestone-9.md)
