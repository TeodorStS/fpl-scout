# Milestone 1: client and raw archive

Once a day the app downloads two FPL responses (`bootstrap-static` and `fixtures`), removes injury text and photo references, compresses them and stores them in MongoDB. Nothing uses the data yet. The point is to start collecting now, because old copies can't be fetched later.

```text
DataCollector -> RawArchiveJob -> HttpFplClient      download
                               -> RawBodySanitiser   remove banned fields
                               -> SeasonResolver     label with the season
                               -> RawResponseRepository -> MongoDB
```

## The classes

### `fplclient`: the only code that knows what FPL looks like

| Class | What it does | Why |
| --- | --- | --- |
| `FplClient` | Interface: fetch bootstrap, fetch fixtures, fetch a raw body | The job depends on the interface, so tests use a fake and never call FPL |
| `HttpFplClient` | The real one, over HTTP | See "How the client behaves" below |
| `FplEndpoint` | The two endpoints and their paths | A typo in a path can't compile |
| `FplClientProperties` | Settings: base URL, waits, timeouts, contact email | Configurable without code changes, and tests can point it at a local server |
| `FplClientException` | The one error the client throws | Its message has the endpoint and status, never the response body |
| `Sleeper` | One method that waits | Tests record the waits instead of sitting through them |
| `BootstrapDto`, `EventDto`, `TeamDto`, `ElementDto`, `FixtureDto` | Java records shaped like FPL's JSON | They ignore unknown fields, so a new FPL field can't break us |

Two details worth knowing:

- An `int` can't be null and an `Integer` can. A postponed match has no gameweek or kick-off time, and an unplayed one has no score, so those fields use nullable types.
- `FixtureDto` spells out its JSON names. The automatic naming turns `teamHScore` into `team_hscore`, while FPL sends `team_h_score`, so the score would silently be null.

### `ingestion`: getting data in

| Class | What it does | Why |
| --- | --- | --- |
| `RawBodySanitiser` | Removes `news`, `news_added`, `photo`, `scout_news_link`, `scout_risks` and, since milestone 9, `birth_date`, `region` and `team_join_date` at any depth, and rejects anything that isn't a JSON object or array | Injury text is health data under GDPR (design doc section 12). It is removed before storage, so it never reaches the database |
| `SeasonResolver` | Turns the gameweek 1 deadline into a name such as "2026-27" | The computer's clock can't tell which season FPL is serving in July. FPL's own data can |
| `RawArchiveJob` | Does the daily work for both endpoints | See "How the job behaves" below |
| `DataCollector` | Decides when the job runs. Milestone 2 replaced the original `RawArchiveScheduler` with it, see `milestone-2.md` | Kept apart from the job so tests can run the job directly. It only exists when `fplscout.archive.enabled=true`, so a laptop never collects by accident |

### `persistence` and `config`

| Class | What it does | Why |
| --- | --- | --- |
| `RawResponseDocument` | One stored response: endpoint, season, gameweek, time, day, SHA-256 and the gzipped body | The hash shows whether two days were identical without unzipping them |
| `RawResponseRepository` | Finds and inserts those documents | Spring Data writes the implementation |
| `AppConfig` | Turns on scheduling and provides a `Clock` | Code asks the `Clock` for the time, so a test can pretend it is any day |

## How the client behaves

- It leaves at least 1 second between calls.
- On 429, 5xx or a network error it tries up to 4 times, waiting 2, 4 and then 8 seconds. Other errors, such as 404, fail at once because trying again wouldn't help.
- It gives up on a connection after 5 seconds and on a response after 30.
- Its `User-Agent` names the project and a contact email from `FPL_CONTACT_EMAIL`. Without that variable it refuses to call FPL.

## How the job behaves

- **Safe to run twice.** It skips an endpoint already stored that day. A unique index on endpoint and UTC day means the database would refuse a second copy anyway, even if two runs raced.
- **One failure stays small.** Each endpoint has its own error handling, so one failing doesn't stop the other.
- **The raw copy is saved even if our DTOs can't read it.** After a parser bug we can fix the code and read the archive again.
- **A missing season is left empty.** Fixtures don't say which season they belong to. If bootstrap failed that day, the fixtures are stored with no season instead of a guess.
- **Bodies are never logged.** JSON error messages can quote the text they failed on, so only the type of error is logged.

