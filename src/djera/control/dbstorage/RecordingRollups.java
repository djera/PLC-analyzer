package djera.control.dbstorage;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/** Durable, restartable summaries; all work runs outside the acquisition and raw writer threads. */
public final class RecordingRollups implements AutoCloseable {
    static final long MINUTE_NS = 60_000_000_000L;
    static final long QUARTER_NS = 15 * MINUTE_NS;
    private final PostgresDatabase database;
    private final BooleanSupplier ready;
    private final ScheduledExecutorService worker = Executors.newSingleThreadScheduledExecutor(task -> {
        Thread thread = new Thread(task, "Recording summaries");
        thread.setDaemon(true);
        return thread;
    });

    public RecordingRollups(PostgresDatabase database, BooleanSupplier ready) {
        this.database = database;
        this.ready = ready;
    }

    static void initialize(Connection connection) throws SQLException {
        try (Statement sql = connection.createStatement()) {
            sql.executeUpdate("CREATE TABLE IF NOT EXISTS recording_sample_buckets (signal_id BIGINT NOT NULL REFERENCES recording_signals(signal_id), resolution_ms BIGINT NOT NULL, bucket_ns BIGINT NOT NULL, sample_count BIGINT NOT NULL, numeric_count BIGINT NOT NULL, numeric_sum NUMERIC, points JSONB NOT NULL, PRIMARY KEY(signal_id, resolution_ms, bucket_ns))");
            sql.executeUpdate("CREATE TABLE IF NOT EXISTS recording_rollup_dirty (signal_id BIGINT NOT NULL REFERENCES recording_signals(signal_id), bucket_ns BIGINT NOT NULL, revision BIGINT NOT NULL DEFAULT 1, PRIMARY KEY(signal_id, bucket_ns))");
            sql.executeUpdate("CREATE TABLE IF NOT EXISTS recording_rollup_progress (signal_id BIGINT PRIMARY KEY REFERENCES recording_signals(signal_id), next_ns BIGINT NOT NULL DEFAULT 0, complete BOOLEAN NOT NULL DEFAULT false, visited_at TIMESTAMPTZ NOT NULL DEFAULT 'epoch')");
            // Catch up samples written by an older core while this worker was offline.
            sql.executeUpdate("UPDATE recording_rollup_progress SET complete=false,next_ns=GREATEST(0,next_ns-900000000000),visited_at='epoch' WHERE complete");
        }
    }

    public void start() {
        worker.scheduleWithFixedDelay(this::runOnce, 1, 1, TimeUnit.SECONDS);
    }

    private void runOnce() {
        if (!ready.getAsBoolean()) return;
        try (Connection connection = database.openConnection()) {
            connection.setAutoCommit(false);
            try (Statement sql = connection.createStatement()) {
                sql.execute("SET LOCAL statement_timeout='5s'");
                // Also serialize workers from multiple application instances.
                try (ResultSet lock = sql.executeQuery("SELECT pg_try_advisory_xact_lock(7248312901451)")) {
                    lock.next();
                    if (!lock.getBoolean(1)) { connection.rollback(); return; }
                }
                sql.executeUpdate("INSERT INTO recording_rollup_progress(signal_id) SELECT signal_id FROM recording_signals ON CONFLICT DO NOTHING");
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
                for (int i = 0; i < 32 && System.nanoTime() < deadline; i++) {
                    boolean backfill = backfill(connection);
                    boolean dirty = refreshDirty(connection);
                    // Release dirty-queue row locks promptly so raw inserts can proceed.
                    connection.commit();
                    if (!dirty && !backfill) break;
                    sql.execute("SET LOCAL statement_timeout='5s'");
                    try (ResultSet lock = sql.executeQuery("SELECT pg_try_advisory_xact_lock(7248312901451)")) {
                        lock.next();
                        if (!lock.getBoolean(1)) break;
                    }
                }
                connection.commit();
            } catch (SQLException | RuntimeException e) {
                connection.rollback();
                throw e;
            }
        } catch (SQLException | RuntimeException e) {
            System.err.println("Recording summaries delayed; work retained: " + e.getMessage());
        }
    }

