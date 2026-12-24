# Milestone 2: reference data and season resolver

Milestone 1 stores FPL's responses as they are. This milestone reads those stored copies and keeps four tidy collections up to date: `seasons`, `teams`, `players` and `fixtures`. It also makes the collector catch up after downtime, and makes GitHub run every test on each pull request.

```text
DataCollector -> RawArchiveJob    fetch what today is missing (milestone 1)
              -> ReferenceSync -> SeasonResolver    which season is this?
                               -> ReferenceMapper   FPL's shapes to ours
                               -> ReferenceStore -> MongoDB
```

## The classes

### `domain`: our own words for football

| Class | What it is | Why |
| --- | --- | --- |
| `Season`, `Team`, `Player`, `Fixture`, `Position` | Plain Java records and an enum | FPL can change its JSON without changing these. The scoring model will use them, so they import nothing from Spring, MongoDB, Jackson or FPL. `DomainIsPlainJavaTest` fails if someone adds such an import |
| `ReferenceData` | Everything one sync writes, for one season | It only exists once every row has been mapped successfully |

### `ingestion`: from raw copy to tidy data

| Class | What it does | Why |
| --- | --- | --- |
| `DataCollector` | Runs at start-up and hourly from 09:00 to 23:00 UTC: archive, then sync | See "Catching up" below. It replaces `RawArchiveScheduler` |
| `ReferenceSync` | Maps the newest usable stored copies and saves the result. Milestone 3 moved the search for those copies to `RawCopies` | It reads the archive, so it costs FPL no extra calls |
| `SeasonResolver` | Now also gives the gameweek 1 deadline and a status: `UPCOMING`, `ACTIVE` or `FINISHED` | All of it comes from FPL's gameweeks, never from the clock |
| `ReferenceMapper` | Turns DTOs into domain objects | The one place that knows position 1 means goalkeeper, and that a team id has to become a team code |
| `ReferenceDataException` | Says which row was wrong, by id | Safe to log, because it never quotes FPL's text |

### `persistence`: how it is stored

| Class | What it does | Why |
| --- | --- | --- |
| `SeasonDocument`, `TeamDocument`, `PlayerDocument`, `FixtureDocument` | The stored shapes, with their unique indexes | Kept apart from `domain`, so the model never sees MongoDB |
| `SuppressedPlayerDocument` | One player who must not be stored | For a player who objects under GDPR |
| `ReferenceStore` | Replaces each document by its unique key, or inserts it if it is new | This is called an upsert, and it is why running the sync twice changes nothing |

## Ideas worth being able to explain

**Why `code` and not `id`?** FPL hands out new ids every season, so 411 is a different player next year. `code` stays the same. We key on `code` and keep the id as `fplId`, because fixtures and match data still use it.

**What happens when a new season starts?** Every document carries its season, and the unique keys include it. When FPL's gameweek 1 deadline moves to next year, the same code writes new documents and never touches the old ones.

**What if FPL sends something strange?** Everything is mapped before the first write. One unknown position or team stops the sync with an error, and the stored data stays as it was. Old but correct is better than half-updated.

**What if a stored copy can't be read?** The sync looks back through up to 14 days of copies and uses the newest one it can read.

**How are the two files kept in step?** Fixtures don't say which season they belong to. The season and the team codes always come from bootstrap, and only fixtures from that same season are used. A fixtures copy is accepted only if its gameweek 1 kicks off within a week of that season's gameweek 1 deadline. Milestone 3 made this check apply to every copy, because in July FPL can switch bootstrap to the new season before it switches the fixtures.

**What about players who leave?** They stay stored, because their past matches still matter.

## Catching up

Milestone 1 ran only at 09:00 UTC, so a restart at that moment lost the day. Now:

- At start-up, if it is past 09:00 UTC, the app fetches whatever today is missing.
- From 09:00 it checks again every hour until 23:00 UTC, but calls FPL only while something is missing.
- The sync runs every time, even when nothing was fetched. That repairs an interrupted sync, and new suppressions apply within the hour during that window.
- Two runs can't overlap: the second waits for the first.
- A failure is logged and never stops the app.

It is all behind `fplscout.archive.enabled`, which is off on a laptop.

## Suppressing a player

Add the player's `code` as the `_id`. The next sync deletes them from `players` in every season and never stores them again. This happens before any mapping, so a problem in FPL's data can't delay it. To apply it at once, restart the app.

```js
db.suppressed_players.insertOne({ _id: 123456 })
```

One limit: the compressed raw copies still contain that player until they are deleted after 12 months.

## GitHub Actions

`.github/workflows/ci.yml` runs all tests on Java 17 for every pull request and every change to `main`, the Docker ones included. It can only read the code and uses no secrets. The two actions it uses are pinned to an exact commit, because a version tag can be moved to different code later.

## The tests

- Plain unit tests cover the mapper, the season status and the timing rules.
- `ReferenceSyncIntegrationTest` uses a real MongoDB 7: two syncs give identical documents, a new season leaves the old one alone, a bad row changes nothing, a postponed match gets its new gameweek, and a suppressed player disappears.
- `CollectingAppStartIntegrationTest` starts the app with collecting on while every FPL call fails.

## Updating the server

After the push, in the folder with `fplscout/docker-compose.yml`. If the `app` service is already there, first add the new `security_opt`, `cap_drop` and `logging` lines from `milestone-1.md`.

```bash
docker compose build --no-cache app
docker compose up -d app
```

Check the log:

```bash
docker logs fplscout-app | grep -E "archived|synced"
```

Expect a line like `Reference data synced for 2026-27: 20 teams, ... players, 380 fixtures`. To count the documents yourself:

```bash
docker exec -it fplscout-mongo mongosh -u fplapp -p --authenticationDatabase fplscout fplscout --eval '["seasons","teams","players","fixtures"].forEach(c => print(c, db[c].countDocuments()))'
```

Run the count again an hour later. It should be the same, unless FPL added a player.
