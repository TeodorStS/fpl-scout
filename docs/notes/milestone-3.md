# Milestone 3: match stats

This milestone stores what every player did in every match: one row per player per match in `player_match_stats`, and one row per club per match in `team_match_stats`. These rows are what the scoring model will learn from.

```text
DataCollector -> RawArchiveJob -> ReferenceSync     milestones 1 and 2
              -> MatchStatSync -> RawCopies, SeasonState     what does FPL say today?
                               -> GameweekLoader -> FplClient, MatchStatMapper
                               -> TeamMatchStatCalculator
                               -> MatchStatStore -> MongoDB
```

`MatchStatSync` does three jobs, in this order:

1. **Backfill, once.** It asks FPL for each player's whole season (`element-summary`), one player at a time, about one call per second.
2. **Each new gameweek.** When FPL has finished and checked a gameweek, one call (`event/{gw}/live`) gives everyone's numbers.
3. **Totals check, once a day.** It adds up each player's stored points and compares them with FPL's own season total.

## The classes

### `domain`

| Class | What it is | Why |
| --- | --- | --- |
| `PlayerMatchStat` | What one player did in one match | Carries the club he played for in that match, because he may have moved since |
| `TeamMatchStat` | One club's goals and xG in one match | FPL gives no club xG, so we add up the players' xG |

### `fplclient`

| Class | What it does | Why |
| --- | --- | --- |
| `FplClient`, `HttpFplClient` | Two new calls: one player's season and one gameweek | They go through the same rate limit and retries as the old calls |
| `ElementSummaryDto`, `GameweekLiveDto`, `MatchStatsDto` | FPL's JSON as records | Both calls use the same names for the numbers, so they share `MatchStatsDto` |

### `ingestion`

| Class | What it does | Why |
| --- | --- | --- |
| `RawCopies` | Finds the newest stored bootstrap and fixtures copies that can be read and belong together | Taken out of `ReferenceSync`, because two classes now need it |
| `SeasonState` | Answers questions such as "which gameweeks are final?" and "how many matches did this club have?" | Keeps those rules in one place |
| `GameweekLoader` | Fetches rows, for one player or for a whole gameweek | Decides when the single gameweek call is not enough. See below |
| `MatchStatMapper` | Turns FPL's numbers into our row, text into numbers included | An unreadable number stops the load instead of becoming zero |
| `TeamMatchStatCalculator` | Adds player rows up to club rows and marks each match complete or not | Pure calculation, so it is tested without a database |
| `MatchStatSync` | Runs the three jobs above | The only class that knows their order |

### `persistence`

| Class | What it does | Why |
| --- | --- | --- |
| `MatchStatStore` | Saves and reads the rows, and creates their unique indexes | Saving the same row twice replaces it, so a retry never makes duplicates |
| `MatchStatsProgressDocument` | Remembers how far the season has come | After a restart the work continues where it stopped |
| `SuppressedPlayers` | Reads the suppression list | A mistyped entry is now reported in the log and can't hold up the others |

## Ideas worth being able to explain

**Why one row per match and not per gameweek?** When a match is moved, a club can play twice in one gameweek. With one row per gameweek, the second match would overwrite the first.

**Why isn't the gameweek call always enough?** It adds a player's matches together. If his club played twice, the call can't say which match the goal came from. `GameweekLoader` then fetches that club's players one by one. It does the same for a player whose club today did not play in the match he is listed for, because he has moved.

**How do we know which club he played for?** FPL doesn't say. It says whether he was at home, and the fixture says who the home club was.

**Why wait until FPL has checked the gameweek?** Bonus points and corrections arrive after the final whistle. A gameweek is loaded only when FPL marks it as finished and checked, and all its matches are finished.

**What if the app stops halfway?** The backfill saves player by player, and the next run fetches only players who have no rows yet. A new gameweek is saved only after everything has been fetched and understood, and only then marked as loaded.

**What if FPL is down?** One failed player is skipped and tried again next hour. After five failures in a row the run stops and waits for the next hour.

**What if FPL corrects a match weeks later?** The player's stored points no longer match his total, so he is fetched again. At most 50 players a day are fetched this way. Anyone who still differs is listed in the log by player code. The check waits while a gameweek is being played, because FPL's total already includes points we don't store yet. A correction that doesn't change points is not noticed.

**What does `complete` mean on a club row?** That the player rows explain the match: eleven starters on both sides, and the players' goals plus the opponent's own goals equal the score. If a player is missing, the club's xG is too low, and the model can leave that match out.

**Why are price and ownership empty in newer rows?** Only the backfill call has them. From milestone 4 the weekly snapshots store both.

## Suppressed players

They are never fetched and get no rows. Adding a player later deletes his stored rows on the next run, before anything else happens. All matches of his current club are then marked not complete. Milestone 4 also removes him from the raw copies.

## The tests

- `MatchStatMapperTest` uses real saved responses and checks that both FPL calls give the same row for the same match.
- `TeamMatchStatCalculatorTest` uses a 2-1 with an own goal, then takes away a goal and a starter.
- `MatchStatSyncIntegrationTest` uses a real MongoDB 7: a double gameweek gives two rows, a second run changes nothing, an interrupted backfill continues, an unchecked gameweek is left alone, a player who moved keeps his old club, a wrong total is fetched again, and a suppressed player disappears.

On 2026-12-24 the app also ran against the real FPL API with an empty test database. Gameweeks 1 to 15 came from the backfill and gameweek 16 from the single gameweek call. It stored 10,636 player rows and 320 club rows in about 12 minutes. The points of all 686 players added up to FPL's totals, and all 160 matches were complete. A second start made no match stats calls and changed nothing.

## Updating the server

After the merge, bring the new code to the server and run this in the folder with `fplscout/docker-compose.yml`:

```bash
docker compose build --no-cache app
docker compose up -d app
```

The backfill starts by itself and takes about 15 minutes. Restarting in between does no harm. Follow it with:

```bash
docker logs -f fplscout-app | grep "Match"
```

It is finished when you see `Match stats backfill: ... players fetched, 0 failed`, followed by a line about the totals. If a gameweek is being played at that moment, the totals line comes after it. To count the rows yourself:

```bash
docker exec -it fplscout-mongo mongosh -u fplapp -p --authenticationDatabase fplscout fplscout --eval '["player_match_stats","team_match_stats"].forEach(c => print(c, db[c].countDocuments()))'
```

`team_match_stats` should be exactly twice the number of matches in the finished gameweeks.
