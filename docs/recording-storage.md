# Compact raw recording storage

Raw `samples` contains seven columns: `signal_id`, `timestamp_ns`, `producer_id`,
`sample_seq`, `integer_value`, `real_value`, and `text_value`. `producer_id` is a
BIGINT foreign key. `signal_id` identifies a recording through `recording_signals`.
Value storage and the recording API response formats are unchanged.

`recording_producers` stores each `(recording_uuid, producer_uuid)` pair once and
assigns its BIGINT `producer_id`. Keeping the recording in this lookup preserves
legacy identities even when a producer UUID and sequence occur in two recordings.
The raw primary key is `(producer_id, sample_seq, timestamp_ns)`, preserving the
full legacy retry identity. The read index is `(signal_id, timestamp_ns)`.

The writer resolves signal and producer IDs in bulk and caches committed IDs with
bounded caches. Raw inserts, recording counters, ranges and dirty rollup buckets
commit together. Retries affect counts and rollups only for newly inserted rows.

## Automatic migration

Recording storage initialization serializes migration using a PostgreSQL advisory
lock. A legacy `samples` table is locked, copied into a compact replacement, and
swapped within one transaction. Old BOOL storage is converted to integer values.
The old table is dropped only after a successful copy; schema changes roll back
on failure. Unexpected dependent views or foreign keys block the swap rather than
being deleted. Repeating initialization on the compact schema is safe.

The table rewrite physically removes old UUID storage and rebuilds smaller
indexes. Plan maintenance time and extra free disk space for the replacement and
WAL. Existing samples remain locked during the migration. Stop older analyzer
versions before upgrading; their raw SQL uses the legacy columns. The ordinary
connection socket timeout is temporarily disabled during the migration and restored
afterward. Resume recording after startup migration completes.

## Disposable PostgreSQL tests

`tools/RecordingCompactSchemaTest.java <port> <empty-database>` tests legacy data
migration, exact values, old BOOL conversion, retry identity, atomic rollback,
readers, rollups and synthetic generation. `tools/RecordingBulkTest.java <port>
<empty-database>` tests fresh-schema bulk insertion, retries and sustained
8,000-samples/second acquisition. Both use a disposable localhost PostgreSQL
instance with the `bulk_test` role and never read application.properties.
