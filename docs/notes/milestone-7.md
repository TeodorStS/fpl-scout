# Milestone 7: testing the model on past seasons

The app can now show how good its picks are. A replay goes through old seasons gameweek by gameweek, lets the model see only what was known at each deadline, and compares its picks with four simple methods. Past lists of the live app can also be shown with the real points beside them.

```text
archive folder -> ArchiveReader -> ArchiveSeason -> ArchiveGameweekView -> ScoutModel (the same as live)
                                        |                                       |
                                  real points ----------> Metrics <--------- picks
                                                             |
                                 src/main/resources/backtest/2025-26.json -> GET /api/v1/backtest/summary
```

## The result

Model v2.1 on 2025/26, a season that had no part in making it. For gameweeks 6 to 35, each method picked 5 players per position, and their real points over the next 4 matches were counted.

| Method | Points per pick | The model got more by | 95% range |
| --- | --- | --- | --- |
| **Model** | **15.41** | | |
| Crowd (most net transfers in) | 14.98 | 0.43 | -0.11 to 0.98 |
| Points per game | 14.84 | 0.57 | -0.26 to 1.42 |
| Form (last 4 matches) | 13.98 | 1.43 | 0.85 to 2.03 |
| Random starter at a similar price | 12.39 | 3.02 | 2.06 to 3.97 |

**In plain words: the model clearly beats form and blind picking. It does not clearly beat points per game or the crowd.** For those two the range includes zero, so the lead could be luck.

### Why there were two runs

The plan was to run this test once. These numbers are from a second run, because the review of the first one found a mistake. The archive of 2024/25 has no counts of defensive actions, and the code read the gap as zero. In the test of 2025/26 defenders and midfielders therefore got too few projected defensive points. Now a season without counts is ignored for that one rate, and a test checks it. No setting was changed between the runs.

| Method | First run, with the mistake | Second run |
| --- | --- | --- |
| **Model** | 14.99 | **15.41** |
| Crowd | 14.98 | 14.98 |
| Points per game | 14.84 | 14.84 |
| Form | 13.98 | 13.98 |
| Random starter | 12.41 | 12.39 |

In the first run the model's lead over the crowd was 0.02 (-0.61 to 0.63) and over points per game 0.15 (-0.76 to 1.11). A second look at a test season is weaker proof than a first one, so the live lists of 2026/27 matter even more. The full first result is in Git, in commit `ae3cfdb`.

### In more detail

By position, in points per pick:

| Position | Model | Points per game | Crowd | Form | Random starter |
| --- | --- | --- | --- | --- | --- |
| Goalkeepers | 13.73 | 12.23 | 13.44 | 12.71 | 11.70 |
| Defenders | 15.53 | 14.01 | 14.80 | 13.42 | 11.98 |
| Midfielders | 16.23 | 15.54 | 15.91 | 14.41 | 12.73 |
| Forwards | 16.15 | 17.58 | 15.76 | 15.40 | 13.15 |

The model has the highest number for goalkeepers, defenders and midfielders. Its lead over points per game is clear only for goalkeepers and defenders, and no lead over the crowd is clear. For forwards, points per game did better, though not clearly.

- **The whole ranking:** the order of all starters matched the real one better than any simple method did. The rank correlation is 0.29, against 0.24 for points per game, 0.18 for form and 0.13 for the crowd. 1 would be perfect and 0 is chance, so football stays hard to predict.
- **One match ahead:** the typical error (RMSE) is 1.95 points, against 2.10 for the average of the last five matches.
- **The chances are honest:** clubs with a projected clean sheet chance of 30% to 40% kept one in 32% of the matches. Players with a projected chance of starting of 80% to 90% started in 86%.
- **Big scores are not foreseen:** when a player got 5 points or more, the model had projected about 5 fewer. An average can't predict a hat-trick.

The breakout flags of the design document change nothing in the model. Only one was clearly different from zero: players who had just become starters got 1.1 points *fewer* than projected. So no flag was added to the score.

## The classes

### `backtest` (plain Java)

| Class | What it does | Why |
| --- | --- | --- |
| `ArchiveReader` | Reads a season from the archive's CSV files | FPL gives out ids again every season, so it turns them into the codes that stay |
| `CsvTable` | Reads chosen columns of a CSV file | The columns with names, news and photos never leave it |
| `ArchiveSeason` | One past season, with prices and transfers at each deadline | A player's price must be the one of that week, not of today |
| `SeasonRules` | The scoring rules of each season | A goalkeeper's goal was worth 6 until 2023/24, and defensive points began in 2025/26 |
| `ArchiveGameweekView` | What was known at one deadline | It is the same kind of view the live app uses, so the model can't tell the difference |
| `Backtest`, `Moment` | Goes through a season and keeps what was projected and what happened | |
| `PickMethod`, `Baseline` | The model and the simple methods, behind one interface | They get the view and never the results |
| `Metrics` | Turns the replay into the numbers above | |
| `Statistics` | Median, rank correlation, uncertainty range, least squares | The JDK doesn't have them |
| `Flag` | The breakout flags | Tested here before they may change a score |
| `Tuner` | Tries settings on the older seasons | |
| `SeasonTest` | The final test | Refuses a season that the settings were tuned on |
| `BacktestSummary`, `BacktestReport` | The stored result, and the same as text | |

