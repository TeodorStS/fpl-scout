#!/usr/bin/env bash
# Puts a decrypted backup back.
#   ops/restore.sh backup.dump practice    into a second database, to see that a backup works
#   ops/restore.sh backup.dump live        replaces the live database. Stop the app first
set -euo pipefail

file=${1:?which file?}
mode=${2:?practice or live?}
container=${BACKUP_CONTAINER:-fplscout-mongo}
app=${BACKUP_APP:-fplscout-app}
database=${BACKUP_DATABASE:-fplscout}

case $mode in
  practice) target=${database}_practice ;;
  live) target=$database ;;
  *) echo "Say practice or live" >&2; exit 1 ;;
esac
if [[ $mode == live && $(docker inspect -f '{{.State.Running}}' "$app" 2>/dev/null) == true ]]; then
  echo "Stop the app first: docker compose stop app" >&2
  exit 1
fi

# shellcheck disable=SC2016
in_mongo() {
  docker exec -i -e DATABASE="$database" -e TARGET="$target" -e CODE="${CODE:-}" "$container" bash -c "$1"
}
# mongosh gets the password through its environment, and mongorestore through a file that is never on disk.
# shellcheck disable=SC2016
ask() {
  CODE=$1 in_mongo 'exec mongosh --quiet --nodb --eval "
    const e = process.env
    const connection = new Mongo(\"mongodb://\" + encodeURIComponent(e.MONGO_INITDB_ROOT_USERNAME) + \":\"
      + encodeURIComponent(e.MONGO_INITDB_ROOT_PASSWORD) + \"@localhost/?authSource=admin\")
    const target = connection.getDB(e.TARGET), kept = connection.getDB(e.TARGET + \"_kept\")
    $CODE"' </dev/null
}

if [[ $mode == practice ]]; then
  # Also when something fails halfway, so that no second copy of the data stays behind.
  trap 'ask "target.dropDatabase(); kept.dropDatabase()" >/dev/null' EXIT
fi

# Players who objected after this backup was made are only on the current list, so it is put aside first.
ask 'target.suppressed_players.find().forEach((player) => kept.suppressed_players.replaceOne({ _id: player._id }, player, { upsert: true }))' >/dev/null

# shellcheck disable=SC2016
in_mongo '
  mongorestore --quiet --stopOnError --drop --archive --gzip --authenticationDatabase admin \
    --username "$MONGO_INITDB_ROOT_USERNAME" \
    --config <(printf "password: '\''%s'\''\n" "${MONGO_INITDB_ROOT_PASSWORD//\'\''/\'\''\'\''}") \
    --nsInclude "$DATABASE.*" --nsFrom "$DATABASE.*" --nsTo "$TARGET.*"
' <"$file"

# The old raw copies are back too, so the app has to clean them again for every player on the list.
ask 'kept.suppressed_players.find().forEach((player) => target.suppressed_players.replaceOne({ _id: player._id }, player, { upsert: true }))
  target.suppressed_players.updateMany({}, { $unset: { rawCopiesCleaned: 1 } })
  kept.dropDatabase()
  target.getCollectionNames().sort().forEach((name) => print(name + ": " + target[name].countDocuments()))'

if [[ $mode == practice ]]; then
  echo "The backup works. The practice database is deleted now."
else
  echo "Restored. Start the app now: it removes the players on the suppressed list again."
fi
