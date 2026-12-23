#!/usr/bin/env bash
# Template: deletes raw samples older than RETENTION_HOURS from an iba recordings
# database, keeping the recording_sample_buckets rollups intact.
#
# Connection settings are read from resources/application.properties. Copy it
# next to that file's repo checkout and schedule via cron, e.g.:
#   0 */6 * * * /path/to/cleanup_samples.sh >> /var/log/iba2-cleanup.log 2>&1
set -euo pipefail

RETENTION_HOURS=36
BATCH_SIZE=50000

PROPERTIES_FILE="${IBA2_PROPERTIES_FILE:-$(dirname "$0")/../resources/application.properties}"
prop() { grep -E "^$1=" "$PROPERTIES_FILE" | head -n1 | cut -d= -f2-; }

DB_SERVER=$(prop db-server)   # host[:port]
DB_HOST=${DB_SERVER%%:*}
DB_PORT=${DB_SERVER#*:}
[ "$DB_PORT" = "$DB_SERVER" ] && DB_PORT=5432
DB_USER=$(prop db-user)
DB_NAME=$(prop db-database)
export PGPASSWORD=$(prop db-password)

PSQL_OPTS=(-h "$DB_HOST" -p "$DB_PORT" -U "$DB_USER" -d "$DB_NAME" -X -q -t -A -v ON_ERROR_STOP=1)

exec 200>/var/lock/iba2-cleanup.lock
flock -n 200 || exit 0

# One-time (idempotent): samples has no index on timestamp_ns alone.
psql "${PSQL_OPTS[@]}" -c "CREATE INDEX CONCURRENTLY IF NOT EXISTS samples_timestamp_ns_idx ON samples (timestamp_ns);"

cutoff_ns=$(( $(date -u +%s) * 1000000000 - RETENTION_HOURS * 3600 * 1000000000 ))

while :; do
    deleted=$(psql "${PSQL_OPTS[@]}" -v cutoff="$cutoff_ns" -v batch="$BATCH_SIZE" <<'SQL'
WITH batch AS (
    SELECT ctid FROM samples WHERE timestamp_ns < :cutoff ORDER BY timestamp_ns LIMIT :batch
), del AS (
    DELETE FROM samples WHERE ctid IN (SELECT ctid FROM batch) RETURNING 1
)
SELECT count(*) FROM del;
SQL
)
    echo "$(date -u +%FT%TZ) deleted ${deleted} rows older than ${RETENTION_HOURS}h"
    [ "$deleted" -eq 0 ] && break
done