    private boolean refreshDirty(Connection connection) throws SQLException {
        long signal, bucket, revision;
        try (Statement sql = connection.createStatement();
             ResultSet row = sql.executeQuery("SELECT signal_id, bucket_ns, revision FROM recording_rollup_dirty ORDER BY bucket_ns, signal_id LIMIT 1")) {
            if (!row.next()) return false;
            signal = row.getLong(1); bucket = row.getLong(2); revision = row.getLong(3);
        }
        save(connection, signal, 60_000, aggregateRaw(connection, signal, bucket, bucket + MINUTE_NS, MINUTE_NS));
        refreshQuarter(connection, signal, bucket / QUARTER_NS * QUARTER_NS);
        try (PreparedStatement sql = connection.prepareStatement("DELETE FROM recording_rollup_dirty WHERE signal_id=? AND bucket_ns=? AND revision=?")) {
            sql.setLong(1, signal); sql.setLong(2, bucket); sql.setLong(3, revision);
            sql.executeUpdate();
        }
        return true;
    }

    private boolean backfill(Connection connection) throws SQLException {
        long signal, next;
        try (Statement sql = connection.createStatement();
             ResultSet row = sql.executeQuery("SELECT signal_id, next_ns FROM recording_rollup_progress WHERE NOT complete ORDER BY visited_at, signal_id LIMIT 1")) {
            if (!row.next()) return false;
            signal = row.getLong(1); next = row.getLong(2);
        }
        Long first = null;
        // signal_id is globally unique; recording_uuid is supplied to use the existing raw time index.
        try (PreparedStatement sql = connection.prepareStatement("SELECT timestamp_ns FROM samples WHERE recording_uuid=(SELECT recording_uuid FROM recording_signals WHERE signal_id=?) AND signal_id=? AND timestamp_ns>=? ORDER BY timestamp_ns LIMIT 1")) {
            sql.setLong(1, signal); sql.setLong(2, signal); sql.setLong(3, next);
            try (ResultSet row = sql.executeQuery()) { if (row.next()) first = row.getLong(1); }
        }
        if (first != null) {
            long bucket = first / QUARTER_NS * QUARTER_NS;
            save(connection, signal, 60_000, aggregateRaw(connection, signal, bucket, bucket + QUARTER_NS, MINUTE_NS));
            refreshQuarter(connection, signal, bucket);
            next = bucket + QUARTER_NS;
        }
        try (PreparedStatement sql = connection.prepareStatement("UPDATE recording_rollup_progress SET next_ns=?, complete=?, visited_at=clock_timestamp() WHERE signal_id=?")) {
            sql.setLong(1, next); sql.setBoolean(2, first == null); sql.setLong(3, signal); sql.executeUpdate();
        }
        return true;
    }

    private void refreshQuarter(Connection connection, long signal, long start) throws SQLException {
        Summary summary = new Summary();
        try (PreparedStatement sql = connection.prepareStatement("SELECT sample_count, numeric_count, numeric_sum, points::text FROM recording_sample_buckets WHERE signal_id=? AND resolution_ms=60000 AND bucket_ns>=? AND bucket_ns<? ORDER BY bucket_ns")) {
            sql.setLong(1, signal); sql.setLong(2, start); sql.setLong(3, start + QUARTER_NS);
            try (ResultSet rows = sql.executeQuery()) {
                while (rows.next()) summary.merge(readSummary(rows, 1));
            }
        }
        Map<Long, Summary> result = new LinkedHashMap<>();
        if (summary.count > 0) result.put(start, summary);
        save(connection, signal, 900_000, result);
    }

