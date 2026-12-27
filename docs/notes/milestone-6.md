# Milestone 6: ranked picks with reasons

The app now turns the projections of milestone 5 into a ranked list. Every player gets a score, a short reason and warnings. A small read-only API serves the list.

```text
DeadlineCapture (last hour) -> snapshot -> ScoutJob.finalList -> scout_runs (FINAL, written once)
DataCollector (hourly)      -> daily copy -> ScoutJob.earlyList -> scout_runs (EARLY, replaced)

GET /api/v1/scout -> ScoutController -> ScoutService -> newest list in scout_runs
```

## The classes

### `scoring` (plain Java)

| Class | What it does | Why |
| --- | --- | --- |
| `ScoutModel` | Runs the whole model and ranks the players | One entry point, used by the app now and by the backtest later |
| `ScoredPlayer`, `Component` | One player in a list, and one part of the picture with a percentile | "0.48" says little, "ahead of 91%" says a lot |
| `ReasonBuilder`, `Reason` | Writes the sentence and picks the codes | See below |
| `Driver`, `Warning` | The fixed codes | A test can check them and the website can turn them into badges |
| `Difficulty` | Easier, average or harder | From our own ratings, because FPL's are changed during the season |
| `ScoutRun` | One stored list | Knows whether it was made too late |
| `Prediction` | What a final list expected of one player in one match | See below |

### `ingestion`, `persistence` and `api`

| Class | What it does | Why |
| --- | --- | --- |
| `ingestion/ScoutJob` | Makes early and final lists | |
| `persistence/ScoutRunStore` | Saves and finds lists, and removes players who object | A unique index allows only one final list per gameweek |
| `api/ScoutController` | The addresses and the allowed values | Wrong values are refused before any work is done |
| `api/ScoutFilter` | Decides which players match | |
| `api/ScoutService` | Reads the newest list and adds names | |
| `api/ScoutResponse`, `PlayerResponse`, `MetaResponse`, `RunInfo`, `Pick` | The shapes of the answers | The stored shape can change without breaking callers |
| `api/ApiErrors` | Turns errors into one standard format | Spring's own texts repeat what the caller sent |

`DataCollector` and `DeadlineCapture` now call `ScoutJob`. `PlayerRemoval` also cleans the lists.

## Ideas worth being able to explain

**How is the score made?** 70% projected points, 25% value for the price, 5% transfers. Each is first compared with the likely starters in the same position, so a score of 0 is an average starter. The weights were guesses until milestone 7.

**Why no AI for the reasons?** Rules always give the same sentence for the same numbers, cost nothing and can be tested. The two or three parts with the highest percentile are used, but only from 60 upwards, and only if the sentence is also true by itself. "Has easier matches" needs at least one easier match.

**Why early and final lists?** During the week people want to see something, so there is an early list every day. Only the final one counts later, because it is saved before the deadline and never changed. If the backup route makes it after the deadline, it is marked `late` and does not count.

**Why save a prediction for every single match?** The list only has the total over four matches. To check the model later, we need its parts: was the chance of starting right, or the goals, or the clean sheet? They can't be made again after the match, because nobody would believe them. So every final list also writes about 2,700 rows to `predictions`.

**What if making the final list fails?** The snapshot is safe already. The list is a job of its own, tried again every 5 minutes until the deadline, with an alert in the last half hour.

**Why do filters not change scores?** The list is stored complete, and a filter only chooses from it. If the score changed with the price limit, nobody could trust it.

**Why is Haaland's value left out?** There are not five other forwards of a similar price. The unknown value counts as average, so it neither helps nor hurts.

**What does `stale` mean?** The data is older than 30 hours, so a daily fetch was missed. The old list is still served, but it says so.

**What is a golden file?** `src/test/resources/golden/scout-ranking.txt` holds the full ranking of a made-up season. If someone changes a formula, the test fails and the pull request shows exactly which players moved.

## The API

| Address | Answer |
| --- | --- |
| `/api/v1/scout` | The best 10. Filters: `position`, `maxPrice`, `differential` with `maxOwnership`, `includeDoubtful`, `limit` |
| `/api/v1/players/{code}` | One player, with the rank in the position |
| `/api/v1/meta` | Which list is shown, how old the data is, the next deadline |

An example on the server: `curl "http://172.17.0.1:PORT/api/v1/scout?position=MID&maxPrice=7.5"`

A player on the `suppressed_players` list disappears from every answer at once, and from the stored lists within the hour. The answer for that player is the same as for one who does not exist.

## Tried on real data

On 27 December 2026, for gameweek 18:

| Position | Top three |
| --- | --- |
| Goalkeepers | Trafford 2.21, Tzolakis 1.69, Verbruggen 1.46 |
| Defenders | De Cuyper 2.23, Muharemović 2.08, Silva 2.04 |
| Midfielders | Groß 2.02, Barnes 1.77, Gibbs-White 1.74 |
| Forwards | Haaland 1.13, N.Jackson 1.00, Calvert-Lewin 0.98 |

Groß's reason: "Is projected 4.6 points more than is usual for the price over the next 4 matches, is expected to play 92% of the minutes, gets better chances to score or assist than 91% of the midfielders who usually start and is first choice for penalties."

Making a list took 0.8 seconds, and an API answer about 0.03 seconds. A stored list has about 0.6 MB, so a season needs about 25 MB, and the predictions need about twice that before MongoDB compresses them. In a container with the server's limit of 384 MB, the app used 260 MB after making a list and at most 353 MB while answering 1,200 requests, 8 at a time.

## Fixed from milestone 5

- Goalkeepers got a little too much for saves, because "the usual number" came from home matches only. It is now the average of home and away. The top five in the milestone 5 notes are updated.
- A doubt could give a chance below 0 if a moved match kept an old gameweek number.

## Known limits

- Forwards score lower than other positions at the top, because many of them have no value for the price.
- The API has no limit on the number of calls. It must get one, or a cache, before it is public in milestone 8.
- Results next to the lists came in milestone 7, see `milestone-7.md`.
