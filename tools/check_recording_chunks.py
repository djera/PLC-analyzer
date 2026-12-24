#!/usr/bin/env python3
"""Read-only PostgreSQL recording audit. Python 3.6+ and psql; no third-party modules.

Connection settings use normal PGHOST/PGPORT/PGDATABASE/PGUSER/.pgpass settings,
or the matching command-line options. Passwords are never command-line arguments.
Default payload verification samples oldest, newest and random chunks in the same
repeatable-read snapshot as the counters. --all-chunks decodes every selected chunk.
"""
import argparse
import collections
import datetime
import json
import re
import subprocess
import sys
import uuid
import zlib

MAX_BYTES = 64 * 1024 * 1024
MAX_ROWS = 1000000
CHUNK_NS = 10000000000
SEQUENCES = 2048


def signed64(value):
    return (value + (1 << 63)) % (1 << 64) - (1 << 63)


def inspect_chunk(chunk):
    """Validate the actual Java codec, metadata and every raw identity in this chunk."""
    compressed = bytes.fromhex(chunk["payload"])
    inflater = zlib.decompressobj()
    data = inflater.decompress(compressed, MAX_BYTES + 1)
    if len(data) > MAX_BYTES or not inflater.eof or inflater.unused_data or inflater.unconsumed_tail:
        raise ValueError("Invalid/truncated zlib stream or decompression limit exceeded")
    position = [0]

    def take(count):
        start = position[0]
        if count < 0 or start + count > len(data):
            raise ValueError("Truncated chunk")
        position[0] += count
        return data[start:start + count]

    def variable():
        result = 0
        for shift in range(0, 64, 7):
            value = take(1)[0]
            if shift == 63 and value & 254:
                raise ValueError("Varint overflow")
            result |= (value & 127) << shift
            if not value & 128:
                return result
        raise ValueError("Invalid varint")

    def signed():
        value = variable()
        return (value >> 1) ^ -(value & 1)

    def blob():
        length = variable()
        if length > MAX_BYTES:
            raise ValueError("Value length exceeds limit")
        return take(length)

    if chunk["codec_version"] != 1 or take(4) != b"RCS1":
        raise ValueError("Unsupported codec version")
    count = variable()
    if not 0 < count <= MAX_ROWS or count != chunk["sample_count"]:
        raise ValueError("Payload/header sample counts disagree")
    signal = timestamp = sequence = 0
    counts = collections.Counter()
    identities = set()
    values = {}
    changed = set()
    first = None
    last = None
    for unused in range(count):
        next_signal = signed64(signal + signed())
        if next_signal != signal:
            timestamp = sequence = 0
        signal = next_signal
        timestamp = signed64(timestamp + signed())
        sequence = signed64(sequence + signed())
        flags = take(1)[0]
        kind = flags >> 3
        if flags & ~31 or not flags & 1 and kind:
            raise ValueError("Invalid value flags")
        integer = real = text = None
        if flags & 1:
            if kind == 1:
                integer = 0
            elif kind == 2:
                integer = 1
            elif kind == 3:
                encoded_integer = blob()
                if not encoded_integer:
                    raise ValueError("Empty integer representation")
                integer = int.from_bytes(encoded_integer, "big", signed=True)
            else:
                integer = signed()
        if flags & 2:
            # Compare floating bits rather than treating NaN as a changing value.
            real = take(8).hex()
        if flags & 4:
            text = blob().decode("utf-8")
        if sequence // SEQUENCES != chunk["sequence_bucket"] or timestamp // CHUNK_NS != chunk["time_bucket"]:
            raise ValueError("Sample identity lies outside the chunk's fixed boundaries")
        identity = (sequence, timestamp)
        if identity in identities:
            raise ValueError("Duplicate raw identity inside chunk")
        identities.add(identity)
        counts[signal] += 1
        first = timestamp if first is None else min(first, timestamp)
        last = timestamp if last is None else max(last, timestamp)
        value = (integer, real, text)
        if signal in values and values[signal] != value:
            changed.add(signal)
        values[signal] = value
    if position[0] != len(data):
        raise ValueError("Unexpected trailing decoded data")
    if first != chunk["start_ns"] or last != chunk["end_ns"]:
        raise ValueError("Decoded timestamp bounds disagree with metadata")
    if sorted(counts) != chunk["signal_ids"] or [counts[key] for key in sorted(counts)] != chunk["signal_counts"]:
        raise ValueError("Decoded per-signal counts disagree with metadata")
    return count, len(compressed), values, changed


def literal(value):
    return "'" + str(value).replace("'", "''") + "'"


