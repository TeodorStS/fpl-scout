# FPL Scout: design doc v1

Nov 11, 2026 · @Teodor

## 0. Read this first: where the plan is weak

The plan is buildable, but six things should change before you write code.

1. **Your history premise is only half right.** `element-summary/{id}/` returns one row per match for the current season, so 2026/27 match stats can be backfilled today. From what I know of the payload, each row also carries the price (`value`) and ownership (`selected`) at that match; the [reference I opened](https://sportsapis.dev/fpl-api) only confirms `expected_goals`, `total_points`, `round` and `kickoff_time`, and a live response on 11 Nov 2026 confirmed value, selected and transfers\_balance are present. What you truly cannot get back: injury status, news, chance of playing, and the fixture list as it looked before each deadline. That is what the weekly snapshot is for.
2. **You cannot backtest on ten gameweeks.** Past seasons appear in the API only as season totals. For a real backtest you need a per-gameweek archive of earlier seasons. The community one is [vaastav/Fantasy-Premier-League](https://github.com/vaastav/Fantasy-Premier-League) on GitHub. It has full seasons from before 2026/27, with xG and starts since gameweek 16 of 2022/23. Your own collected data then becomes the live forward test.
3. **"Outscore their price" is not a definition yet.** Points per £m always favours £4.5m players who simply play 90 minutes. Section 3 defines the target as points over the next N fixtures, and value as projected points minus what a typical player of that position and price scores.
4. **A weighted sum is the wrong shape for minutes and fixtures.** A player with great xG and zero expected minutes scores zero. Minutes and fixtures are multipliers on a per-90 rate, not terms added to it. Section 3 is built that way.
5. **MongoDB is the part of the stack interviewers will push on.** The data is relational (player, team, fixture, match). Your honest defence: raw API payloads and per-gameweek snapshot documents fit a document store, and the upstream schema changes every season. Know where it hurts: joins and cross-collection aggregation. Do not claim it was chosen for scale.
6. **Scope.** The CV story is ingestion, the model and the backtest. React should be one table, three filters and a detail page. If the UI takes more than two weekends, the project is drifting.

### Assumptions I made instead of asking

- The horizon is always the next 4 fixtures.
- The backend runs 24/7 on your Hetzner box, so scheduled jobs never miss a deadline.
- Read-only public site: no accounts, no FPL login, no manager team import in v1.
- Non-commercial, and you write ingestion and scoring yourself. This doc gives signatures and reasoning only.

### Open questions for you

- Is the Hetzner assumption right? If the app only runs on your laptop, snapshot design changes.
- Are you happy to use a community archive for past seasons, or must all data be self-collected? Answer: the archive is used for the backtest only, from a local folder. It is not in the repository, in MongoDB or on the server.
- When must this be CV-ready? That decides whether the backtest (milestone 7) comes before the UI.
- Is MongoDB fixed, or chosen because it seemed standard? The design below assumes fixed.

## 1. Architecture

One Spring Boot app, packaged by feature, with one hard rule: `scoring` and `backtest` are plain Java that never import Spring, Mongo or FPL DTOs. That rule is what makes the model testable and the backtest honest.

```text
ie.teodor.fplscout
  fplclient/     FplClient, HttpFplClient, DTO records (the only code that knows FPL JSON)
  ingestion/     SeasonResolver, ReferenceSync, MatchStatSync, SnapshotJob, mappers DTO -> domain
  domain/        Season, Position, Player, Team, Fixture, PlayerMatchStat, GameweekSnapshot
  persistence/   Mongo documents, Spring Data repositories, MongoGameweekView
  scoring/       Signal, Normaliser, ScoutModel, ReasonBuilder      (pure Java)
  backtest/      BacktestRunner, Baseline, Metrics, ArchiveGameweekView (pure Java)
  scout/         ScoutRunService, ScoutController, response DTOs
  config/        scheduling, cache, scoring rules per season
```

### Data flow

1. **Scheduler** reads gameweek deadlines from stored data and triggers jobs. It never uses a fixed cron for deadlines.
2. **FplClient** fetches `bootstrap-static`, `fixtures` and per-gameweek stats. Each raw body is gzipped into `raw_responses` before parsing, so a parser bug never loses data.
3. **Mappers** turn DTOs into domain objects. Strings become numbers here (the API sends xG as a string such as "6.56"), and FPL ids become stable keys.
4. **Repositories** upsert into Mongo. Every write is idempotent, so re-running a job is safe.
5. **ScoutJob** builds a `GameweekView` and calls `ScoutModel.rank`. Right after the pre-deadline snapshot it stores a final list, which never changes, and before that a daily early list.
6. **ScoutController** serves stored runs and filters in memory. A user request never calls the FPL API.
7. **React (Vite)** calls only your backend. It has to: the FPL API sends no CORS header, so a browser on another domain cannot read it.

### The interfaces that matter

```java
public interface FplClient {
    BootstrapDto fetchBootstrap();
    List<FixtureDto> fetchFixtures();
    ElementSummaryDto fetchElementSummary(int fplPlayerId);
    GameweekLiveDto fetchGameweekLive(int gameweek);
}

/** Everything known just before one deadline. Nothing from after it may come through. */
public interface GameweekView {
    String season();
    int gameweek();                                              // the one about to be played
    Instant asOf();                                              // its deadline
    ScoringRules rules();
    List<PlayerSnapshot> players();                              // price, ownership, status as of then
    List<PlayerSnapshot> earlierSnapshotsOf(int playerCode);     // to tell an injury from being benched
    List<PlayerMatchStat> matchesOf(int playerCode);             // finished matches only
    List<TeamMatchStat> teamMatches();
    List<UpcomingMatch> upcomingMatches(int teamCode, int count);
}

public interface Signal {
    String name();
    OptionalDouble compute(PlayerProjection player);             // empty = not enough data
}

public interface ScoutModel {
    String version();
    List<ScoredPlayer> rank(GameweekView view);
}
```

`GameweekView` is the key design decision. `InMemoryGameweekView` holds the data and drops everything from after the deadline. The live site fills it from MongoDB (`MongoGameweekViews`), the backtest fills it from the archive (`ArchiveGameweekView`). The model cannot tell them apart, so the code you backtest is the code you ship.

### Caching, in three layers

- **Mongo is the cache of record.** The UI reads Mongo only.
- **Polite client.** Roughly one request per second for bulk calls, a real `User-Agent`, retry with backoff on 429 and 503. `bootstrap-static` is served with a 5-minute max-age, so polling faster is pointless.
- **Precompute, then cache.** One scout run per gameweek, held in a Caffeine cache keyed by season, gameweek and model version. Filters are applied to the cached list.

For weekly stats use `event/{gw}/live/`: one call covers every player. Keep `element-summary` for the one-off backfill, where you need about 700 calls, and for the cases below.

The live call adds a player's matches together, so in a double gameweek it can't say what happened in which match. Players whose club played twice are therefore fetched from `element-summary`, about 35 calls per club. The live call has no price or ownership either, so from then on those come from `gameweek_snapshots`. The live bodies are archived in `raw_responses` as `event-live-{gw}`. The backfill responses are not, because the same history can be fetched again until the season ends.

## 2. MongoDB schema

Every document carries `season` (for example "2026-27"), and players and teams are keyed by FPL's `code`, not `id`. `id` is reassigned each season; `code` is the stable one (the API itself keys past-season history by it).

| Collection | One document per | Key fields | Indexes |
| --- | --- | --- | --- |
| `seasons` | season | `_id` ("2026-27"), `gw1Deadline`, `status`, `scoringRulesVersion` | `_id` |
| `players` | player per season | `season`, `code`, `fplId`, `webName`, `teamCode`, `position` | unique `{season, code}`; `{season, fplId}` |
| `teams` | team per season | `season`, `code`, `fplId`, `name`, `shortName` | unique `{season, code}` |
| `fixtures` | fixture | `season`, `fplId`, `gameweek` (null if postponed), `kickoff`, `homeTeamCode`, `awayTeamCode`, `homeDifficulty`, `awayDifficulty`, `finished`, scores | unique `{season, fplId}`; `{season, gameweek}` |
| `player_match_stats` | player per **fixture** | `season`, `playerCode`, `fixtureId`, `gameweek`, `teamCode` (his club in that match), `opponentCode`, `wasHome`, `minutes`, `started`, `goals`, `assists`, `xG`, `xA`, `xGC`, `cleanSheet`, `defensiveContribution`, `bonus`, `totalPoints` | unique `{season, playerCode, fixtureId}`; `{season, gameweek}` |
| `match_stats_progress` | season | `_id` ("2026-27"), `backfillGameweeks`, `backfillDone`, `loadedGameweeks`, `totalsCheckedOn` | `_id` |
| `gameweeks` | gameweek | `season`, `number`, `deadline`, `finished`, `dataChecked` | unique `{season, number}` |
| `gameweek_snapshots` | player per gameweek | `season`, `gameweek`, `playerCode`, `teamCode`, `position`, `capturedAt`, `deadline`, `source`, `priceTenths`, `ownershipPct`, `status`, `chanceThisGameweek`, `chanceNextGameweek`, `transfersInEvent`, `transfersOutEvent`, `costChangeEvent`, set-piece order, `fplProjectionNext`, `schemaVersion` | unique `{season, gameweek, playerCode}`; `{season, gameweek, position, priceTenths}` |
| `fixture_snapshots` | gameweek | `season`, `gameweek`, `capturedAt`, `deadline`, `source`, `matches[]` (every unplayed match with its gameweek and kick-off) | unique `{season, gameweek}` |
| `scout_runs` | one early and one final list per gameweek | `season`, `gameweek`, `type` (`EARLY` or `FINAL`), `modelVersion`, `horizonMatches`, `deadline`, `generatedAt`, `dataAsOf`, `picks[]` (score, components, reason, coming matches) | unique `{season, gameweek, type}` |
| `raw_responses` | API call | `endpoint`, `season`, `gameweek`, `fetchedAt`, `fetchedOn` (UTC day), `sha256`, `bodyGzip` | unique `{endpoint, fetchedOn}`; `{fetchedAt}` |
| `scoring_rules` | season | `_id` ("2026-27"), `rules` (points per position, thresholds) | `_id` |
| `suppressed_players` | player who objected | `_id` (the player's `code`), `seasons` (FPL id and club per season), `rawCopiesCleaned` | `_id` |
| `ingestion_runs` | job run | `job`, `startedAt`, `finishedAt`, `status`, `counts`, `error` | `{job, startedAt}` |

### Why these shapes

- **Match stats are per fixture, not per gameweek.** In a double gameweek a player has two matches in one gameweek; in a blank he has none. A `{player, gameweek}` key silently overwrites one of them.
- **No growing arrays inside the player document.** Embedding 38 weeks of history in `players` is the classic unbounded-array mistake. About 800 players times 38 weeks is roughly 30,000 small documents a season, which is nothing.
- **Snapshots store what was knowable, not what happened.** Price, ownership and status as they stood before the deadline. Results live in `player_match_stats`. Keeping the two apart is what stops leakage later.
- **Store money as integer tenths** (`now_cost` 75 means £7.5m). Convert at the API boundary only.
- **A final list in `scout_runs` is never changed.** It is your timestamped proof of what the model said before the matches. The only exception is a player who objects, who is removed. Early lists are made from the daily data, are replaced, and never count in the track record. A final list made after the deadline is marked `late` and does not count either.

### Taking the weekly snapshot

1. Every 5 minutes a job asks the database: is there a deadline in the next 60 minutes with no snapshot yet? If so, it captures now. Nothing is scheduled ahead, so a restart loses nothing, and a failure is tried again 5 minutes later.
2. The capture fetches `bootstrap-static` and `fixtures`, stores the raw bodies as `deadline-{gw}-{endpoint}`, then writes one `gameweek_snapshots` document per player. The `fixture_snapshots` document is written last and marks the gameweek as complete. If every try fails, the snapshot is made afterwards from the newest daily copy fetched before the deadline.
3. A second job runs after the gameweek and writes `player_match_stats` only once fixtures are `finished`, not merely `finished_provisional`, and the gameweek is `data_checked`. Bonus points are not final until then. In 2026/27 scores are finalised at 09:00 UK time the day after the last match.
4. A complete snapshot is never changed and match stats are upserted on their unique key, so a retry or a manual re-run changes nothing.

A missed pre-deadline snapshot is the one thing you cannot repair, so every run that does something is logged in `ingestion_runs`. The app reports to Healthchecks.io once a day and when a capture fails. If the app or the server is down, no report arrives and Healthchecks.io sends an email.

### Season rollover

- Derive the season from the gameweek 1 deadline in `bootstrap-static`, never from the system clock.
- When the derived season is new, insert a new `seasons` document and start writing under it. Old data is never touched.
- Re-map players by `code`. Expect position changes: 11 players were reclassified for 2026/27.
- Keep scoring rules per season. `scoring_rules` is refreshed every day from `game_config.scoring` in `bootstrap-static`. That has the points, but not the number of defensive actions needed (10 or 12) or the "per 3 saves" and "per 2 goals", so those are in the code. Defensive contribution points arrived in 2025/26 and the bonus system changed in 2026/27, so rules are data, not constants.

### Storage note

`bootstrap-static` is about 1.8 MB per call. Gzip it and keep one per gameweek plus one per day; do not keep every poll. On a 512 MB free tier, uncompressed daily copies would fill it within a season.

Sources: [FPL API reference, checked 2 Nov 2026](https://sportsapis.dev/fpl-api) · [Premier League: changes for 2026/27](https://www.premierleague.com/en/news/4679873/all-you-need-to-know-about-changes-to-fpl-for-202627) · [finalisation time](https://onefpl.com/blog/fpl-2026-27-changes)

## 3. Scoring model v1

**Not built.** Decided on 2026-12-27: milestone 5 builds the projection of sections 8 and 9 directly, because the simpler one here would be replaced soon after. The final score, the signals and the normalising in this section still apply.

Build v1 as a simple projected-points model with a value adjustment, not as a weighted sum of five z-scores. Each piece is in FPL points, so most "weights" come from the game's own scoring rules instead of your guesses.

### Target

For each player, estimate total FPL points over his next N fixtures (default 4). Count fixtures, not gameweeks, so doubles and blanks are handled for free.

### Structure

```latex
\text{proj}(p) = \sum_{f \in \text{next } N} m_p \cdot \Big[ a_p + r^{att}_p \cdot F^{att}_f + P^{cs}_f \cdot c_{pos} + d_p \Big]
```

| Term | Meaning | Built from |
| --- | --- | --- |
| m | Minutes security: expected share of 90 minutes | starts in the team's last 5 matches, average minutes when starting, status and chance of playing |
| a | Appearance points | 2 for 60+ minutes, 1 otherwise, scaled by m |
| r att | Attacking points per 90 | xG per 90 times goal points for the position, plus xA per 90 times 3 |
| F att | Fixture multiplier for attackers | opponent's xG conceded per match, relative to league average, with a home or away factor |
| P cs | Clean sheet probability | Poisson: exp(minus the opponent's expected goals against this team) |
| c pos | Clean sheet points for the position | scoring rules config |
| d | Defensive contribution points per match | share of recent matches where he hit the threshold, times 2 |

Then the final score, normalised within position:

```latex
\text{score}(p) = 0.70 \cdot z_{pos}(\text{proj}) + 0.25 \cdot z_{pos}(\text{value}) + 0.05 \cdot z_{pos}(\text{momentum})
```

### The signals, and what each one costs you

- **xG and xA.** More stable than goals and assists, which is the whole reason to use them. The trap is small samples: one big chance in 20 minutes gives an absurd per-90 rate. Shrink toward the position average: `rate = (playerTotal + k * positionAverage) / (player90s + k)`, with k around 5. A player with little data then sits near average until he earns otherwise. Blend the last 6 matches with the season to date; recent form alone is too noisy.
- **Minutes security.** The most important signal and the least glamorous. Most bad picks are rotation risks, not bad players. The trade-off: it reacts slowly to a new starter, which is exactly the kind of player a scout wants to find early. Accept that in v1 and expose it in the reason text.
- **Fixture difficulty.** FPL's own rating is a coarse 2 to 5 scale with an undisclosed method, and it is revised during the season. Use it in your first milestone to get moving, then replace it with your own opponent strength from xG for and against. Your own version is explainable and cannot leak revised ratings into a backtest.
- **Price momentum.** Net transfers in as a share of ownership. It measures the crowd, and the crowd mostly chases last week's points. Keep the weight tiny (5%) and let the backtest decide whether it earns even that. Its real use is as a badge: "likely to rise".
- **Value.** Do not use points per £m. Use the gap between projected points and the median projection of players in the same position and price band (for example within £0.5m). That asks the right question: is he better than what this money normally buys?

### Normalising per position

- Compute z-scores within position only. A defender's xG must never be compared with a forward's.
- The reference group is likely starters only (for example m above 0.5). Including 300 bench players compresses everyone who matters into the same top slice.
- Clip z-scores to plus or minus 3 so one outlier week does not dominate.
- If spreads look skewed, switch to percentile ranks. They are more robust and easier to explain, at the cost of hiding how big a gap is.

### On the weights

0.70, 0.25 and 0.05 are starting guesses and you should say so in an interview. Tune them only on training seasons (section 4), with a coarse grid of maybe ten combinations. If the tuned weights barely beat equal weights, keep the simple ones: an explainable model that you can defend beats a tuned one you cannot.

### What v1 deliberately ignores

Bonus points, penalties and set-piece duty, cards, saves for goalkeepers, and team news beyond the status flag. List these in the README as known limits. Goalkeepers will be the weakest position in v1; say so.

## 4. Backtesting

Use a walk-forward test: stand at gameweek t, see only what was knowable then, pick, and score the picks on what happened next. The result you report is "beat the form baseline by X points per pick on a season the model never saw", or an honest "it did not".

### Protocol

1. Split by season. Tune on the older archive seasons (2022/23 from gameweek 21, 2023/24 and 2024/25), test once on the most recent complete one (2025/26). Your self-collected 2026/27 data is the live forward test.
2. For each gameweek t from 6 up to the last one with N fixtures still ahead: build a `GameweekView` as of t, run `ScoutModel.rank`, take the top K per position (K = 5).
3. Outcome for each pick: actual FPL points in his next N fixtures.
4. Run every baseline through the same loop, the same K and the same filters. All of them, the model too, pick among the model's likely starters. That helps the baselines, because they need not guess who plays.
5. Start at gameweek 6. Before that, per-90 rates are mostly noise, and that is a limit to state, not hide.

### Where leakage comes from

- **Season totals.** Any cumulative field read "as of today" contains the future. Always rebuild totals from match rows up to t.
- **Today's price and ownership.** Use the price at t. A player who rose £0.8m did so because of the points you are trying to predict.
- **Revised fixture ratings and rescheduled fixtures.** Another reason to compute your own opponent strength from matches up to t.
- **Normalisation.** Position means and spreads must come from data up to t, not the full season.
- **Eligibility filters.** "Players with 900+ minutes" computed over the whole season is leakage.
- **Weights.** Tuned on the test season means the test is worthless.
- **Archive columns.** The community archive's expected-points column comes from the live API's own projection field and has a known lookahead concern. Do not use it as a feature.

The design defence is the `GameweekView` interface: the model can only ask for data through it. The poison test in `BacktestTest` proves it.

### Baselines to beat

| Baseline | Picks the top K per position by | Why it is here |
| --- | --- | --- |
| Form | average points over the last 4 matches | what most managers actually do |
| Points per game | season points per appearance up to t | stronger than form; the real bar |
| Crowd | net transfers in for the gameweek | tests whether the model adds anything over the herd |
| Random starter | random pick among likely starters in the same price band | the floor; shows how much is just "he plays" |

If v1 beats form but not points per game, that is a normal and reportable result. Beating random starter by little would mean the model is mostly a minutes filter.

### Metrics to report

- **Mean points per pick over the horizon**, model against each baseline, per position. This is the headline.
- **Rank correlation (Spearman)** between score and realised points among likely starters, per gameweek, then averaged. It measures the whole ranking, not just the top 5.
- **Hit rate:** share of picks that beat the median likely starter at that position and price band.
- **Value delivered:** realised points minus the price-band median, the same definition of value used in the model.
- **Uncertainty.** Four-fixture windows from consecutive gameweeks overlap, so they are not independent samples. Report a bootstrap interval that resamples runs of four gameweeks, and never quote a single season as proof.

### Limits to state up front

The archive has no injuries, so in the backtest everybody counts as fit, while the crowd baseline follows managers who read the news. It also has only the final fixture list, so a match that was moved is already on its new date.

Rule changes make seasons unequal: defensive contribution points only exist from 2025/26, and the bonus system changed again for 2026/27. The backtest uses each season's own rules (`SeasonRules`), so the part for defensive contributions could not be tuned.

### Result (27 December 2026, model v2.1)

On 2025/26 the model's picks got 1.4 points more over four matches than form picks (95% range 0.9 to 2.0) and 3.0 more than random starters (2.1 to 4.0). The leads over points per game (+0.6, range -0.3 to +1.4) and the crowd (+0.4, range -0.1 to +1.0) could be luck. One match ahead its RMSE was 1.95 against 2.10 for the last-5 average. This was the second run, with the same settings: in the first one (+1.0 on form, level with the other two) missing defensive counts of 2024/25 were read as zero. All tables are in `docs/notes/milestone-7.md`.

Source for the archive lookahead note: [vaastav archive documentation index](https://docsearch.algolia.com/mcp/docs/repo/vaastav/fantasy-premier-league)

## 5. Scout API

A small read-only REST API under `/api/v1`, where every response says which season, gameweek and model version it came from.

| Endpoint | Returns |
| --- | --- |
| `GET /api/v1/scout` | ranked picks for the current gameweek, filtered |
| `GET /api/v1/scout/runs` | the final lists of this season that were made in time, with the average points of the finished ones |
| `GET /api/v1/scout/runs/{gameweek}` | one of them: its top 5 per position with the realised points beside each pick (the track record) |
| `GET /api/v1/players/{code}` | one player from the current list, with the rank in the position |
| `GET /api/v1/backtest/summary` | the stored backtest results |
| `GET /api/v1/meta` | season, gameweek of the current list, next deadline, age of the data, model version, public contact address |

### Filters on `/scout`

| Parameter | Type | Default | Notes |
| --- | --- | --- | --- |
| `position` | GKP, DEF, MID, FWD | all | repeatable |
| `maxPrice` | decimal, £m | none | 7.5 means £7.5m; converted to tenths inside |
| `differential` | boolean | false | true keeps players under the ownership threshold |
| `maxOwnership` | percent | 10 | only read when `differential=true` |
| `includeDoubtful` | boolean | false | false hides players flagged doubtful, injured or suspended |
| `limit` | 1 to 50 | 10 | per request, after filtering |

Invalid values return 400 with a problem-details body naming the parameter, without repeating the value. Do not silently clamp.

The list always covers the next 4 matches. One stored list can't answer other horizons, so there is no parameter for it.

There is no address for a player's match history, because that would republish the league's own data (decided in milestone 8).

The website and the API are private until Teodor decides otherwise: they are reachable only from the server itself or through an SSH tunnel. Before they go public they need an Nginx request limit, a public contact address and a stated period for server logs.

### Response shape

```json
{
  "season": "2026-27",
  "asOfGameweek": 11,
  "horizonFixtures": 4,
  "type": "FINAL",
  "late": false,
  "modelVersion": "v2.0",
  "deadline": "2026-11-13T18:30:00Z",
  "generatedAt": "2026-11-13T17:30:05Z",
  "dataAsOf": "2026-11-13T17:30:00Z",
  "stale": false,
  "source": "Calculated by FPL Scout from public Fantasy Premier League data",
  "disclaimer": "Not affiliated with the Premier League. Projections can be wrong.",
  "total": 137,
  "picks": [
    {
      "rank": 1,
      "player": { "code": 123456, "name": "Example", "team": { "name": "Example FC", "shortName": "EXA" }, "position": "MID" },
      "price": 6.5,
      "ownershipPct": 4.2,
      "score": 1.84,
      "projectedPoints": 21.3,
      "components": {
        "value": { "value": 5.1, "percentile": 97 },
        "momentum": { "value": 0.4, "percentile": 55 },
        "minutesSecurity": { "value": 0.93, "percentile": 88 },
        "attackPer90": { "value": 2.1, "percentile": 91 },
        "fixtureMultiplier": { "value": 1.12, "percentile": 71 }
      },
      "reason": {
        "summary": "Is projected 5.1 points more than is usual for the price over the next 4 matches, gets better chances to score or assist than 91% of the midfielders who usually start and is expected to play 93% of the minutes.",
        "drivers": ["GOOD_VALUE", "UNDERLYING_ATTACK", "MINUTES_SECURE"],
        "warnings": ["PRICE_ROSE"]
      },
      "upcoming": [ { "gameweek": 11, "opponent": { "name": "Another FC", "shortName": "ABC" }, "home": true, "difficulty": "EASIER" } ]
    }
  ]
}
```

### Design notes

- **`reason` is generated by rules, not written by hand or by an LLM.** `ReasonBuilder` takes the two or three components where the player ranks highest within his position and fills a template. Keep both the codes (`drivers`) and the sentence: codes are testable and the UI can turn them into badges.
- **Drivers:** `MINUTES_SECURE`, `UNDERLYING_ATTACK`, `GOOD_FIXTURES`, `CLEAN_SHEETS`, `GOOD_VALUE`, `PENALTY_TAKER`. **Warnings:** `DOUBTFUL`, `INJURED`, `SUSPENDED`, `UNAVAILABLE`, `NO_MATCH_THIS_GAMEWEEK`, `PRICE_ROSE`, `PRICE_FELL`.
- **Components** carry a percentile among the likely starters in the position, because 0.48 alone means little. One that is unknown or doesn't fit the position is left out.
- **An unknown value for the price counts as average.** Very expensive players have too few others to compare with.
- **Always include `warnings`.** A pick with a 75% fitness flag or a blank fixture in the window must say so. A scout that hides its doubts is the thing an interviewer will poke at.
- **`stale: true`** when the data is older than 30 hours, so when a daily fetch was missed. Serve the old data with the flag; do not return an error because the upstream is down.
- **Filters run on the stored run**, so filtering never changes anyone's score. Rank is recomputed within the filtered list.
- **Player key in URLs is `code`**, so links survive season rollover.

## 6. Build order

Nine weekend milestones, ordered so data collection starts in weekend 1 and the UI comes late. Each gameweek without a snapshot is gone for good, so the collector ships before anything clever.

| # | Milestone | Done when | Test to write |
| --- | --- | --- | --- |
| 1 | **Client and raw archive.** `FplClient`, DTO records, a daily job that gzips `bootstrap-static` and `fixtures` into `raw_responses`. Deploy it. | raw bodies land in Mongo every day on the server | Parse a saved real response from `src/test/resources`; add an unknown field to the JSON and assert parsing still succeeds. With a mock web server, a 503 then a 200 results in one successful fetch. |
| 2 | **Reference data and season resolver.** Players, teams, fixtures upserted under a derived season. GitHub Actions running all tests on every pull request and on `main`. | re-running the sync changes nothing | Testcontainers Mongo: run the sync twice, document counts are equal. Feed a bootstrap with a later gameweek 1 deadline and assert a new season is created and the old one is untouched. |
| 3 | **Match stats.** One-off backfill via `element-summary` (rate limited), then weekly via `event/{gw}/live/`, with `element-summary` for clubs that played twice. | every finished fixture has rows | A double-gameweek fixture file yields two rows for one player in one gameweek. Reconciliation: for sampled players, the sum of match points equals `total_points` in bootstrap. |
| 4 | **Pre-deadline snapshot and scheduler.** Deadline-driven capture, `ingestion_runs` log, failure alert. | a snapshot exists before each deadline with no manual step | Inject a fake `Clock`: the job fires once before a deadline, a second trigger is a no-op, and provisional fixtures are not ingested as final. |
| 5 | **Projection, signals and normaliser.** Stages 1 to 5 of section 9 in pure Java, behind `GameweekView`. | each signal has unit tests with hand-worked numbers | A player with one 20-minute match and a huge xG ranks below a steady starter after shrinkage. Z-scores within a position average about zero. A signal with too little data returns empty, not zero. |
| 6 | **Model, reasons, scout endpoint.** `ScoutModel`, `ReasonBuilder`, `scout_runs`, `GET /scout`. | curl returns ranked picks with reasons | MockMvc: `maxPrice=6.0` never returns a pricier player; `differential=true` respects the threshold; a bad `position` gives 400. Golden file: a fixed fake view produces a known ranking and the top driver appears in the reason. |
| 7 | **Backtest harness.** `ArchiveGameweekView`, four baselines, metrics, tuning, stored summary, track record endpoints. | one command prints model against baselines per position | Poison test: copy the data, corrupt everything after gameweek t, and assert scores at t are identical. A model that reads realised points directly must score near-perfect, which proves the harness measures what it claims. |
| 8 | **React UI.** Scout table, filters for position, price and ownership, a switch for injured and doubtful players, player detail, track-record page. All web interface code follows Google's Modern Web Guidance plugin (skill `modern-web-guidance`), checked before writing it. | usable on a phone | Component test: changing the price filter sends the right query and renders the reason and warnings. One end-to-end smoke test against a stubbed API. |
| 9 | **Make it defensible.** README with architecture, backtest results, known limits, and a "what I would change" section. | a stranger can run it from the README | CI is the test: a clean clone starts the demo and passes the tests with only Docker installed, and a backup is made, encrypted and restored. |

### Notes on the order

- If CV deadlines are close, milestones 1 to 4 plus 6 with a naive model already make a defensible project. Then do 5 and 7 properly.
- Milestone 7 before 8 is deliberate. Results change the model; the UI should wrap the model you end up with.
- Commit real API responses as test fixtures in milestone 1. They become your regression suite when the API changes next season.
- Keep a short decision log in the repo (why Mongo, why fixtures not gameweeks, why shrinkage). Those entries are your interview answers.

Every milestone also carries a compliance step. Section 12 lists them, and none of them is a separate project.

## 7. Mistakes and risks

### Top 5 mistakes on projects like this

1. **A backtest that leaks.** Season totals, today's prices or full-season normalisation make any model look brilliant. If your first backtest result looks great, assume a leak and run the poison test.
2. **Starting with the UI and the model, not the collector.** The data you fail to capture this month cannot be bought back. Collector first, even if ugly.
3. **Treating the gameweek as the unit and ignoring sample size.** Doubles, blanks, and per-game rates from 30 minutes of football produce confident nonsense. Count fixtures, use per-90 rates, shrink small samples.
4. **Letting FPL's JSON shape become your domain model.** Entities that mirror the DTOs, FPL `id` as primary key, hard-coded scoring rules. It works until August, then everything breaks at once.
5. **Claiming it works without a baseline, or being unable to explain a pick.** "My model recommends X" means nothing in an interview. "It beat points-per-game by 0.3 points per pick on a held-out season, and here is why it picked X" is the project.

A sixth, close behind: calling the FPL API from request handlers. One slow or failed upstream call then takes your site down with it.

### Risks specific to the FPL API

| Risk | What happens | Mitigation |
| --- | --- | --- |
| Undocumented, no stability promise | fields or paths can change with no notice, typically between seasons | DTOs ignore unknown fields; mapping fails loudly on missing required ones; raw bodies archived so you can re-parse |
| Downtime while the game updates | calls fail around deadlines and for long spells in the summer (from community experience; I did not verify the exact status code today) | retry with backoff; serve stored data with `stale: true`; never capture exactly at the deadline |
| No published rate limit | no headers to guide you; about 70 quick calls drew no 429 in one test, which promises nothing | about 1 request per second for bulk jobs; backfill once, then use the single live call per gameweek |
| No CORS header | the browser cannot call it from your domain | all calls go through your backend, which you want anyway |
| Numbers sent as strings | xG arrives as "6.56" | convert in the mapper, with a test |
| Ids reset each season | `id` 411 is a different player next year | key by `code`; store `fplId` per season |
| Provisional results | points and bonus change until the fixture is `finished` | ingest results only when `finished` is true |
| Unreliable convenience fields | the teams array has played, win and points fields that all read 0 | derive tables from `fixtures`; trust nothing you have not reconciled |
| Rule and position changes | new scoring rules in 2025/26 and 2026/27; 11 players changed position this season | scoring rules as per-season config; position stored per season |
| Fixture changes | postponed matches lose their gameweek, then reappear as doubles | nullable `gameweek`; re-sync fixtures daily; model counts fixtures |
| Terms of use | it is the league's data and you have no licence | keep it non-commercial, credit the source, no club badges or player photos |

Sources: [FPL API reference, checked 2 Nov 2026](https://sportsapis.dev/fpl-api) · [position changes for 2026/27](https://rotowire.com/soccer/article/fpl-2026-27-rule-changes-player-prices-and-position-changes-explained-124721) · [defensive contribution rules](https://onsidearena.com/fpl-defensive-contributions)

## 8. Prediction algorithm v2: research and pipeline

Build a structural model: predict each match's goals, each player's minutes and each player's share of his team's goals, then turn those into FPL points with the game's own scoring rules. It is built directly in milestone 5, instead of the simpler formula in section 3.

### What the published work says

| Approach | How it works | What to take from it |
| --- | --- | --- |
| [AIrsenal](https://github.com/alan-turing-institute/airsenal) (Alan Turing Institute, open source) | Three parts: a team model for scoreline probabilities, a player model for the chance he scores or assists each team goal, and recent minutes plus injury status | The structure to copy. Every number in it can be explained in a sentence |
| [OpenFPL](https://arxiv.org/html/2508.09992v1) (2025 paper, open source) | Per-position ensembles of XGBoost and random forests on features averaged over the last 1, 3, 5, 10 and 38 matches | Rolling windows at several lengths work. Store data so these features can be built later |
| Dixon and Coles (1997), still the standard team model | Poisson goals from attack and defence ratings, with older matches weighted down exponentially | The team-strength stage. Their decay rate gives a half-life near one year for results |
| Simple expected-points sites | Clean sheet chance as exp(minus expected goals conceded); xG and xA times the points per goal and assist | The points-assembly stage, and a sanity check for your numbers |

Three findings from OpenFPL should set your expectations:

- **A last-5-matches average is a real baseline, and good models beat it only modestly.** One-gameweek RMSE for players who went on to score 5+ points was 5.61 for the last-5 average, 5.17 for the leading commercial model and 5.14 for OpenFPL. Big hauls stay mostly unpredictable.
- **Minutes are where models win or lose.** OpenFPL was weaker on players who did not play or blanked, and the paper puts that down to having no expected-minutes or team-news input. Your pre-deadline snapshots are the raw material for exactly that.
- **Test on a later season than you tuned on.** OpenFPL developed on 2020-21 to 2023-24 and tested on 2024-25 gameweeks collected afterwards.

### Why structural and not machine learning first

- You can write it in plain Java with no ML library, which matches your goal of writing the core yourself.
- Each stage has its own unit tests and its own explanation, so the `reason` field comes for free.
- It handles fixtures correctly by construction: a striker's expected goals fall when his team's expected goals fall.
- The cost: it will not find interactions a boosted-tree model can. Plan a v3 that trains such a model on the same stored features and compare the two honestly. That comparison is a strong interview story.

### The pipeline

1. **Team strength.** Rate every team's attack and defence from time-decayed xG and goals. Output: expected goals for and against, for every upcoming fixture.
2. **Minutes.** For every player and fixture: probability of starting, probability of reaching 60 minutes, expected minutes.
3. **Player rates and shares.** Shrunk xG and xA per 90, expressed as the player's share of his team's expected goals while on the pitch.
4. **Event expectations.** Expected goals, assists, clean sheet probability, goals conceded, saves, defensive contribution, bonus, cards, per fixture.
5. **Points assembly.** Apply the season's scoring rules to get expected points per fixture; sum over the next N fixtures.
6. **Distribution (optional).** Simulate each fixture a few thousand times with a seeded generator to get the chance of a haul, not only the average.
7. **Calibration.** Compare predicted and actual on training seasons, correct systematic bias per position.
8. **Scout score.** Value against price band, plus breakout flags that mark a player the crowd has not noticed yet.

Sources for this section: [OpenFPL paper](https://arxiv.org/html/2508.09992v1) · [AIrsenal repository](https://github.com/alan-turing-institute/airsenal) · [Dixon-Coles decay as used in a 2026 paper](https://arxiv.org/pdf/2605.16066) · [expected points method](https://james-leslie.github.io/fplstat/expected-points)

## 9. The algorithms, stage by stage

Each stage below gives the method, the formula, the tunable parameters and the known weakness. Parameters marked "tune" are fitted on training seasons only.

### Stage 1: team strength (time-decayed Poisson ratings)

Each team gets an attack rating and a defence rating; 1.0 is league average. Expected goals for the home side in a fixture:

```latex
\lambda_{home} = \mu \cdot att_{home} \cdot def_{away} \cdot h \qquad \lambda_{away} = \mu \cdot att_{away} \cdot def_{home}
```

Here mu is league-average goals per team per match and h is home advantage. Fit the ratings by repeating two updates until they stop changing:

```latex
att_i = \frac{\sum_m w_m \, y_{i,m}}{\sum_m w_m \, \mu \, def_{opp(m)} \, h_m} \qquad def_j = \frac{\sum_m w_m \, c_{j,m}}{\sum_m w_m \, \mu \, att_{opp(m)} \, h_m}
```

- y is what team i produced in match m and c is what team j allowed. Use a blend: 0.7 times xG plus 0.3 times actual goals (tune). xG is steadier; goals keep some finishing and goalkeeping quality.
- w is the time weight, `exp(-xi * daysAgo)`. Dixon and Coles' value gives a half-life near a year for results. With xG inside one season, try half-lives of 60 to 120 days (tune).
- After each pass, rescale so the average attack rating is 1. Without that the ratings drift, because doubling every attack and halving every defence fits equally well.
- This iteration is the maximum-likelihood fit of the Poisson model, so you need no optimisation library. It usually settles in under 50 passes.
- **Cold start.** Before gameweek 6, blend with a prior: last season's rating pulled halfway to 1.0, and a fixed weak prior for promoted teams (tune from past promoted sides).
- **Weakness.** A new manager or a key injury changes a team faster than decay can follow. Accept it; flag it in the reason text when a team's last 4 matches differ sharply from its rating.

### Stage 2: minutes

Three numbers per player per fixture: pStart, p60 and expected minutes.

```latex
pStart = avail \cdot \frac{\sum_{k=1}^{K} \rho^{k} \, started_k}{\sum_{k=1}^{K} \rho^{k} \, eligible_k}
```

- Look at the team's last K = 8 matches (tune), most recent first, with weight rho = 0.8 per match back (tune).
- **`eligible` is the important part.** A match the player missed while flagged injured or suspended does not count as "benched". This needs the status history from your snapshots, and it is why a returning starter is not rated as a rotation risk. Snapshots start at gameweek 17 of 2026/27, so an earlier absence still counts as benched.
- `avail` is the API's chance of playing (0, 25, 50, 75, 100) for the next fixture. For later fixtures, move it back toward 1.0 with distance unless the news gives a return date.
- `p60 = pStart * (share of his recent starts that reached 60 minutes)`, shrunk toward the position average.
- `expMinutes = pStart * avgMinutesWhenStarting + (1 - pStart) * pSubOn * avgMinutesAsSub`.
- **Suspension rule.** FPL sets the status to suspended with a 0% chance, so the availability already covers it. Predicting a ban from the number of yellow cards is left out.
- **Weakness.** No knowledge of cup rotation, press conferences or new signings. This is the stage where commercial models are ahead, and where a v3 upgrade (logistic regression on the same inputs) pays most.

### Stage 3: player rates and shares

Shrink each per-90 rate toward a prior, so thin samples sit near average:

```latex
\hat{r}_p = \frac{\alpha + \sum_m w_m \, xG_{p,m}}{\beta + \sum_m w_m \, (minutes_{p,m} / 90)}
```

- alpha divided by beta is the prior mean: the average rate for players of that position and price band. Beta is how many 90s of evidence the prior is worth, about 5 to 8 (tune). This is the gamma-Poisson form of empirical Bayes; you can name it in interviews.
- Use last season's rows too, with a lower weight, matched by player `code`.
- Do the same for xA, saves, cards and defensive actions.
- Convert to a share: `goalShare = playerXgPer90 / teamXgPerMatch`, measured over the same weighted window. Shares are steadier than raw rates when a team's fixtures swing.
- **Penalties.** A penalty is worth roughly 0.76 to 0.79 xG. If the snapshot shows the player is first-choice taker, that xG is real but belongs to the role, not the player. Keep a flag and mention it in the reason; splitting it out properly is a v3 job.
- **Weakness.** Shares assume the player's role is stable. A position change or a new striker beside him breaks that.

### Stage 4: event expectations per fixture

With lambda for (his team's expected goals) and lambda against (the opponent's):

```latex
E[goals] = \lambda_{for} \cdot goalShare \cdot \frac{expMinutes}{90} \qquad E[assists] = \lambda_{for} \cdot assistShare \cdot \frac{expMinutes}{90}
```

```latex
P(clean\ sheet) = e^{-\lambda_{against}} \qquad E[conceded\ penalty] = \sum_{k \ge 0} \left\lfloor \tfrac{k}{2} \right\rfloor \cdot \frac{\lambda_{against}^{k} e^{-\lambda_{against}}}{k!}
```

- **Scaling.** In each fixture, the players' expected goals are scaled so that they add up to their club's lambda, less about 3% for own goals. Assists get the league's assists per goal. An injured player's goals therefore go to teammates.
- **Clean sheet** uses the Poisson chance of zero goals: lambda 1.0 gives about 37%, lambda 0.5 about 61%. It only pays if the player reaches 60 minutes, so multiply by p60.
- **Goals conceded** costs goalkeepers and defenders a point per two goals. Sum the Poisson probabilities directly, as in the formula; do not use lambda divided by 2, which overstates it. A player only answers for goals conceded while on the pitch, so lambda is first multiplied by the expected minutes over 90.
- **Saves:** shrunk saves per 90, scaled by lambda against over the team's usual lambda against, then divided by 3. Slightly biased because of rounding down; simulation in stage 6 fixes it.
- **Defensive contribution:** 2 points when a defender reaches 10 clearances, blocks, interceptions and tackles, or a midfielder or forward reaches 12 including recoveries. Model the count as Poisson with mean (shrunk actions per 90 times the minutes over 90 of a player who plays) and take the probability of reaching the threshold. Compare with the plain hit rate over recent matches and keep whichever calibrates better.
- **Bonus:** no public expected-bonus metric exists, so fit your own on archive data. Per position, a least-squares fit of bonus points on goals, assists and clean sheet, then apply it to the expectations above. Three coefficients per position. Milestone 7 tried it (`BonusWeights`): on seasons left out of the fit it was slightly worse than a shrunk rate per 90, so the rate stays.
- **Cards:** shrunk yellow rate times minus 1. Ignore reds, own goals and penalty misses in v2.

### Stage 5: points assembly

```latex
E[pts_f] = pPlay + p60 + g_{pos} E[goals] + 3 E[assists] + c_{pos} \, p60 \, P(cs) - E[conceded] + \tfrac{1}{3} E[saves] + 2 P(defcon) + E[bonus] - E[yellow]
```

- g and c are the goal and clean sheet points for the position, read from the season's rules config, never hard-coded.
- Projection for the horizon is the sum over the next N fixtures. A double gameweek is simply two fixtures.

### Stage 6: distribution by simulation (optional, after everything else works)

For each fixture, draw team goals from Poisson(lambda), assign each goal to a scorer and an assister using the shares, draw minutes from pStart and p60, and score the result. Repeat 5,000 times with a seeded generator. You get the chance of 10+ points and a floor and ceiling, which is what a "differential" filter really wants. The simulated average must match stage 5, which gives you a free cross-check.

### Stage 7: calibration

- On training seasons, bucket predictions (for example clean sheet probability in tenths) and compare with what happened.
- If a position is biased, fit a per-position line `actual = a * chance of playing + b * predicted` and apply it. The first term is tied to playing so that nobody gets points on the bench. Do not fit anything fancier until you have several seasons.
- Store a and b with the model version.

### Stage 8: scout score and breakout flags

The score stays as in section 3 (projection, value against price band, small momentum weight), with the v2 projection plugged in. On top, compute flags that describe why a player may be early:

| Flag | Rule | Why it finds picks early |
| --- | --- | --- |
| `MINUTES_RISING` | started the last 3 after starting under half before | new starters are underpriced for weeks |
| `UNDERLYING_AHEAD` | expected points over the last 6 exceed actual points by a margin | bad luck tends to end; the crowd follows actual points |
| `FORM_ABOVE_SEASON` | xG plus xA per 90 over the last 4 is well above his season rate | a role change shows up here first |
| `FIXTURE_SWING` | his team's expected goals over the next 4 beat the previous 4 by a margin | fixtures turn before ownership does |
| `LOW_OWNED` | ownership under the differential threshold | by definition |

Flags do not change the score in v2. Backtest each one: does a flagged player beat an unflagged one with the same projection? Promote a flag into the score only if it does. In 2025/26 none did: only `MINUTES_RISING` was clearly different from zero, and its players got fewer points than projected.

## 10. Data the database must hold

The algorithm needs three new collections and more fields in two existing ones. The urgent part is the snapshot-only data: status history cannot be backfilled, and stage 2 depends on it.

### Changes to section 2

| Collection | Status | Fields the algorithm needs | Used by | Can it be backfilled? |
| --- | --- | --- | --- | --- |
| `player_match_stats` | extend | minutes, started, goals, assists, xG, xA, xGC, goals conceded, clean sheet, saves, bonus, bps, yellow, red, defensive contribution (an action count: confirmed on a live response, threshold 10 for defenders, 12 for midfielders and forwards), clearances-blocks-interceptions, tackles, recoveries, total points, price and ownership at the match (backfilled gameweeks only), home flag, opponent, kickoff | stages 2, 3, 4 | Yes for this season, from `element-summary`. Verify each field name on your saved sample |
| `gameweek_snapshots` | extend | status, chance of playing this round and next round, price, ownership, transfers in and out for the event, price change, penalty and set-piece order, FPL's own next-gameweek projection | stage 2, flags, baselines | **No.** Only what you capture exists |
| `daily_status` | new | per player per day: status, chance of playing, price | stage 2 `eligible` logic, price history | **No.** Cheapest fix: keep the daily raw `bootstrap-static` and derive this later |
| `fixture_snapshots` | new, or a field on snapshots | the fixture list as known before each deadline (which gameweek each fixture sat in) | honest backtests of doubles and blanks | **No** |
| `team_match_stats` | new, derived | per team per fixture: goals for and against, xG for and against, home flag, kickoff | stage 1 | Yes, by summing player rows |
| `team_ratings` | not stored, recomputed in milliseconds | season, gameweek, attack, defence, home advantage, league mean, model version | stages 1, 4, reason text | Yes, recomputed |
| `predictions` | new, append-only | per player per fixture of every final list: chances of starting, playing and reaching 60 minutes, expected minutes, goals, assists, clean sheet probability, both clubs' expected goals, bonus, defensive contribution, expected points, model version, generated time. Unique `{season, gameweek, playerCode, fixtureId}` | calibration, track record | **No.** A prediction written after the match proves nothing |
| `model_params` | not a collection: `ModelParameters` in the code | per model version: decay rates, prior strengths, bonus coefficients, calibration a and b, which seasons they were tuned on | reproducibility. In the code, Git shows when a value changed, and a value can't differ between the tests and the server | n/a |
| `scoring_rules` | config per season | points per goal by position, clean sheet points, thresholds for defensive contribution, bonus rules version | stage 5 | n/a |

### Notes

- **Checked against a live element-summary response on 11 Nov 2026: every match-row field above exists (keys include starts, goals\_scored, expected\_goals as a string, expected\_assists, expected\_goals\_conceded, defensive\_contribution, value, selected, transfers\_balance). Match rows carry no team id and no status or news, so derive the player's team from the fixture join (was\_home) and keep the snapshots.** Your saved `element-summary-1.json` is the authority. Run the PowerShell line from earlier that lists the keys of `history[0]`, and build the DTO from that list.
- **Team xG is not given directly.** Sum the players' xG per fixture and store it in `team_match_stats`. Add a reconciliation check: team goals from player rows must equal the fixture score, less own goals.
- **Store FPL's own projection, never use it as an input.** It is a free baseline to beat, and using it as a feature would leak whatever FPL knows into your model without you understanding it.
- **Keep the extra columns even if v2 ignores them** (bps, influence, creativity, threat). A v3 machine-learning model wants rolling averages over the last 1, 3, 5 and 10 matches of everything, and storage is cheap.
- **Size check.** Predictions are about 800 players times 4 fixtures times 38 runs, roughly 120,000 small documents a season. Fine for Mongo; index `{season, gameweek, modelVersion}` and `{season, playerCode, fixtureId}`.
- **Optional later source.** OpenFPL added Understat data for richer team and shot features. Leave it out of v2; one upstream API is enough risk for now.

### What this changes in the build order

- **Milestone 1** is unchanged and more urgent: the daily raw archive is what makes `daily_status` and `fixture_snapshots` recoverable later.
- **Milestone 3** stores the wider field list and derives `team_match_stats`.
- **Milestone 5 becomes two weekends:** 5a team ratings and Poisson utilities; 5b minutes, shrinkage, shares and points assembly.
- **Milestone 7** adds calibration tables. The backtest writes its predictions to a local file and its summary to `src/main/resources/backtest`, so the server never runs it or stores its rows.

## 11. Tests for the algorithm

Four kinds of test, from cheapest to most valuable: exact unit tests on the maths, property tests that must hold for any input, recovery tests on synthetic data where you know the right answer, and calibration tests on real seasons.

### Unit tests (exact numbers)

| Stage | Test | Expected |
| --- | --- | --- |
| Poisson utilities | probability of 0 goals at lambda 1.0 and 0.5 | 0.368 and 0.607 |
| Poisson utilities | probabilities for k = 0 to 15 sum to | 1 within 1e-9 |
| Goals conceded | expected points lost at lambda 2.0, summed by hand in a spreadsheet first | your hand-worked value |
| Shrinkage | player with zero minutes | exactly the prior mean |
| Shrinkage | player with 3,000 minutes | within 5% of his raw rate |
| Minutes | six starts of 90, fully available | pStart near 1, p60 near 1 |
| Minutes | status says 0% for the next fixture | expected minutes 0 for that fixture only |
| Minutes | missed 3 matches while flagged injured, started every match before | pStart stays high: absences were not benchings |
| Points assembly | one hand-worked midfielder and one defender | match to 2 decimals |
| Scoring rules | same inputs under 2024/25 and 2025/26 rules | differ by exactly the defensive contribution term |

### Property tests (hold for every input)

- Every probability is between 0 and 1, and p60 is never above the chance of playing.
- **Conservation:** the expected goals of all players in a team for a fixture sum to that team's lambda, within a tolerance (own goals and unlisted players explain the gap). Same for assists, which can never exceed goals.
- **Monotonic:** raise the opponent's attack rating and clean sheet probability never rises. Raise the opponent's defence rating and expected goals never rise.
- A forward's clean sheet points are always 0. A double gameweek equals the sum of its two fixtures.
- Same view in, same numbers out. With a fixed seed the simulation is repeatable, and its average is within 0.05 points of the stage 5 formula.

### Recovery tests (synthetic data with a known answer)

- **Team model.** Invent 20 teams with chosen attack and defence ratings, simulate 10 seasons of scores from them with a seeded generator, fit your model, and assert the fitted ratings are close to the invented ones. If this fails, the bug is in your fit, not in football.
- **Identical teams.** All teams equal gives all ratings 1.0 and home advantage equal to the value you simulated.
- **Decay.** A team that turns strong halfway through the data must be rated higher with a short half-life than with a long one.
- **Shrinkage strength.** Simulate players with known true rates and small samples; the shrunk estimates must have lower total error than the raw ones.

### Calibration and accuracy tests (real seasons, inside the backtest)

- **Clean sheets:** group predictions into tenths; in the "30 to 40%" group, roughly 30 to 40% of teams should have kept one.
- **Starts:** same check for pStart against whether the player started.
- **Bias:** mean predicted points minus mean actual points, per position, should be near zero after stage 7.
- **Error against baselines:** RMSE and MAE for one fixture ahead, against the last-5 average and against FPL's own stored projection. Split by outcome group as OpenFPL does: did not play, 2 or fewer points, 3 to 4, 5 or more.
- **Report players who reached 60 minutes separately.** Otherwise a model looks accurate just by predicting zero for benchwarmers.
- **The pass mark for v2:** lower RMSE than the last-5 average on the held-out season, and top-K picks that beat the points-per-game baseline from section 4. If it fails either, that is a finding to write up, not to hide.

### Guard tests

- **Poison test** from milestone 7, now run against every stage: corrupt all data after gameweek t and assert ratings, minutes and projections at t are unchanged.
- **Frozen-data regression test:** a small committed dataset with stored expected output. Any change to a formula must change this file on purpose, in the same commit.
- **Parameter guard:** the build fails if `model_params` for the shipped version lists the test season among its tuning seasons.

Sources for sections 9 to 11: [OpenFPL paper](https://arxiv.org/html/2508.09992v1) · [AIrsenal repository](https://github.com/alan-turing-institute/airsenal) · [Dixon-Coles decay value](https://arxiv.org/pdf/2605.16066) · [Poisson clean sheet examples](https://james-leslie.github.io/fplstat/expected-points) · [simulation approach](https://r-bloggers.com/?p=222292) · [defensive contribution thresholds](https://onsidearena.com/fpl-defensive-contributions) · [scoring only players with 60+ minutes](https://onsidearena.com/fpl/predicted-points?gw=1)

## 12. GDPR and regulatory compliance

The project is low-risk by design but not exempt: it holds personal data about real footballers, and its data belongs to the Premier League. The plan below keeps it small, private by default and non-commercial, and it needs three decisions from you before milestone 1 ships. This is a good-practice plan, not legal advice.

### Where the data comes from

You call the Premier League's own servers on `fantasy.premierleague.com`, so this is official FPL data, not community data. "Unofficial" only means the API is undocumented and has no published licence or support. Community projects (wrapper libraries, the vaastav archive in section 4) are copies of the same data, so they do not change who owns it. In practice you have no written permission, only the fact that the endpoints answer.

### Whose personal data you hold

| Data | About | Why it matters | What to do |
| --- | --- | --- | --- |
| Names, minutes, goals, xG, price, ownership | Footballers | GDPR still applies to personal data that is already public. Performance stats are low risk, and legitimate interests (Art. 6(1)(f)) is the likely basis | Keep it. Write a one-page legitimate-interests note: purpose, why you need it, how you balance it against the players' privacy |
| `status`, `news`, `chance_of_playing_next_round` | Footballers | Injury information is health data (Art. 9), which is only allowed under narrow conditions. Whether media-reported injuries count as "made public by the data subject" is uncertain | Decision A below |
| IP addresses in nginx and app logs | Visitors | An IP address is personal data | Rotate the logs and state the retention period in the privacy notice |
| Cookies, analytics, accounts | Visitors | Cookies and analytics need consent under the ePrivacy rules, and accounts add many obligations | Build none of them in v1: public, no login, no analytics |

You are in Ireland, so the regulator is the Data Protection Commission and the law is GDPR plus the Data Protection Act 2018. Confirm that the Hetzner server sits in an EU region, and keep MongoDB closed to the internet, which it already is.

### What the source's terms say

The first five rows are from the Premier League website terms. The last three are from the [terms of the FPL game](https://fantasy.premierleague.com/help/terms), read on 27 December 2026. They bind registered players of the game.

| Rule in the terms | What we do |
| --- | --- |
| Commercial use is not permitted | Free forever: no ads, no paid tier, no affiliate or betting links |
| Building a database from material taken from the site needs written approval, and the site is protected by database rights | This is the main leftover risk, because you do store a database. Keep it personal and non-commercial, never republish raw data, serve only derived scores, and ask the Premier League in writing before you ever go public at scale |
| Badges, logos and brand names need written permission | No club badges and no player photos: ignore the `photo` field and badge URLs, and use text and your own icons |
| Deep links need approval, home-page links do not | Link only to the FPL home page |
| No unauthorised access or denial of service | About 1 request per second with backoff, a `User-Agent` that names the project and a contact email, and stop if asked |
| Game terms 28(d): no automated extraction of data, also not for free projects | **This is not solved.** The app does collect automatically. Teodor asked the Premier League for permission in writing on 27 December 2026. Until there is an answer the site stays private, and a no means that collecting stops |
| Game terms 28(b): no commercial use of the game's information | The same as above: free forever |
| Game terms 29: the league claims the rights to the game's data | No copies of FPL's answers are republished. The website does show prices, ownership and real points beside our own calculations |

### Three decisions to make before milestone 1 ships

1. **Decision A: injury text.** My recommendation: strip `news` before anything is stored, keep the numeric chance of playing and a coarse status, and never show `news` in the API or UI. The model does not use the text, so you lose nothing, and the raw archive stops holding health text. *Decided 2026-12-27 for the website:* it shows the coarse status in words (injured, suspended, doubtful) beside the name, never the text. It is private for now. Before it goes public, showing those words needs a legal basis under Art. 9.
2. **Decision B: the test fixtures.** `bootstrap-static.json` in `src/test/resources` holds all 672 players with their `news` text. If the repo is public, that republishes the data. Trim it to about five players and remove `news`.
3. **Decision C: retention.** Choose how long `raw_responses` and server logs are kept, and write the number down. A stated period is what the regulator expects, and the exact figure matters less than having one. *Decided:* 12 months for `raw_responses`, 2 years for all other player data, 14 days for backups on the server. Server logs are open until the site goes public.

### Compliance step in each milestone

| Milestone | Compliance step |
| --- | --- |
| 1 Client and raw archive | `User-Agent` with contact email, rate limit, strip `news` (Decision A), trim the test fixtures (Decision B) |
| 2 Reference data | Store players by `code` with only the fields the model needs, and no `photo` or badge URLs. Add a `suppressed_players` list keyed by `code` |
| 3 Match stats | Honour the suppression list here too |
| 4 Snapshot and scheduler | A retention job for `raw_responses` and log rotation, using the period from Decision C |
| 5 to 6 Signals, model, endpoint | The API serves derived scores only: no raw dump endpoints, no `news`, and every response carries a source and disclaimer line |
| 8 React UI | Footer with source credit, "not affiliated with the Premier League", a privacy notice link and a contact email. No cookies, no analytics, and no third-party fonts or CDNs, because each one sends visitors' IP addresses to another company |
| 9 Make it defensible | A README section "Legal and data", the privacy notice, a one-page record of processing, and a breach plan: if personal data leaks and it puts people at risk, tell the Data Protection Commission within 72 hours. Encrypted backups, and keep MongoDB auth on and bound to localhost |

### If a player or club objects

Footballers have sent objection requests (Art. 21) to sports data firms. Put a contact email in the footer and answer within one month. Handling a request should take one line: add the player's `code` to `suppressed_players`. The pipeline and API stop using them, and they are removed from everything stored, the raw copies included.

### Compliance tests

- A suppressed player never appears in `/scout` and their detail endpoint returns 404.
- A guard test over every API response asserts that `news` and `photo` fields never appear.
- The retention job deletes `raw_responses` older than 12 months and other player data older than 2 years, and keeps newer data and the list of suppressed players.

### What I could not verify

- The legal articles I found are about UK GDPR. The points used here work the same under EU GDPR, but I did not check Irish Data Protection Commission guidance.
- I do not know whether the Premier League's database-rights clause is enforced against personal projects that use this API. Treat it as a risk to keep small, not as permission.

Sources: [Irwin Mitchell on GDPR in sport](https://www.irwinmitchell.com/news-and-insights/expert-comment/post/102hi9n/data-protection-in-sport-tackling-gdpr-issues) · [CMS on player data and Art. 9](https://cms.law/en/gbr/legal-updates/The-future-of-sports-data-Project-Red-Card-and-performance-data) · [Computer Weekly on player objections](https://www.computerweekly.com/news/366622859/Footballers-object-to-processing-of-performance-data) · [Premier League website terms](https://www.premierleague.com/terms-and-conditions)
