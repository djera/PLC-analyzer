package djera.control.dbstorage;

import djera.control.dbstorage.RecordingChunkCodec.Row;
import java.io.IOException;
import java.math.BigDecimal;
import java.sql.Array;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.Consumer;

/** Transactional chunks; fixed identity boundaries make replay independent of flush batch boundaries. */
final class RecordingChunkStore {
    // Identity boundaries are part of codec version 1; changing them requires migration.
    static final int SEQUENCES_PER_CHUNK = 2048;
    static final long CHUNK_NS = 10_000_000_000L;
    static final String RANGE = "int8range(start_ns,NULLIF(end_ns,9223372036854775807),'[]')";
    private static final Comparator<Row> IDENTITY = Comparator.comparingLong((Row row) -> row.sequence).thenComparingLong(row -> row.timestamp);

    static void create(Connection connection) throws SQLException {
        try (Statement sql = connection.createStatement()) {
            sql.executeUpdate("CREATE TABLE IF NOT EXISTS sample_chunks (producer_id BIGINT NOT NULL REFERENCES recording_producers(producer_id),sequence_bucket BIGINT NOT NULL,time_bucket BIGINT NOT NULL,start_ns BIGINT NOT NULL,end_ns BIGINT NOT NULL,sample_count INTEGER NOT NULL,signal_ids BIGINT[] NOT NULL,signal_counts INTEGER[] NOT NULL,codec_version SMALLINT NOT NULL,payload BYTEA NOT NULL,PRIMARY KEY(producer_id,sequence_bucket,time_bucket),CHECK(start_ns<=end_ns),CHECK(sample_count>0))");
            sql.executeUpdate("ALTER TABLE sample_chunks ALTER COLUMN payload SET STORAGE EXTERNAL");
        }
    }
    static void indexes(Connection connection) throws SQLException {
        try (Statement sql = connection.createStatement()) {
            sql.executeUpdate("CREATE INDEX IF NOT EXISTS sample_chunks_signals ON sample_chunks USING gin(signal_ids)");
            sql.executeUpdate("CREATE INDEX IF NOT EXISTS sample_chunks_time ON sample_chunks USING gist(" + RANGE + ")");
        }
    }
    static void insert(Connection connection, List<Row> incoming) throws SQLException {
        Map<Key, List<Row>> groups = new TreeMap<>();
        for (Row row : incoming) groups.computeIfAbsent(new Key(row), ignored -> new ArrayList<>()).add(row);
        // Serialize read/merge/write per producer, including writers in other analyzer processes.
        Set<Long> producers = new TreeSet<>();
        for (Key key : groups.keySet()) producers.add(key.producer);
        try (PreparedStatement lock = connection.prepareStatement("SELECT producer_id FROM recording_producers WHERE producer_id=? FOR UPDATE")) {
            for (long producer : producers) {
                lock.setLong(1, producer);
                try (ResultSet row = lock.executeQuery()) { if (!row.next()) throw new SQLException("Unknown recording producer"); }
            }
        }
        List<Row> added = new ArrayList<>();
        try (PreparedStatement load = connection.prepareStatement("SELECT codec_version,payload,sample_count FROM sample_chunks WHERE producer_id=? AND sequence_bucket=? AND time_bucket=?")) {
            for (Map.Entry<Key, List<Row>> group : groups.entrySet()) {
                Key key = group.getKey();
                TreeMap<Row, Row> rows = new TreeMap<>(IDENTITY);
                load.setLong(1, key.producer); load.setLong(2, key.sequence); load.setLong(3, key.time);
                try (ResultSet old = load.executeQuery()) {
                    if (old.next()) decode(old.getInt(1), old.getBytes(2), key.producer, old.getInt(3), row -> rows.put(row, row));
                }
                boolean changed = false;
                for (Row row : group.getValue()) if (rows.putIfAbsent(row, row) == null) { added.add(row); changed = true; }
                if (changed) save(connection, key, new ArrayList<>(rows.values()));
            }
        }
        if (!added.isEmpty()) statistics(connection, added);
    }
    /** Migration calls this only for an entire legacy identity block while holding the table lock. */
    static void migrate(Connection connection, List<Row> rows) throws SQLException {
        Map<Key, List<Row>> groups = new TreeMap<>();
        for (Row row : rows) groups.computeIfAbsent(new Key(row), ignored -> new ArrayList<>()).add(row);
        for (Map.Entry<Key, List<Row>> group : groups.entrySet()) save(connection, group.getKey(), group.getValue());
    }
    private static void save(Connection connection, Key key, List<Row> rows) throws SQLException {
        long start = Long.MAX_VALUE, end = Long.MIN_VALUE;
        Map<Long, Integer> signals = new TreeMap<>();
        for (Row row : rows) { signals.merge(row.signal, 1, Integer::sum); start = Math.min(start, row.timestamp); end = Math.max(end, row.timestamp); }
        byte[] payload;
        try { payload = RecordingChunkCodec.encode(rows); }
        catch (IOException failure) { throw new SQLException("Cannot encode recording chunk", failure); }
        Array ids = connection.createArrayOf("int8", signals.keySet().toArray(new Long[0]));
        Array counts = connection.createArrayOf("int4", signals.values().toArray(new Integer[0]));
        try (PreparedStatement write = connection.prepareStatement("INSERT INTO sample_chunks(producer_id,sequence_bucket,time_bucket,start_ns,end_ns,sample_count,signal_ids,signal_counts,codec_version,payload) VALUES(?,?,?,?,?,?,?,?,?,?) ON CONFLICT(producer_id,sequence_bucket,time_bucket) DO UPDATE SET start_ns=EXCLUDED.start_ns,end_ns=EXCLUDED.end_ns,sample_count=EXCLUDED.sample_count,signal_ids=EXCLUDED.signal_ids,signal_counts=EXCLUDED.signal_counts,codec_version=EXCLUDED.codec_version,payload=EXCLUDED.payload")) {
            write.setLong(1, key.producer); write.setLong(2, key.sequence); write.setLong(3, key.time);
            write.setLong(4, start); write.setLong(5, end); write.setInt(6, rows.size()); write.setArray(7, ids);
            write.setArray(8, counts); write.setInt(9, RecordingChunkCodec.VERSION); write.setBytes(10, payload); write.executeUpdate();
        } finally { ids.free(); counts.free(); }
    }
    static void decode(int version, byte[] payload, long producer, int expected, Consumer<Row> consumer) throws SQLException {
        if (version != RecordingChunkCodec.VERSION) throw new SQLException("Unsupported recording chunk codec: " + version);
        try {
            if (RecordingChunkCodec.decode(payload, producer, consumer) != expected) throw new SQLException("Recording chunk count mismatch");
        } catch (IOException | IllegalArgumentException failure) { throw new SQLException("Invalid recording chunk; raw data was not skipped", failure); }
    }
    /** Count fully enclosed chunks without decompressing data just to choose graph rollups. */
    static boolean exceedsLimit(Connection connection, long signal, long from, long to, int limit) throws SQLException {
        Array signals = connection.createArrayOf("int8", new Long[]{signal});
        String sql = "SELECT COALESCE(sum(n),0)>? FROM (SELECT signal_counts[array_position(signal_ids,?)] n FROM sample_chunks WHERE signal_ids @> ? AND "
            + RANGE + " && int8range(?,?,'[)') AND start_ns>=? AND end_ns<? LIMIT ?) enclosed";
        try (PreparedStatement query = connection.prepareStatement(sql)) {
            query.setQueryTimeout(5); query.setInt(1, limit); query.setLong(2, signal); query.setArray(3, signals);
            query.setLong(4, from); query.setLong(5, to); query.setLong(6, from); query.setLong(7, to); query.setInt(8, limit + 1);
            try (ResultSet row = query.executeQuery()) { row.next(); return row.getBoolean(1); }
        } finally { signals.free(); }
    }
    static List<Row> read(Connection connection, long signal, long from, long to, int limit) throws SQLException {
        List<Row> result = new ArrayList<>();
        Array signals = connection.createArrayOf("int8", new Long[]{signal});
        try (PreparedStatement query = connection.prepareStatement("SELECT producer_id,codec_version,payload,sample_count FROM sample_chunks WHERE signal_ids @> ? AND " + RANGE + " && int8range(?,?,'[)') ORDER BY start_ns,producer_id,sequence_bucket")) {
            query.setFetchSize(64); query.setQueryTimeout(5); query.setArray(1, signals); query.setLong(2, from); query.setLong(3, to);
            try (ResultSet rows = query.executeQuery()) {
                while (rows.next()) {
                    decode(rows.getInt(2), rows.getBytes(3), rows.getLong(1), rows.getInt(4), row -> {
                        if (row.signal == signal && row.timestamp >= from && row.timestamp < to && result.size() < limit) result.add(row);
                    });
                    // This limit is used only to detect whether a graph needs rollups (maxPoints + 1).
                    if (result.size() >= limit) break;
                }
            }
        } finally { signals.free(); }
        result.sort(RecordingChunkCodec.TIME_ORDER); return result;
    }
    static void scan(Connection connection, long signal, long from, long to, Consumer<Row> consumer) throws SQLException {
        Array signals = connection.createArrayOf("int8", new Long[]{signal});
        try (PreparedStatement query = connection.prepareStatement("SELECT producer_id,codec_version,payload,sample_count FROM sample_chunks WHERE signal_ids @> ? AND " + RANGE + " && int8range(?,?,'[)')")) {
            query.setFetchSize(64); query.setQueryTimeout(5); query.setArray(1, signals); query.setLong(2, from); query.setLong(3, to);
            try (ResultSet rows = query.executeQuery()) {
                while (rows.next()) decode(rows.getInt(2), rows.getBytes(3), rows.getLong(1), rows.getInt(4), row -> {
                    if (row.signal == signal && row.timestamp >= from && row.timestamp < to) consumer.accept(row);
                });
            }
        } finally { signals.free(); }
    }
    static Long firstTimestamp(Connection connection, long signal, long from) throws SQLException {
        final Long[] first = {null};
        Array signals = connection.createArrayOf("int8", new Long[]{signal});
        try (PreparedStatement query = connection.prepareStatement("SELECT producer_id,codec_version,payload,sample_count,start_ns FROM sample_chunks WHERE signal_ids @> ? AND " + RANGE + " && int8range(?,NULL,'[)') ORDER BY start_ns")) {
            query.setFetchSize(64); query.setQueryTimeout(5); query.setArray(1, signals); query.setLong(2, from);
            try (ResultSet rows = query.executeQuery()) {
                while (rows.next()) {
                    if (first[0] != null && rows.getLong(5) > first[0]) break;
                    decode(rows.getInt(2), rows.getBytes(3), rows.getLong(1), rows.getInt(4), row -> {
                        if (row.signal == signal && row.timestamp >= from && (first[0] == null || row.timestamp < first[0])) first[0] = row.timestamp;
                    });
                }
            }
        } finally { signals.free(); }
        return first[0];
    }
    static void recording(Connection connection, UUID recording, Consumer<Row> consumer) throws SQLException {
        try (PreparedStatement query = connection.prepareStatement("SELECT c.producer_id,c.codec_version,c.payload,c.sample_count FROM sample_chunks c JOIN recording_producers p USING(producer_id) WHERE p.recording_uuid=? ORDER BY c.start_ns,c.producer_id,c.sequence_bucket")) {
            query.setFetchSize(64); query.setObject(1, recording);
            try (ResultSet rows = query.executeQuery()) {
                while (rows.next()) decode(rows.getInt(2), rows.getBytes(3), rows.getLong(1), rows.getInt(4), consumer);
            }
        }
    }
    private static void statistics(Connection connection, List<Row> added) throws SQLException {
        Map<Long, Stats> signals = new TreeMap<>();
        Set<Dirty> dirty = new TreeSet<>();
        for (Row row : added) {
            Stats stats = signals.computeIfAbsent(row.signal, ignored -> new Stats()); stats.count++;
            BigDecimal number = row.numeric();
            if (number != null) {
                stats.min = stats.min == null ? number : stats.min.min(number);
                stats.max = stats.max == null ? number : stats.max.max(number);
            }
            dirty.add(new Dirty(row.signal, row.timestamp / RecordingRollups.MINUTE_NS * RecordingRollups.MINUTE_NS));
        }
        String sql = "WITH delta(signal_id,n,lo,hi) AS (VALUES " + String.join(",", Collections.nCopies(signals.size(), "(?::bigint,?::bigint,?::numeric,?::numeric)"))
            + "), ranges AS (UPDATE recording_signals r SET min_value=LEAST(r.min_value,d.lo),max_value=GREATEST(r.max_value,d.hi) FROM delta d WHERE r.signal_id=d.signal_id RETURNING r.signal_id), "
            + "counted AS (UPDATE recordings r SET sample_count=r.sample_count+c.n FROM (SELECT s.recording_uuid,sum(d.n) n FROM delta d JOIN recording_signals s USING(signal_id) GROUP BY s.recording_uuid) c WHERE r.recording_uuid=c.recording_uuid RETURNING r.recording_uuid) "
            + "INSERT INTO recording_rollup_dirty(signal_id,bucket_ns) VALUES " + String.join(",", Collections.nCopies(dirty.size(), "(?,?)"))
            + " ON CONFLICT(signal_id,bucket_ns) DO UPDATE SET revision=recording_rollup_dirty.revision+1";
        try (PreparedStatement write = connection.prepareStatement(sql)) {
            int parameter = 1;
            for (Map.Entry<Long, Stats> entry : signals.entrySet()) {
                write.setLong(parameter++, entry.getKey()); write.setLong(parameter++, entry.getValue().count);
                write.setBigDecimal(parameter++, entry.getValue().min); write.setBigDecimal(parameter++, entry.getValue().max);
            }
            for (Dirty entry : dirty) { write.setLong(parameter++, entry.signal); write.setLong(parameter++, entry.bucket); }
            write.executeUpdate();
        }
    }
    static final class Key implements Comparable<Key> {
        final long producer, sequence, time;
        Key(Row row) {
            producer = row.producer; sequence = Math.floorDiv(row.sequence, SEQUENCES_PER_CHUNK); time = Math.floorDiv(row.timestamp, CHUNK_NS);
        }
        @Override public int compareTo(Key other) {
            int compare = Long.compare(producer, other.producer);
            if (compare == 0) compare = Long.compare(sequence, other.sequence);
            return compare == 0 ? Long.compare(time, other.time) : compare;
        }
    }
    private static final class Stats { long count; BigDecimal min, max; }
    private static final class Dirty implements Comparable<Dirty> {
        final long signal, bucket;
        Dirty(long signal, long bucket) { this.signal = signal; this.bucket = bucket; }
        @Override public int compareTo(Dirty other) {
            int compare = Long.compare(signal, other.signal); return compare == 0 ? Long.compare(bucket, other.bucket) : compare;
        }
    }
}