`gameweek` is the one FPL marks as current: the last one whose deadline has passed.

Raw responses are kept for 12 months. The job that deletes older ones comes in milestone 4.

## The tests

- Each DTO is checked against saved FPL responses, trimmed to five players with the banned fields removed.
- `HttpFplClientTest` runs the real client against a small web server inside the test: a 503 then a 200 gives one successful fetch.
- Tests tagged `integration` start a real MongoDB 7 in Docker, the same version as the server, and throw it away afterwards.

```powershell
.\mvnw.cmd test
```

To skip the ones that need Docker:

```powershell
.\mvnw.cmd test "-DexcludedGroups=integration"
```

## Running it on the server

The app joins the existing `fplscout` Compose project in the homelab-stack repo. Push this repo first, because the server builds the image from GitHub. Values in `<angle brackets>` are yours to fill in, and they belong only in the server's untracked `.env`.

**1. The production database user (already done, 23 December 2026).** The user `fplapp` can only read and write the `fplscout` database, which keeps real data apart from `fplscout_dev`. It was created inside `fplscout`, so that is where MongoDB checks its password (`authSource=fplscout`). To create it again on a new server, open mongosh as the root user:

```bash
docker exec -it fplscout-mongo mongosh -u <root-user> -p --authenticationDatabase admin
```

Then, inside mongosh:

```js
use fplscout
db.createUser({
  user: "fplapp",
  pwd: passwordPrompt(),
  roles: [{ role: "readWrite", db: "fplscout" }]
})
```

A password of letters and digits only is easiest. In the URI, characters such as `@`, `:`, `/` and `%` must be percent-encoded (`@` becomes `%40`), and a `$` in an `.env` file can be read as a variable.

**2. Add two lines to `.env`** next to `fplscout/docker-compose.yml`. The host is `mongo`, the service name, because inside a container `localhost` means the container itself.

```text
MONGODB_URI=mongodb://fplapp:<password>@mongo:27017/fplscout?authSource=fplscout
FPL_CONTACT_EMAIL=<contact-email>
```

**3. Add the service** under `services:` in `fplscout/docker-compose.yml`:

```yaml
  app:
    build: https://github.com/TeodorStS/fpl-scout.git#main
    image: fplscout-app
    container_name: fplscout-app
    restart: unless-stopped
    depends_on:
      - mongo
    mem_limit: 384m
    security_opt:
      - no-new-privileges:true
    cap_drop:
      - ALL
    logging:
      driver: json-file
      options:
        max-size: 10m
        max-file: "3"
    environment:
      MONGODB_URI: ${MONGODB_URI:?set it in .env}
      FPL_CONTACT_EMAIL: ${FPL_CONTACT_EMAIL:?set it in .env}
      FPLSCOUT_ALERT_URL: ${FPLSCOUT_ALERT_URL:-}  # from milestone 4 on
      FPLSCOUT_ARCHIVE_ENABLED: "true"
```

It publishes no ports, because there is nothing to visit yet. `no-new-privileges` and `cap_drop: ALL` take away system rights the app never needs, so a break-in could do less. The log limits stop the log files from slowly filling the disk.

Measured on a laptop with a made-up 700-player response, the container peaked at about 249 MB while fetching, storing and syncing, and used 219 MB afterwards. Java's heap is capped at half the limit, so 384 MB leaves room.

**4. Build and start it.** Use the same two commands after every push. `--no-cache` makes Docker fetch the code again instead of reusing an old build.

```bash
docker compose build --no-cache app
docker compose up -d app
```

**5. Check that a capture landed.** If the app starts after 09:00 UTC and today's copy is missing, it fetches it straight away. Otherwise the first capture happens at 09:00 UTC. It tries again every hour until midnight UTC, so a day is only missed if the app is down, or FPL fails, for all of that time.

```bash
docker logs fplscout-app | grep archived
docker exec -it fplscout-mongo mongosh -u fplapp -p --authenticationDatabase fplscout fplscout --eval 'db.raw_responses.find({}, {bodyGzip: 0}).sort({fetchedAt: -1}).limit(4)'
```

Expect one `bootstrap-static` and one `fixtures` per day, both with a season.