    static Map<Long, Summary> aggregateRaw(Connection connection, long signal, long from, long to, long width) throws SQLException {
        String sql = "WITH source AS (SELECT (timestamp_ns / ?) * ? AS bucket_ns, timestamp_ns, producer_uuid, sample_seq, "
            + "COALESCE(integer_value, CASE WHEN real_value NOT IN ('NaN'::float8, 'Infinity'::float8, '-Infinity'::float8) THEN real_value::numeric END) AS numeric_value, "
            + "COALESCE(to_jsonb(integer_value), to_jsonb(real_value), to_jsonb(text_value), 'null'::jsonb) AS value "
            + "FROM samples WHERE recording_uuid=(SELECT recording_uuid FROM recording_signals WHERE signal_id=?) AND signal_id=? AND timestamp_ns>=? AND timestamp_ns<?), "
            + "ranked AS (SELECT *, row_number() OVER (PARTITION BY bucket_ns ORDER BY timestamp_ns, producer_uuid, sample_seq) AS first_row, "
            + "row_number() OVER (PARTITION BY bucket_ns ORDER BY timestamp_ns DESC, producer_uuid DESC, sample_seq DESC) AS last_row, "
            + "row_number() OVER (PARTITION BY bucket_ns ORDER BY numeric_value ASC NULLS LAST, timestamp_ns, producer_uuid, sample_seq) AS min_row, "
            + "row_number() OVER (PARTITION BY bucket_ns ORDER BY numeric_value DESC NULLS LAST, timestamp_ns, producer_uuid, sample_seq) AS max_row FROM source) "
            + "SELECT bucket_ns, count(*), count(numeric_value), sum(numeric_value), "
            + "jsonb_agg(jsonb_build_object('timestamp', timestamp_ns / 1000000, 'timestampNs', timestamp_ns::text, 'value', value, 'numeric', numeric_value) "
            + "ORDER BY timestamp_ns, producer_uuid, sample_seq) FILTER (WHERE first_row=1 OR last_row=1 OR (numeric_value IS NOT NULL AND (min_row=1 OR max_row=1)))::text "
            + "FROM ranked GROUP BY bucket_ns ORDER BY bucket_ns";
        Map<Long, Summary> result = new LinkedHashMap<>();
        try (PreparedStatement query = connection.prepareStatement(sql)) {
            query.setQueryTimeout(5);
            query.setLong(1, width); query.setLong(2, width);
            query.setLong(3, signal); query.setLong(4, signal); query.setLong(5, from); query.setLong(6, to);
            try (ResultSet rows = query.executeQuery()) {
                while (rows.next()) result.put(rows.getLong(1), readSummary(rows, 2));
            }
        }
        return result;
    }

    static Summary readSummary(ResultSet rows, int start) throws SQLException {
        Summary summary = new Summary();
        summary.count = rows.getLong(start);
        summary.numericCount = rows.getLong(start + 1);
        BigDecimal sum = rows.getBigDecimal(start + 2);
        summary.sum = sum == null ? BigDecimal.ZERO : sum;
        JsonArray points = new Gson().fromJson(rows.getString(start + 3), JsonArray.class);
        for (JsonElement point : points) summary.points.add(point.getAsJsonObject());
        return summary;
    }

    private static void save(Connection connection, long signal, long resolution, Map<Long, Summary> buckets) throws SQLException {
        try (PreparedStatement sql = connection.prepareStatement("INSERT INTO recording_sample_buckets(signal_id, resolution_ms, bucket_ns, sample_count, numeric_count, numeric_sum, points) VALUES(?,?,?,?,?,?,CAST(? AS jsonb)) ON CONFLICT(signal_id,resolution_ms,bucket_ns) DO UPDATE SET sample_count=EXCLUDED.sample_count,numeric_count=EXCLUDED.numeric_count,numeric_sum=EXCLUDED.numeric_sum,points=EXCLUDED.points")) {
            for (Map.Entry<Long, Summary> entry : buckets.entrySet()) {
                Summary summary = entry.getValue();
                sql.setLong(1, signal); sql.setLong(2, resolution); sql.setLong(3, entry.getKey());
                sql.setLong(4, summary.count); sql.setLong(5, summary.numericCount); sql.setBigDecimal(6, summary.sum);
                sql.setString(7, new Gson().toJson(summary.points)); sql.addBatch();
            }
            sql.executeBatch();
        }
    }

    static final class Summary {
        long count;
        long numericCount;
        BigDecimal sum = BigDecimal.ZERO;
        List<JsonObject> points = new ArrayList<>();

        void merge(Summary other) {
            count += other.count; numericCount += other.numericCount; sum = sum.add(other.sum);
            points.addAll(other.points);
            points.sort(Comparator.comparingLong(point -> point.get("timestampNs").getAsLong()));
            if (points.size() <= 2) return;
            JsonObject first = points.get(0), last = points.get(points.size() - 1), min = null, max = null;
            for (JsonObject point : points) {
                if (point.get("numeric").isJsonNull()) continue;
                BigDecimal value = point.get("numeric").getAsBigDecimal();
                if (min == null || value.compareTo(min.get("numeric").getAsBigDecimal()) < 0) min = point;
                if (max == null || value.compareTo(max.get("numeric").getAsBigDecimal()) > 0) max = point;
            }
            List<JsonObject> kept = new ArrayList<>();
            for (JsonObject point : new JsonObject[] {first, min, max, last}) {
                if (point != null && !kept.contains(point)) kept.add(point);
            }
            kept.sort(Comparator.comparingLong(point -> point.get("timestampNs").getAsLong()));
            points = kept;
        }
    }

    @Override public void close() {
        worker.shutdown();
        try {
            if (!worker.awaitTermination(10, TimeUnit.SECONDS)) worker.shutdownNow();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            worker.shutdownNow();
        }
    }
}