### Elsewhere

| Class | What it does | Why |
| --- | --- | --- |
| `cli/BacktestMain` | The command, without Spring and without a database | |
| `scoring/Correction` | A straight line that moves a position's projections | See below |
| `scoring/BonusWeights` | A formula for bonus points | Tried and not used, see below |
| `api/TrackRecordController`, `TrackRecordService` | The three new addresses | |
| `api/RunListResponse`, `RunResponse`, `BacktestResponse`, `Names` | The shapes of the answers, and the names in them | |

`TeamMatchStat.bothSides` moved out of `TeamMatchStatCalculator`, because the archive needs the same sums.

## Ideas worth being able to explain

**What is leakage?** Using something in a test that was not known at the time, such as today's price or a season's total. It makes a bad model look brilliant. Here the model can only ask a `GameweekView`, and the view hides everything from after the deadline.

**How do you know that it works?** Two tests. The *poison test* changes everything after gameweek 12 to nonsense and checks that the picks of gameweek 12 stay exactly the same. The *perfect model test* gives a fake model the real points and checks that it comes out near perfect. If it didn't, the measuring would be wrong.

**Why should 2025/26 be used only once?** If you try settings until the test looks good, the test no longer proves anything. The settings were committed and pushed first, and the commit with the result came after. It was run again only to repair a mistake, as explained above, and no setting was changed because of a result. A test fails the build if the settings ever list the test season.

**What does the 95% range mean?** The replay has only 30 gameweeks, so luck matters. The program draws gameweeks at random 10,000 times and looks at how much the average moves (a bootstrap). It draws runs of four gameweeks, because neighbours look ahead to the same matches.

**Why do all methods pick among the same players?** All of them choose from those the model expects to play at least half of the time. Otherwise a simple method would pick injured players and lose for a silly reason. This makes it harder for the model to win.

## Tuning

The settings were chosen on 2022/23 (from gameweek 21), 2023/24 and 2024/25. The program changed one setting at a time and kept a change if the projections came closer to the real points of regular players.

| Setting | Before | Now |
| --- | --- | --- |
| xG against goals for club strength | 70% xG | only xG |
| Age at which a match counts half | 90 days | 120 days |
| Last season's matches | not used | count, but fade with age |
| Matches used for the chance of starting | 8 | 12 |
| Weight of each match against the one after it | 0.8 | 0.7 |
| Full matches of evidence given to the average player | 6 | 3 |

- **Correction per position:** goalkeepers and defenders were projected too high. A straight line per position fixes that. It helped on seasons that were left out when it was fitted, so it stays.
- **Bonus formula:** it was slightly worse than each player's own bonus rate, so it is not used.
- **The 70/25/5 score:** no other mix was clearly better, so it stays.
- **The gain is small.** The average miss over four matches went from 6.93 to 6.84 points. Most of what is left is luck.

## Fixes in the live app

- A match that is still being played at a deadline doesn't count as finished any more.
- A missed match is compared with the injuries of the same season, not only of the same gameweek number.
- An alert is sent if a final list is made after its deadline.

## The API

| Address | Answer |
| --- | --- |
| `/api/v1/scout/runs` | The final lists of this season that were made before their deadline |
| `/api/v1/scout/runs/{gameweek}` | The top 5 per position of one list, with the real points beside each pick |
| `/api/v1/backtest/summary` | The numbers of this page |

A list's average appears only when all of its matches have been played, because half a result misleads.

## Running it yourself

The archive is large and stays outside the repository. In PowerShell, in the project folder:

```powershell
git clone --depth 1 https://github.com/vaastav/Fantasy-Premier-League ..\fpl-archive
.\mvnw.cmd -q compile
.\mvnw.cmd -q exec:java "-Dexec.mainClass=ie.teodor.fplscout.cli.BacktestMain" "-Dexec.args=test ../fpl-archive 2025-26"
```

It takes a few seconds and prints the tables. It also writes `src/main/resources/backtest/2025-26.json`, which is the same as the one in Git as long as the model hasn't changed. Every single projection goes to `target/backtest`. Codes of suppressed players can be added at the end, with commas between them.

## Known limits

- The archive doesn't say who was injured, so in the replay everybody counts as fit. The crowd knew better, and the live app does too.
- It has only the final match dates. A match that was moved later is already on its new date.
- The first 15 gameweeks of 2022/23 have no xG and no starts, because FPL didn't publish them yet. They are left out.
- Defensive points exist only since 2025/26, so that part could not be tuned.
- Last season's matches help in the replay. The live app started in 2026/27, so it has none to use until 2027/28.
- One season is not proof. The live lists of 2026/27 are the second test.
