# Milestone 4: snapshot before each deadline

FPL overwrites prices, ownership and injury status all the time. This milestone saves them in the last hour before every deadline, so that later we can show what was known at that moment. It also adds a log of what the app did, an alert when something breaks, and the deletion of old data.

```text
DeadlineCapture, every 5 minutes, own thread:
  deadline within 60 minutes and no snapshot yet? -> fetch -> store raw copies -> SnapshotBuilder -> SnapshotStore

DataCollector, start-up and hourly:
  PlayerRemoval -> RawArchiveJob -> ReferenceSync -> SnapshotRebuild -> report -> MatchStatSync -> RetentionJob
```

## The classes

### `domain`

| Class | What it is | Why |
| --- | --- | --- |
| `Gameweek` | Number, deadline, finished, checked | The capture looks up deadlines in our own database, without calling FPL |
| `PlayerSnapshot` | What was known about one player before one deadline | The scoring model will read these |
| `FixtureSnapshot` | The unplayed matches as the list stood then | A match can move to another gameweek later, and a backtest must not know that early |
| `GameweekSnapshot`, `SnapshotSource` | Both together, and how fresh the data was: `DEADLINE` or `DAILY` | A snapshot made from a morning copy can be told apart |

### `ingestion`

| Class | What it does | Why |
| --- | --- | --- |
| `DeadlineCapture` | Checks every 5 minutes and captures when a deadline is near | See "Why ask every 5 minutes?" |
| `SnapshotBuilder` | Turns FPL's two bodies into a snapshot | Refuses data from after the deadline, whoever calls it |
| `SnapshotRebuild` | Makes a missing snapshot from the newest raw copy fetched before the deadline | The second safety net, and how gameweek 17 gets its snapshot |
| `JobRunner`, `JobResult` | Runs a job, writes the outcome to `ingestion_runs`, never throws | Every job is logged in the same way |
| `AlertClient` | Reports to Healthchecks.io | See "Alerts" |
| `RetentionJob` | Deletes raw copies and run records older than 12 months | The period in `CLAUDE.md` |
| `SuppressedPlayerFilter` | Takes suppressed players out of a body before it is stored | Fixture lists and gameweek bodies name a player only by this season's id, so it remembers that id |
| `PlayerRemoval` | Removes a newly suppressed player from snapshots and old raw copies | Rewrites the copies once per player, then notes that it is done |

### `persistence`

| Class | What it does | Why |
| --- | --- | --- |
| `SnapshotStore` | Saves snapshots and finds the next deadline | A complete gameweek is never changed |
| `GameweekDocument`, `IngestionRunDocument`, `IngestionRunRepository` | Stored shapes and access | As in the earlier milestones |
| `SuppressedPlayers`, `SuppressedPlayerDocument` | Now also hold the player's id and club per season | Needed to find the player in old copies |

## Ideas worth being able to explain

**Why ask every 5 minutes instead of planning a job at the right time?** A planned job is lost when the app restarts. A question to the database gives the right answer whenever it is asked. A failure needs no special handling either, because the next check simply finds that the snapshot is still missing.

**How do we know a snapshot is from before the deadline?** The time is taken after FPL has answered and compared with the deadline in that same answer. FPL must also still call the gameweek "next".

**What if the app stops halfway through saving?** The fixture snapshot is written last. While it is missing, the gameweek counts as not saved, and the next try starts again.

**What if FPL moves a deadline?** The fresh answer contains the new deadline. The app stores it and comes back an hour before it. The hourly sync reads the capture's copy too, so it can't bring the old deadline back. One limit: if FPL moves a deadline forward, to an earlier time, after the 09:00 copy, the capture can come too late. The morning copy is then used.

**Why a second thread and a fair lock?** Loading a season's match stats takes about 12 minutes, and a capture can't wait that long. All FPL calls still share one queue, so the limit of one call per second holds. A fair lock serves the queue in order, so the capture waits for one call and not for hundreds.

**Why do the capture's raw copies have their own name?** The unique index allows one copy per name and day, and the daily copy already has the name `bootstrap-static`. The capture's copy is called `deadline-18-bootstrap-static`, so the index did not have to change.

**Why is FPL's own projection stored?** As a baseline to beat. The model never gets it as input.

## Alerts

A crashed app can't report that it crashed. So the app sends a good report every day once the daily copies are stored, and Healthchecks.io sends an email when that report doesn't arrive. The app also reports a failure when a capture still fails 30 minutes before the deadline, and when a gameweek has no snapshot at all. The reports contain no FPL data. The address is a secret and is never logged.

## Suppressing a player

Still one line, with the player's `code`:

```js
db.suppressed_players.insertOne({ _id: 123456 })
```

On the next hourly run, or after a restart, the player is removed from `players`, match stats, snapshots and all raw copies. The entry then shows `rawCopiesCleaned: true`. Keep the entry, because it is what stops the player from being stored again.

## The tests

- `SnapshotIntegrationTest` uses a real MongoDB 7 and a clock the test can move. One snapshot in the last hour and then nothing more, a retry after a failure, a late answer refused, a moved deadline followed, a missed snapshot rebuilt, a suppressed player gone from every copy, and old data deleted.
- `AlertClientTest` checks that a broken alert service never stops a job and that its address is never logged.
- `HttpFplClientTest` checks that another caller gets its turn during a long load.
- `DataCollectorTest` checks the order of the jobs, the daily report and what is written to the run log.

On 2026-12-27 the capture also ran against the real FPL API, with an empty test database and a clock set to 55 minutes before the gameweek 18 deadline. It stored 689 players and 220 unplayed matches.

## Updating the server

1. Create a free account at [Healthchecks.io](https://healthchecks.io) and add one check: period 1 day, grace time 3 hours. Copy its ping URL.
2. In the folder with `fplscout/docker-compose.yml`, add this line to `.env`, with your own URL:

   ```text
   FPLSCOUT_ALERT_URL=https://hc-ping.com/your-id
   ```

3. In `docker-compose.yml`, add this line to the app's `environment`:

   ```yaml
   FPLSCOUT_ALERT_URL: ${FPLSCOUT_ALERT_URL:-}
   ```

4. After the merge, rebuild and restart:

   ```bash
   docker compose build --no-cache app
   docker compose up -d app
   ```

5. Check the log. From 09:00 UTC on, the check at Healthchecks.io also turns green:

   ```bash
   docker logs fplscout-app 2>&1 | grep -E "Snapshot|failed|Alert"
   ```

   Expect a line such as `Snapshot of gameweek 17 made from the copy of ...`.

To see the last runs:

```bash
docker exec -it fplscout-mongo mongosh -u fplapp -p --authenticationDatabase fplscout fplscout --eval 'db.ingestion_runs.find().sort({startedAt: -1}).limit(10)'
```
