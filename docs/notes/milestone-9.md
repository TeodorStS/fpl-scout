# Milestone 9: make it defensible

A stranger can now start the project with one command, the data survives a broken server, and old player data deletes itself. The model didn't change.

## The demo

```text
docker compose up --build -> MongoDB in memory, filled by demo/made-up-data.js -> the app -> localhost:8080
```

| File | What it does and why |
| --- | --- |
| `compose.yaml` | Starts the app and a database with invented players. The database lives in memory, so each start has fresh dates and nothing stays behind. Collecting is off, so FPL is never contacted. Both ends stay on your computer |
| `demo/made-up-data.js` | 160 invented players in 20 invented clubs, one early list and six final lists. MongoDB runs it when it starts |
| `frontend/demo/demo.spec.ts` | Opens the demo in a real browser: picks, one player, the track record |

`docker compose run --rm tests` runs the Java tests inside a container. The tests start a MongoDB of their own, so the container gets control over Docker. Only do that with code you trust.

## Deleting old player data

- **`OldPlayerData`** (new) deletes match rows, snapshots, lists and predictions older than 2 years. A season's names go when the whole season is that old, because newer rows still need them. It is one class over several collections, so there is one place to read what gets deleted.
- **`RetentionJob`** now calls it, beside the 12 months for raw copies. The first deletion will be in August 2028 at the earliest.
- **`DataCleaner`** (new) does the deleting while collecting is switched off. Before, switching it off would also have stopped every deletion. Only one of `DataCleaner` and `DataCollector` exists at a time.
- **`RawCopyCleaner`** (new) removes newly banned fields from copies that are stored already. The review found that FPL also sends birth dates, a country code and the date a player joined the club. Nobody needs them, so `RawBodySanitiser` now removes them, and this cleans the older copies once. Each copy remembers which rules it was cleaned with.
- **What stays:** club results, which aren't about a person, and the list of players who objected, which must keep working.

## Backups

The snapshots can't be fetched again, so a broken disk would lose them for good.

| File | What it does and why |
| --- | --- |
| `ops/backup.sh` | Runs every night on the server: dump, encrypt, check the size, give it its final name, delete what is older than 14 days, report to Healthchecks.io. A broken backup never replaces a good one |
| `ops/restore.sh` | `practice` restores into a second database, counts the rows and deletes it again. `live` replaces the real one, and refuses while the app is running |
| `ops/test-backup.sh` | Tries both with a made-up database, also with a broken dump and a damaged database. GitHub Actions runs it |

**Why two keys?** `age` encrypts with a public key and decrypts with a private one. The server has only the public key. Somebody who breaks into the server can't open older backups that are stored elsewhere, and a copy on a laptop is useless without the private key.

**What about players who objected?** An old backup can still hold them. The restore keeps the current list, adds it to the restored one, and tells the app to clean everything again. The app does that when it starts, and the website hides these players from the first moment.

## Setting up the backups

1. **Make the keys on your laptop.** Install `age` (`winget install FiloSottile.age`), then run `age-keygen -o fplscout-key.txt`. Put the whole file into your password manager. The line `Public key: age1...` goes to the server. Check that the password manager has saved it, then delete the file from the laptop.
2. **On Healthchecks.io**, add a second check: period 1 day, grace time 3 hours. Copy its address.
3. **On the server:**

   ```bash
   apt install age
   install -m 755 backup.sh restore.sh /usr/local/bin/
   install -m 600 /dev/null /etc/fplscout-backup.conf
   vim /etc/fplscout-backup.conf
   ```

   The two scripts come from `ops/`. The settings file has two lines:

   ```text
   BACKUP_KEY=age1...
   BACKUP_ALERT_URL=https://hc-ping.com/...
   ```

4. **Try it once**, and then every night at 02:30 server time:

   ```bash
   backup.sh
   echo '30 2 * * * root /usr/local/bin/backup.sh >/dev/null' > /etc/cron.d/fplscout-backup
   ```

5. **Once a week, on the laptop:** `scp USER@SERVER:/var/backups/fplscout/newest.dump.age .`

## Restoring

1. On the laptop: `age -d -i fplscout-key.txt -o backup.dump newest.dump.age`, then `scp backup.dump USER@SERVER:`
2. On the server, to see that it works: `restore.sh backup.dump practice`
3. For real: run `backup.sh` first, if the database still answers, so that nothing gets lost. Then stop the app with `docker compose stop app`, run `restore.sh backup.dump live`, and start it with `docker compose up -d app`.
4. Delete `backup.dump` in both places, because it isn't encrypted.

On a new server, create the database and its user first, as in [the notes of milestone 1](milestone-1.md). A backup holds the data and not the users. Then add the codes of players who objected from your own note, in case the backup is older.

## Privacy papers

Four short pages in `docs/privacy`: [the record of processing](../privacy/record-of-processing.md), [legitimate interests](../privacy/legitimate-interests.md), [if a player objects](../privacy/player-objects.md) and [if data leaks](../privacy/data-leak.md). They also list what is still open before the site may go public.

## Tests

- **Java:** deleting goes on while collecting is off; old player data is deleted, newer data and the list of objections stay, exactly at the limit.
- **Copies with birth dates** are cleaned once.
- **A player who comes back with an old backup** is removed again.
- **Backup:** encrypted, unreadable for others, the same content after a restore, a player who objected later is still on the list.
- **GitHub Actions** has three new jobs: the demo from a clean copy, the Java tests with only Docker, and the backup.

## Questions an interviewer could ask

**How do you know that a backup works?** By restoring it. The test compares a checksum of the data before and after, and `practice` does it on the server with a real backup.

**Why not copy the database files?** Copying them while MongoDB is writing can give a broken copy. `mongodump` reads through the database.

**What if a write happens during the dump?** Then it may miss the newest rows. The jobs run between 09:00 and 23:00 UTC and before a deadline, so at 02:30 nothing is usually writing. The app repairs missing rows of the current season by itself.

**Why delete data that could improve the model later?** Snapshots say who was injured. Keeping that forever without a reason isn't allowed, and the model only looks at two seasons.
