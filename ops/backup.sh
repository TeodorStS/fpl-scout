#!/usr/bin/env bash
# Makes one encrypted backup of the live database and deletes old ones. Runs every night on the server.
# The server knows only the public key, so nobody who breaks into it can open a backup.
#
# Settings come from /etc/fplscout-backup.conf, which only root can read:
#   BACKUP_KEY=age1...        the public key
#   BACKUP_ALERT_URL=https... a Healthchecks.io address, optional
set -euo pipefail
umask 077

settings=${1:-/etc/fplscout-backup.conf}
# shellcheck source=/dev/null
source "$settings"
: "${BACKUP_KEY:?is missing in $settings}"
folder=${BACKUP_FOLDER:-/var/backups/fplscout}
container=${BACKUP_CONTAINER:-fplscout-mongo}
database=${BACKUP_DATABASE:-fplscout}
keep_days=14

# The address is secret, so it goes in through the input and not as an argument, which other users could see.
report() {
  if [[ -n ${BACKUP_ALERT_URL:-} ]]; then
    printf 'url = "%s"\n' "$BACKUP_ALERT_URL$1" | curl -fsS -m 10 --retry 3 -o /dev/null --config - || echo "The alert service did not answer" >&2
  fi
}

mkdir -p "$folder"
unfinished="$folder/unfinished"
finish() {
  local result=$?
  rm -f "$unfinished"
  if ((result != 0)); then report /fail; fi
}
trap finish EXIT

# The password stays inside the container and out of the list of processes.
# shellcheck disable=SC2016
docker exec -e DATABASE="$database" "$container" bash -c '
  mongodump --quiet --db "$DATABASE" --archive --gzip --authenticationDatabase admin \
    --username "$MONGO_INITDB_ROOT_USERNAME" \
    --config <(printf "password: '\''%s'\''\n" "${MONGO_INITDB_ROOT_PASSWORD//\'\''/\'\''\'\''}")
' | age --encrypt --recipient "$BACKUP_KEY" --output "$unfinished"

# An empty database would still give a small file. A real one is never this small.
if (($(stat -c %s "$unfinished") < ${BACKUP_MIN_BYTES:-100000})); then
  echo "The backup is too small to be real" >&2
  exit 1
fi

# Only a finished backup gets a name, so a broken one never replaces a good one.
file="$folder/fplscout-$(date -u +%Y-%m-%d).dump.age"
mv "$unfinished" "$file"
ln -sfn "$(basename "$file")" "$folder/newest.dump.age"
find "$folder" -name 'fplscout-*.dump.age' -mtime +$((keep_days - 1)) -delete
report ""
echo "Saved $file"
