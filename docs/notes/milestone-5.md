# Milestone 5: projection, signals and normaliser

This milestone predicts how many FPL points every player gets in the next matches. It uses the better model from design sections 8 and 9 directly, not the simple one from section 3. Nothing is shown to users yet: ranking, reasons and the endpoint come in milestone 6.

```text
MongoGameweekViews -> GameweekView (only what was known at the deadline)
  -> TeamStrengthModel   how many goals will each club score?
  -> MinutesModel        how much will each player play?
  -> RateModel           what does the player do in 90 minutes?
  -> PointsModel         splits the club's goals among its players, adds up the points
  -> Signals             seven numbers per player
  -> Normaliser          compares them within one position
```

## The classes

### `scoring` (plain Java, no Spring, no MongoDB)

| Class | What it does | Why |
| --- | --- | --- |
| `GameweekView` | The only way for the model to get data | The live app and the later backtest use the same model |
| `InMemoryGameweekView` | Holds the data and drops everything from after the deadline | The rule sits in one place, so whoever loads the data can't break it |
| `UpcomingMatch` | One coming match seen from one club | |
| `ModelParameters` | Every number that is a choice, with a version | Milestone 7 tunes them. They were guesses until then |
| `Poisson` | Chances for counted things, such as goals | See below |
| `TeamStrengthModel`, `TeamRatings` | An attack and a defence rating per club, 1.0 is average | A goal against a strong defence counts more |
| `MinutesModel`, `MinutesEstimate` | Chance of starting, of reaching 60 minutes, and expected minutes | A great player on the bench scores nothing |
| `RateModel`, `PlayerRates` | xG, xA, saves, cards, defensive actions and bonus per 90 minutes | Pulls small samples towards the average |
| `PointsModel`, `MatchProjection`, `PlayerProjection` | Expected goals, assists and points per match | Applies the season's scoring rules |
| `Signal`, `Signals` | Projected points, value, momentum, minutes, attack, fixtures, clean sheets | The first three will make the score, the others explain it |
| `Normaliser` | Turns a signal into "how far from the average starter in this position" | A defender must not be compared with a forward |

### The rest

| Class | What it does | Why |
| --- | --- | --- |
| `domain/ScoringRules` | Points for goals, clean sheets and so on in one season | FPL changes them between seasons |
| `ingestion/ScoringRulesMapper` | Reads them from FPL's daily answer | If FPL changes their shape, the stored rules stay and the rest of the sync still works |
| `persistence/ScoringRulesDocument` | Stored in `scoring_rules`, one per season | |
| `persistence/MongoGameweekViews` | Loads a view from MongoDB | An empty fixture list counts as missing data and not as "nobody plays" |

## Ideas worth being able to explain

**What is Poisson?** If a club scores 1.5 goals on average, Poisson gives the chance of 0, 1, 2 and so on. The chance of a clean sheet is the chance of 0. At 1.0 expected goals that is 37%.

**How can you rate attacks and defences at the same time?** A club's attack depends on how good the defences it met were, and the other way round. The model starts with everyone at 1.0, works out all attacks, then all defences, and repeats until nothing changes. To test it, I invent 20 clubs with known ratings, simulate ten seasons and check that the model finds the ratings again.

**What is shrinkage?** A substitute with one big chance in 20 minutes has an absurd rate per 90. The model adds six average matches to every player, average for the position and price. After 20 minutes that average wins, after 2,000 minutes the player's own numbers do.

**Why do the players' goals add up to the club's?** Otherwise a club expected to score 1.5 could have players who together score 2.5. It also means that when a striker is injured, the teammates' numbers go up.

**Why is an injury not the same as the bench?** Both look like 0 minutes. The snapshots say whether the player was flagged at that deadline, and such matches are left out. Snapshots start at gameweek 17, so earlier injuries still look like benchings.

**Why is "empty" different from zero?** A player with one match may be great. Zero would call them bad. Empty means "we don't know". A signal about the player needs three matches.

**Why not use half of the expected goals for the conceded points?** FPL takes a point for every two goals, so the first one is free. With 2.0 expected goals the loss is 0.75 points and not 1.

## Tried on real data

On 27 December 2026 I loaded this season's matches up to gameweek 16 and that day's prices and statuses, and projected the next four matches from gameweek 18. Expected points over four matches:

| Position | Top five |
| --- | --- |
| Goalkeepers | Trafford 17.9, Tzolakis 16.7, Verbruggen 16.4, Raya 15.2, A.Becker 15.0 |
| Defenders | De Cuyper 18.8, Hill 18.4, Muharemović 18.3, Silva 18.3, Gabriel 17.3 |
| Midfielders | Wirtz 20.9, Gibbs-White 20.6, Groß 20.3, Barnes 19.6, B.Fernandes 19.4 |
| Forwards | Haaland 20.8, Calvert-Lewin 19.9, N.Jackson 19.8, Isak 18.3, Evanilson 18.1 |

Loading took about half a second and the model 0.2 seconds, for 689 players.

I also predicted gameweeks 8 to 16 one at a time, each only from the matches before it, and compared with the average of the player's last five matches. The number is the typical error in points (RMSE), so lower is better:

| Position | Model | Last five matches | Average prediction too high by |
| --- | --- | --- | --- |
| Goalkeepers | 1.51 | 1.60 | 0.11 |
| Defenders | 2.11 | 2.26 | 0.00 |
| Midfielders | 2.11 | 2.23 | -0.07 |
| Forwards | 2.32 | 2.48 | -0.06 |

The goalkeepers in the first table include the fix for saves from milestone 6. This second table was made before it. This is a first check and not the backtest. It used today's prices for the comparison groups, did not know about injuries, and most of the rows are players who hardly play. Milestone 7 does it properly.

## Known limits

- All parameters are starting values.
- Red cards, own goals, missed penalties and saved penalties are left out. Bonus is a simple rate. Milestone 7 tried a formula, which was no better.
- A new manager, a new signing or a changed role shows up slowly.
- Early in a season there is nothing to go on but averages. Since milestone 7 last season's matches count too, as soon as they are stored.
- `value` needs five starters of a similar price. Very expensive players, such as Haaland, have none, so their value is empty. In the score it then counts as average.
