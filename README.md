# FPL Scout

Ranks Fantasy Premier League players for the next four matches and says why, in one sentence each. It collects public FPL data every day, projects every player's points with its own model, and keeps a list from before each deadline so that the picks can be checked afterwards.

Built with Java 17, Spring Boot, MongoDB and React.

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

The model is plain Java without Spring or MongoDB. It can only read the matches, prices and transfers from before a deadline, and tests check that.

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

## Running it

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

## Read more

- [Design document](docs/design.md)
- What was built and why, step by step: [1 raw data](docs/notes/milestone-1.md), [2 automation](docs/notes/milestone-2.md), [3 match stats](docs/notes/milestone-3.md), [4 snapshots](docs/notes/milestone-4.md), [5 the model](docs/notes/milestone-5.md), [6 lists and API](docs/notes/milestone-6.md), [7 the backtest](docs/notes/milestone-7.md), [8 the website](docs/notes/milestone-8.md)

## Data and fairness

The data comes from the public Fantasy Premier League API. Past seasons for the backtest come from [vaastav/Fantasy-Premier-League](https://github.com/vaastav/Fantasy-Premier-League) and are not part of this repository. The text of injury news and player photos are never stored, only whether a player is fit to play. The app has no cookies and no analytics.

FPL Scout is free and non-commercial. It is not affiliated with the Premier League or Fantasy Premier League. Projections can be wrong.
