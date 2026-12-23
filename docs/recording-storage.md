# Lossless raw recording chunks

The recording APIs, live monitoring and graph formats are unchanged. Raw samples
are retained losslessly in `sample_chunks`; the old one-row-per-sample `samples`
table is migrated and removed. Summaries are additional data, never replacements
for raw samples.

## Chunk identity and encoding

A chunk contains one producer's samples across any number of signals. Its fixed
identity is `(producer_id, sequence_bucket, time_bucket)`, covering at most 2048
sequence numbers and a 10-second timestamp interval. These boundaries are part of
format version 1 and must not change without migration. Normal writer batches
remain capped at 5000 samples, and the existing periodic flush makes partial chunks
available promptly without waiting ten seconds.

`recording_producers` stores each recording/producer UUID pair once. Each chunk has
its producer ID, sequence/time boundaries, actual timestamp bounds, sample count,
sorted signal IDs, per-signal counts, codec version and compressed BYTEA payload.
GIN signal and GiST time-range indexes locate overlapping chunks. Per-signal counts
allow large graph requests to select rollups without decompressing every sample.

The payload is a versioned delta stream of signal IDs, timestamps and sample
sequences, compressed using Java's zlib implementation with checksums. Integer
zero/one values have compact tags; other integers preserve the full NUMERIC(20,0)
range, REAL values preserve double bit patterns, and text uses length-prefixed UTF-8.
Nulls and all three original value columns are retained independently. Chunks are
bounded during encoding/decoding; corrupt or unsupported formats raise errors.

Merge/retry identity remains `(producer_id, sample_seq, timestamp_ns)` across all
signals. Producer row locks serialize concurrent chunk merges. Counters, numeric
ranges and rollup notifications change only for newly added samples, in the same
transaction as the payload. Samples leave the in-memory queue only after commit.
Commit acknowledgement failures can therefore be retried without duplication.

## Migration and deployment

Recording storage initialization uses an advisory lock and one transaction to
stream either the UUID-based or compact BIGINT row schema into chunks. The source
table stays locked, and is dropped only after every row has been encoded. Old BOOL
storage is converted as before. Counters and existing rollups remain valid.
Unexpected views/foreign keys block the drop and roll back the entire migration;
nothing is removed with CASCADE. Repeating startup is safe.

Stop older analyzer versions before upgrading. Allow maintenance time and extra
disk/WAL capacity for the new chunks alongside the source table. Migration uses
bounded Java memory and temporarily disables the normal socket timeout. Resume
recording after migration finishes. Plan migration duration from a copy of the
actual database; compression ratio depends on signal mix and timing.

## Verification

`RecordingChunkTest` without arguments checks the codec. With a disposable local
PostgreSQL port, empty database and `migration` or `bulk` mode, it tests migrations,
rollback, exact raw values, concurrent/replayed writes, readers, rollups, synthetic
data and sustained 8000-samples/second acquisition. The older `RecordingBulkTest`
and `RecordingCompactSchemaTest` entry points delegate to these checks. Tests use
the disposable `bulk_test` role and never read application.properties.