def queries(args):
    if not re.fullmatch(r"[A-Za-z_][A-Za-z0-9_]*", args.schema):
        raise ValueError("Schema must be a simple PostgreSQL identifier")
    conditions = ["true"]
    if args.plc:
        conditions.append("session_ip=" + literal(args.plc))
    if args.recording:
        conditions.append("recording_uuid=" + literal(str(uuid.UUID(args.recording))) + "::uuid")
    selected = "SELECT * FROM recordings WHERE " + " AND ".join(conditions)
    schema = '"' + args.schema + '"'
    statements = [
        "BEGIN ISOLATION LEVEL REPEATABLE READ READ ONLY;",
        "SET LOCAL standard_conforming_strings=on;",
        "SET LOCAL statement_timeout='60s';",
        "SET LOCAL TIME ZONE 'UTC';",
        "SET LOCAL search_path=" + schema + ",pg_catalog;",
        """SELECT json_build_object('type','info','database',current_database(),
            'server_time',clock_timestamp(),'server_now_ns',floor(extract(epoch FROM clock_timestamp())*1000000000)::bigint,'chunk_table',current_schema()||'.sample_chunks',
            'table_bytes',pg_total_relation_size('sample_chunks'),
            'database_bytes',pg_database_size(current_database()));""",
        """WITH selected AS (%s), totals AS (
            SELECT p.recording_uuid,count(*) chunks,sum(c.sample_count) samples,
                   min(c.start_ns) first_ns,max(c.end_ns) last_ns,sum(octet_length(c.payload)) payload_bytes
            FROM sample_chunks c JOIN recording_producers p USING(producer_id)
            JOIN selected r ON r.recording_uuid=p.recording_uuid GROUP BY p.recording_uuid)
            SELECT json_build_object('type','recordings','rows',COALESCE(json_agg(row_to_json(result)),'[]'::json))
            FROM (SELECT r.recording_uuid,r.session_ip,r.recording,r.started_at_ns,r.stopped_at_ns,
                         r.sample_count recorded_count,COALESCE(t.samples,0) stored_count,
                         COALESCE(t.chunks,0) chunks,t.first_ns,t.last_ns,COALESCE(t.payload_bytes,0) payload_bytes
                  FROM selected r LEFT JOIN totals t USING(recording_uuid) ORDER BY r.started_at_ns DESC) result;""" % selected,
        """WITH selected AS (%s)
            SELECT json_build_object('type','hours','rows',COALESCE(json_agg(row_to_json(result)),'[]'::json))
            FROM (SELECT to_timestamp((c.time_bucket/360)*3600) hour_utc,sum(c.sample_count) samples,
                         min(c.start_ns) first_ns,max(c.end_ns) last_ns
                  FROM sample_chunks c JOIN recording_producers p USING(producer_id)
                  JOIN selected r ON r.recording_uuid=p.recording_uuid
                  WHERE c.time_bucket >= floor((extract(epoch FROM now())-%d*3600)/10)::bigint
                  GROUP BY c.time_bucket/360 ORDER BY c.time_bucket/360) result;""" % (selected, args.hours),
    ]
    base = """SELECT c.producer_id,c.sequence_bucket,c.time_bucket,c.start_ns
        FROM sample_chunks c JOIN recording_producers p USING(producer_id)
        JOIN selected r ON r.recording_uuid=p.recording_uuid"""
    if args.all_chunks:
        chosen = base
    else:
        third = args.sample_chunks // 3
        chosen = """WITH keys AS (%s)
            (SELECT * FROM keys ORDER BY start_ns,producer_id,sequence_bucket LIMIT %d)
            UNION (SELECT * FROM keys ORDER BY start_ns DESC,producer_id,sequence_bucket LIMIT %d)
            UNION (SELECT * FROM keys ORDER BY random() LIMIT %d)""" % (
                base, third, third, args.sample_chunks - third * 2)
    statements.append("""WITH selected AS (%s), chosen AS (%s)
        SELECT json_build_object('type','chunk','producer_id',c.producer_id,
            'sequence_bucket',c.sequence_bucket,'time_bucket',c.time_bucket,'start_ns',c.start_ns,
            'end_ns',c.end_ns,'sample_count',c.sample_count,'signal_ids',c.signal_ids,
            'signal_counts',c.signal_counts,'codec_version',c.codec_version,'payload',encode(c.payload,'hex'))
        FROM chosen k JOIN sample_chunks c USING(producer_id,sequence_bucket,time_bucket)
        ORDER BY c.producer_id,c.sequence_bucket,c.time_bucket;""" % (selected, chosen))
    statements.append("COMMIT;")
    return "\n".join(statements)


