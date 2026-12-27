#!/usr/bin/env bash
# Tries backup.sh and restore.sh with a made-up database in a container of its own.
set -euo pipefail
cd "$(dirname "$0")"

box=$(mktemp -d)
mongo=fplscout-backup-test
export BACKUP_CONTAINER=$mongo BACKUP_APP=$mongo-app BACKUP_DATABASE=fplscout
trap 'docker rm -f -v "$mongo" >/dev/null 2>&1 || true; rm -rf "$box"' EXIT

fail() { echo "FAILED: $1" >&2; exit 1; }
# A password with every character that quoting could break.
password="a'b\"c\$d\\e f:g%h"
docker run -d --name "$mongo" -e MONGO_INITDB_ROOT_USERNAME=root -e MONGO_INITDB_ROOT_PASSWORD="$password" mongo:7 >/dev/null
for _ in $(seq 60); do
  if docker exec "$mongo" bash -c 'mongosh --quiet --host "$(hostname -i)" --eval 1' >/dev/null 2>&1; then break; fi
  sleep 1
done
shell() { docker exec -e P="$password" "$mongo" bash -c 'mongosh --quiet -u root -p "$P" --authenticationDatabase admin fplscout --eval "$0"' "$1"; }

shell 'db.gameweek_snapshots.insertMany(Array.from({ length: 5000 }, (_, i) => ({ playerCode: i, status: "a", price: Math.random() })))
  db.gameweek_snapshots.createIndex({ playerCode: 1 }, { unique: true })
  db.suppressed_players.insertOne({ _id: 7, rawCopiesCleaned: true })' >/dev/null
content='JSON.stringify([db.runCommand({ dbHash: 1, collections: ["gameweek_snapshots"] }).md5, db.gameweek_snapshots.getIndexes().length])'
before=$(shell "$content")

age-keygen -o "$box/key.txt" 2>/dev/null
settings() { printf 'BACKUP_KEY=%s\nBACKUP_FOLDER=%s\nBACKUP_MIN_BYTES=%s\n' "$(age-keygen -y "$box/key.txt")" "$box/backups" "$1" >"$box/settings"; }
settings 10000
mkdir "$box/backups"
touch -d '15 days ago' "$box/backups/fplscout-2020-01-01.dump.age"
touch -d '12 days ago' "$box/backups/fplscout-2020-01-04.dump.age"
./backup.sh "$box/settings"

[[ ! -e $box/backups/fplscout-2020-01-01.dump.age ]] || fail "an old backup was kept"
[[ -e $box/backups/fplscout-2020-01-04.dump.age ]] || fail "a backup was deleted too early"
[[ $(head -c 21 "$box/backups/newest.dump.age") == age-encryption.org/v1 ]] || fail "the backup is not encrypted"
[[ $(stat -Lc %a "$box/backups/newest.dump.age") == 600 ]] || fail "others can read the backup"
age --decrypt --identity "$box/key.txt" --output "$box/backup.dump" "$box/backups/newest.dump.age"

# Bad backups must not look like good ones.
good=$(sha256sum <"$box/backups/newest.dump.age")
settings 999999999
if ./backup.sh "$box/settings" 2>/dev/null; then fail "a tiny backup was accepted"; fi
settings 10000
if BACKUP_CONTAINER=not-there ./backup.sh "$box/settings" 2>/dev/null; then fail "a failed dump was accepted"; fi
[[ $(sha256sum <"$box/backups/newest.dump.age") == "$good" && ! -e $box/backups/unfinished ]] || fail "a bad backup replaced a good one"

./restore.sh "$box/backup.dump" practice >"$box/practice"
grep -q '^gameweek_snapshots: 5000$' "$box/practice" || fail "the practice restore is incomplete"
[[ $(shell 'db.getMongo().getDBNames().join()') == admin,config,fplscout,local ]] || fail "a practice database was left behind"

head -c 50000 "$box/backup.dump" >"$box/half.dump"
if ./restore.sh "$box/half.dump" practice >/dev/null 2>&1; then fail "half a backup was accepted"; fi
[[ $(shell 'db.getMongo().getDBNames().join()') == admin,config,fplscout,local ]] || fail "a failed practice left a database behind"

# The disk is damaged, and one more player objected after the backup.
shell 'db.gameweek_snapshots.deleteMany({ playerCode: { $gt: 100 } }); db.suppressed_players.insertOne({ _id: 8, rawCopiesCleaned: true })' >/dev/null
./restore.sh "$box/backup.dump" live >/dev/null
[[ $(shell "$content") == "$before" ]] || fail "the restored data differs"
[[ $(shell 'JSON.stringify(db.suppressed_players.find().sort({ _id: 1 }).toArray())') == '[{"_id":7},{"_id":8}]' ]] || fail "the list of objections is wrong"

docker run -d --name "$BACKUP_APP" --entrypoint sleep mongo:7 60 >/dev/null
if ./restore.sh "$box/backup.dump" live 2>/dev/null; then docker rm -f "$BACKUP_APP" >/dev/null; fail "restored under a running app"; fi
docker rm -f "$BACKUP_APP" >/dev/null
echo "Backup and restore work"