def utc(nanoseconds):
    if nanoseconds is None:
        return "-"
    return datetime.datetime.fromtimestamp(nanoseconds / 1000000000.0, datetime.timezone.utc).isoformat()


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--plc", help="Only recordings for this PLC IP")
    parser.add_argument("--recording", help="Only this recording UUID")
    parser.add_argument("--schema", default="public")
    parser.add_argument("--database")
    parser.add_argument("--host")
    parser.add_argument("--port", type=int)
    parser.add_argument("--user")
    parser.add_argument("--psql", default="psql")
    parser.add_argument("--hours", type=int, default=24)
    parser.add_argument("--sample-chunks", type=int, default=60)
    parser.add_argument("--all-chunks", action="store_true", help="Decode every selected chunk; can be expensive for a full day")
    args = parser.parse_args(argv)
    if not 1 <= args.hours <= 24 * 366 or not 1 <= args.sample_chunks <= 10000:
        parser.error("Use hours between 1 and 8784, sample-chunks between 1 and 10000")
    command = [args.psql, "-X", "-q", "-A", "-t", "-w", "-v", "ON_ERROR_STOP=1", "-v", "FETCH_COUNT=64"]
    for option in ("database", "host", "port", "user"):
        value = getattr(args, option)
        if value is not None:
            command.extend(["--" + ("dbname" if option == "database" else "username" if option == "user" else option), str(value)])
    process = subprocess.Popen(command, stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.PIPE, universal_newlines=True)
    process.stdin.write(queries(args))
    process.stdin.close()
    checked = samples = payload_bytes = errors = stored = server_now = 0
    observed_values = {}
    changed_signals = set()
    for line in process.stdout:
        if not line.strip():
            continue
        report = json.loads(line)
        if report["type"] == "info":
            server_now = report["server_now_ns"]
            print("Database: %s | table: %s | snapshot: %s" % (report["database"], report["chunk_table"], report["server_time"]))
            print("Whole chunk table + indexes + TOAST: %.3f GiB | whole database: %.3f GiB" % (
                report["table_bytes"] / 2**30, report["database_bytes"] / 2**30))
        elif report["type"] == "recordings":
            if not report["rows"]:
                errors += 1
                print("WARNING: No matching recordings.")
            for record in report["rows"]:
                count = int(record["stored_count"])
                stored += count
                elapsed = (record["last_ns"] - record["first_ns"]) / 1e9 if record["first_ns"] is not None else 0
                matches = int(record["recorded_count"]) == count
                errors += not matches
                if not count:
                    errors += 1
                print("\n%s PLC=%s DB recording flag=%s" % (record["recording_uuid"], record["session_ip"], record["recording"]))
                print("  Counter=%s | stored=%s | chunks=%s | %s" % (record["recorded_count"], count, record["chunks"], "MATCH" if matches else "MISMATCH"))
                print("  First=%s | last=%s" % (utc(record["first_ns"]), utc(record["last_ns"])))
                if record["last_ns"] is not None:
                    age = max(0, (server_now - record["last_ns"]) / 1e9)
                    print("  Latest sample age=%.1f seconds%s" % (age,
                        " | WARNING: DB recording flag is active but no recent samples" if record["recording"] and age > 30 else ""))
                else:
                    print("  WARNING: No samples have been persisted for this recording")
                print("  Average over captured span=%.1f samples/s | compressed payload=%.2f MiB (%.2f bytes/sample)" % (
                    count / elapsed if elapsed > 0 else 0, int(record["payload_bytes"]) / 2**20, int(record["payload_bytes"]) / count if count else 0))
        elif report["type"] == "hours":
            print("\nHourly samples across selected recordings (partial hours have lower rates):")
            for hour in report["rows"]:
                print("  %s | %s samples | %.1f samples/s averaged over the hour" % (
                    hour["hour_utc"], hour["samples"], int(hour["samples"]) / 3600.0))
        else:
            try:
                count, size, values, changes = inspect_chunk(report)
                checked += 1
                samples += count
                payload_bytes += size
                for signal, value in values.items():
                    # Scope signal IDs by this database; each belongs to one recording.
                    if signal in observed_values and observed_values[signal] != value:
                        changed_signals.add(signal)
                    observed_values[signal] = value
                changed_signals.update(changes)
            except Exception as failure:
                errors += 1
                print("ERROR chunk producer=%s sequence_bucket=%s time_bucket=%s: %s" % (
                    report["producer_id"], report["sequence_bucket"], report["time_bucket"], failure))
            if checked and checked % 1000 == 0:
                print("Checked %s chunks / %s decoded samples..." % (checked, samples), file=sys.stderr)
    stderr = process.stderr.read()
    status = process.wait()
    if stderr:
        print(stderr.rstrip(), file=sys.stderr)
    if status:
        return status
    if args.all_chunks and samples != stored:
        errors += 1
        print("ERROR decoded total %s differs from stored metadata total %s" % (samples, stored))
    print("\nPayload audit: %s chunks, %s actual decoded samples, %s errors" % (checked, samples, errors))
    print("Sampled signals: %s; values stayed constant in inspected samples: %s" % (
        len(observed_values), len(observed_values) - len(changed_signals)))
    print("At 8000 samples/s: 28,800,000 per full hour; 691,200,000 per full day.")
    if not args.all_chunks:
        print("Payload checks sampled oldest/newest/random chunks; this is not a full-day payload audit. Use --all-chunks for that.")
    print("This verifies persisted data, not whether the PLC was polled at the intended rate.")
    return 1 if errors else 0


if __name__ == "__main__":
    sys.exit(main())
