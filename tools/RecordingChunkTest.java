package djera.control.dbstorage;

import djera.control.dbstorage.RecordingChunkCodec.Row;
import djera.analyzer.models.DBValue;
import djera.session.manager.RecordingSession;
import djera.session.manager.RecordingSession.Sample;
import djera.session.manager.Session;
import djera.session.manager.SessionManager;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/** Disposable PostgreSQL integration/throughput checks and a standalone lossless codec check. */
public final class RecordingChunkTest {
    private static void check(boolean value, String message) { if (!value) throw new AssertionError(message); }
    private static void sql(Connection connection, String sql) throws SQLException {
        try (Statement query = connection.createStatement()) { query.execute(sql); }
    }
    private static long scalar(Connection connection, String sql) throws SQLException {
        try (Statement query = connection.createStatement(); ResultSet row = query.executeQuery(sql)) { row.next(); return row.getLong(1); }
    }
    private static Object invoke(String name, RecordingWriter writer, Connection connection, Object... extra) throws Exception {
        Method method = extra.length == 0 ? RecordingWriter.class.getDeclaredMethod(name, Connection.class)
            : RecordingWriter.class.getDeclaredMethod(name, Connection.class, String.class, RecordingSession.class);
        method.setAccessible(true);
        try { return extra.length == 0 ? method.invoke(writer, connection) : method.invoke(writer, connection, extra[0], extra[1]); }
        catch (InvocationTargetException failure) { throw (Exception)failure.getCause(); }
    }
    private static void batch(RecordingWriter writer, Connection connection, RecordingSession recording) throws Exception {
        invoke("writeBatch", writer, connection, "test-plc", recording);
    }
    private static DBValue signal(int id, DBValue.DBValueType type, String value) {
        DBValue result = new DBValue(); result.name = "s" + id; result.memAddress = "s" + id; result.type = type;
        result.actualValue = value; result.lastUpdateTime = System.currentTimeMillis(); return result;
    }
    private static void fill(RecordingSession recording, List<DBValue> values, int count) {
        for (int i = 0; i < count; i++) {
            DBValue signal = values.get(i % values.size()); signal.lastUpdateTime = System.currentTimeMillis();
            recording.bufferSample("test-plc", signal);
        }
    }
    private static List<Row> all(Connection connection) throws SQLException {
        List<Row> result = new ArrayList<>();
        try (Statement query = connection.createStatement(); ResultSet rows = query.executeQuery("SELECT producer_id,codec_version,payload,sample_count FROM sample_chunks")) {
            while (rows.next()) RecordingChunkStore.decode(rows.getInt(2), rows.getBytes(3), rows.getLong(1), rows.getInt(4), result::add);
        }
        return result;
    }
    private static String identity(Row row) {
        return row.signal + "/" + row.timestamp + "/" + row.producer + "/" + row.sequence + "/"
            + row.integer + "/" + (row.real == null ? null : Long.toHexString(Double.doubleToRawLongBits(row.real))) + "/" + row.text;
    }
    private static void codec() throws Exception {
        List<Row> values = new ArrayList<>();
        Random random = new Random(91);
        for (int i = 0; i < 10_000; i++) values.add(new Row(1 + i % 127, 1_700_000_000_000_000_000L + i * 10_000_000L, 7, i,
            i % 4 == 0 ? new BigDecimal("99999999999999999999") : i % 4 == 1 ? BigDecimal.valueOf(random.nextLong()) : null,
            i % 4 == 2 ? Double.longBitsToDouble(random.nextLong()) : null, i % 4 == 3 ? "unicode-ž\n'\\\t" + i : null));
        values.add(new Row(1, Long.MIN_VALUE, 7, Long.MAX_VALUE, BigDecimal.ZERO, -0.0, ""));
        values.add(new Row(1, Long.MAX_VALUE, 7, Long.MIN_VALUE, BigDecimal.ONE, Double.POSITIVE_INFINITY, null));
        values.add(new Row(1, 0, 7, 0, new BigDecimal("-99999999999999999999"), Double.NEGATIVE_INFINITY, "both"));
        values.add(new Row(1, 1, 7, 1, null, null, null));
        byte[] encoded = RecordingChunkCodec.encode(values);
        List<Row> decoded = new ArrayList<>(); RecordingChunkCodec.decode(encoded, 7, decoded::add);
        List<String> expected = new ArrayList<>(), actual = new ArrayList<>();
        for (Row row : values) expected.add(identity(row)); for (Row row : decoded) actual.add(identity(row));
        expected.sort(String::compareTo); actual.sort(String::compareTo);
        check(expected.equals(actual), "Codec preserves every typed column, identity, bit pattern and extreme timestamp exactly");
        encoded[encoded.length / 2] ^= 32;
        try { RecordingChunkCodec.decode(encoded, 7, ignored -> {}); throw new AssertionError("Corruption accepted"); } catch (IOException expectedFailure) { }
        encoded = RecordingChunkCodec.encode(values);
        try { RecordingChunkCodec.decode(Arrays.copyOf(encoded, encoded.length - 2), 7, ignored -> {}); throw new AssertionError("Truncation accepted"); } catch (IOException expectedFailure) { }
        try { RecordingChunkStore.decode(99, encoded, 7, values.size(), ignored -> {}); throw new AssertionError("Unknown version accepted"); } catch (SQLException expectedFailure) { }
        System.out.println("PASS: lossless codec, all numeric ranges, Unicode/nulls, floating bits, clock jumps, checksum/truncation and version rejection");
    }
    private static void basic(PostgresDatabase database) throws Exception {
        try (Connection connection = database.openConnection(); RecordingWriter writer = new RecordingWriter(database, new SessionManager(null))) {
            invoke("initialize", writer, connection);
            List<DBValue> values = Arrays.asList(signal(0, DBValue.DBValueType.BOOL, "true"), signal(1, DBValue.DBValueType.DINT, "-42"),
                signal(2, DBValue.DBValueType.REAL, "1.25"), signal(3, DBValue.DBValueType.STRING, "line\nquote'\tunicode-ž"),
                signal(4, DBValue.DBValueType.ULINT, "18446744073709551615"), signal(5, DBValue.DBValueType.LREAL, "NaN"));
            RecordingSession recording = new RecordingSession(); recording.updateObservedSignals(new ArrayList<>(values)); recording.start();
            fill(recording, values, 12_000); List<Sample> retried = recording.peekBufferedSamples(5_000);
            while (recording.getBufferedSampleCount() > 0) batch(writer, connection, recording);
            List<Row> rows = all(connection);
            check(rows.size() == 12_000 && scalar(connection, "SELECT sum(sample_count) FROM recordings") == 12_000, "All samples and counters persist");
            check(rows.stream().filter(row -> values.get(3).actualValue.equals(row.text)).count() == 2_000, "Text bytes preserved");
            check(rows.stream().filter(row -> new BigDecimal("18446744073709551615").equals(row.integer)).count() == 2_000, "Unsigned 64-bit values preserved");
            check(rows.stream().filter(row -> row.real != null && Double.isNaN(row.real)).count() == 2_000, "Nonfinite REAL values preserved");
            check(scalar(connection, "SELECT count(*) FROM recording_signals WHERE min_value IS NULL AND max_value IS NULL") == 2, "Text/nonfinite values do not corrupt ranges");
            long dirty = scalar(connection, "SELECT sum(revision) FROM recording_rollup_dirty");
            Field field = RecordingSession.class.getDeclaredField("sampleBuffer"); field.setAccessible(true);
            @SuppressWarnings("unchecked") ArrayDeque<Sample> buffer = (ArrayDeque<Sample>)field.get(recording); buffer.addAll(retried);
            batch(writer, connection, recording);
            check(scalar(connection, "SELECT sum(sample_count) FROM sample_chunks") == 12_000 && scalar(connection, "SELECT sum(sample_count) FROM recordings") == 12_000, "Replay deduplicates across partial chunk and batch boundaries");
            check(scalar(connection, "SELECT sum(revision) FROM recording_rollup_dirty") == dirty, "Duplicate retry adds no rollup work");
            fill(recording, values, 5_000); AtomicInteger writes = new AtomicInteger();
            Connection failed = (Connection)Proxy.newProxyInstance(RecordingChunkTest.class.getClassLoader(), new Class<?>[]{Connection.class}, (proxy, method, args) -> {
                try {
                    if (method.getName().equals("prepareStatement") && ((String)args[0]).startsWith("INSERT INTO sample_chunks")) {
                        PreparedStatement statement = (PreparedStatement)method.invoke(connection, args);
                        return Proxy.newProxyInstance(RecordingChunkTest.class.getClassLoader(), new Class<?>[]{PreparedStatement.class}, (p, operation, parameters) -> {
                            try {
                                if (operation.getName().equals("executeUpdate") && writes.incrementAndGet() == 2) sql(connection, "SELECT 1/0");
                                return operation.invoke(statement, parameters);
                            } catch (InvocationTargetException failure) { throw failure.getCause(); }
                        });
                    }
                    return method.invoke(connection, args);
                } catch (InvocationTargetException failure) { throw failure.getCause(); }
            });
            try { batch(writer, failed, recording); throw new AssertionError("Expected rollback"); } catch (SQLException expectedFailure) { }
            check(recording.getBufferedSampleCount() == 5_000 && scalar(connection, "SELECT sum(sample_count) FROM sample_chunks") == 12_000, "Partial chunk writes roll back without acknowledging samples");
            batch(writer, connection, recording);
            fill(recording, values, 120); AtomicBoolean uncertain = new AtomicBoolean(true);
            Connection ambiguous = (Connection)Proxy.newProxyInstance(RecordingChunkTest.class.getClassLoader(), new Class<?>[]{Connection.class}, (proxy, method, args) -> {
                try {
                    Object result = method.invoke(connection, args);
                    if (method.getName().equals("commit") && uncertain.getAndSet(false)) throw new SQLException("Simulated lost commit acknowledgement", "08006");
                    return result;
                } catch (InvocationTargetException failure) { throw failure.getCause(); }
            });
            try { batch(writer, ambiguous, recording); throw new AssertionError("Expected uncertain commit"); } catch (SQLException expectedFailure) { }
            check(recording.getBufferedSampleCount() == 120, "Uncertain commit retains retry buffer"); batch(writer, connection, recording);
            check(scalar(connection, "SELECT sum(sample_count) FROM recordings") == 17_120, "Uncertain retry counts only new samples");
            long signal = scalar(connection, "SELECT min(signal_id) FROM recording_signals");
            long producer = scalar(connection, "SELECT min(producer_id) FROM recording_producers");
            List<Row> concurrent = new ArrayList<>();
            for (int i = 0; i < 1_000; i++) concurrent.add(new Row(signal, 1_700_000_000_000_000_000L + i * 10_000_000L, producer, 1_000_000 + i, BigDecimal.valueOf(i), null, null));
            List<CompletableFuture<Void>> workers = new ArrayList<>();
            for (int i = 0; i < 2; i++) workers.add(CompletableFuture.runAsync(() -> {
                try (Connection other = database.openConnection()) { other.setAutoCommit(false); RecordingChunkStore.insert(other, concurrent); other.commit(); }
                catch (SQLException failure) { throw new RuntimeException(failure); }
            }));
            for (CompletableFuture<Void> worker : workers) worker.get(20, TimeUnit.SECONDS);
            check(scalar(connection, "SELECT sum(sample_count) FROM recordings") == 18_120, "Concurrent duplicate writers serialize and deduplicate");
            Map<String, Object> raw = writer.getSignalData(recording.recordingId, "s0", 1_700_000_000_000L, 1_700_000_000_050L, 100);
            check(((List<?>)raw.get("points")).size() == 5, "Raw API reads exact chunk samples");
            Map<String, Object> graph = writer.getSignalData(recording.recordingId, "s0", 1_700_000_000_000L, 1_700_000_010_000L, 100);
            check(((List<?>)graph.get("points")).size() <= 100 && ((Number)graph.get("sampleCount")).longValue() == 1000, "Graph rollups retain count and point budget");
            check(writer.getSignalList(recording.recordingId).size() == 6, "Full raw export retains signal grouping");
            try (RecordingRollups worker = new RecordingRollups(database, () -> true)) {
                Method refresh = RecordingRollups.class.getDeclaredMethod("runOnce"); refresh.setAccessible(true);
                for (int attempt = 0; attempt < 4; attempt++) refresh.invoke(worker);
            }
            long aligned = 1_700_000_000_000L / 900_000 * 900_000;
            Map<String, Object> stored = writer.getSignalData(recording.recordingId, "s0", aligned, aligned + 3_600_000, 16);
            check(Boolean.FALSE.equals(stored.get("pending")) && ((Number)stored.get("sampleCount")).longValue() == 1000,
                "Stored minute/quarter rollups remain readable after chunk backfill");
            check(((List<?>)stored.get("points")).size() <= 16, "Persisted rollup API respects point budget");

            recording.stop(); recording.start(); fill(recording, values, 60); recording.stop(); batch(writer, connection, recording);
            check(scalar(connection, "SELECT count(*) FROM recordings WHERE recording=false") == 2, "Start/stop boundaries preserved");
            System.out.println("PASS: chunk transactions, replay boundaries, rollback, ambiguous commit, concurrent duplicates, API raw/graph/export and recording boundaries");
        }
    }
    private static List<String> legacySnapshot(Connection connection) throws SQLException {
        List<String> result = new ArrayList<>();
        try (Statement query = connection.createStatement(); ResultSet rows = query.executeQuery("SELECT recording_uuid,producer_uuid,signal_id,timestamp_ns,sample_seq,COALESCE(integer_value,CASE WHEN bool_value THEN 1 WHEN NOT bool_value THEN 0 END),real_value,text_value FROM samples")) {
            while (rows.next()) result.add(rows.getString(1) + "/" + rows.getString(2) + "/" + rows.getLong(3) + "/" + rows.getLong(4) + "/" + rows.getLong(5) + "/" + rows.getBigDecimal(6) + "/" + rows.getObject(7) + "/" + rows.getString(8));
        }
        result.sort(String::compareTo); return result;
    }
    private static List<String> chunkSnapshot(Connection connection) throws SQLException {
        Map<Long, String> producers = new HashMap<>();
        try (Statement query = connection.createStatement(); ResultSet rows = query.executeQuery("SELECT producer_id,recording_uuid,producer_uuid FROM recording_producers")) {
            while (rows.next()) producers.put(rows.getLong(1), rows.getString(2) + "/" + rows.getString(3));
        }
        List<String> result = new ArrayList<>();
        for (Row row : all(connection)) result.add(producers.get(row.producer) + "/" + row.signal + "/" + row.timestamp + "/" + row.sequence + "/" + row.integer + "/" + row.real + "/" + row.text);
        result.sort(String::compareTo); return result;
    }
    private static void legacy(Connection connection) throws Exception {
        Method fixture = RecordingCompactSchemaTest.class.getDeclaredMethod("legacy", Connection.class); fixture.setAccessible(true);
        fixture.invoke(null, connection);
    }
    private static void migration(PostgresDatabase database) throws Exception {
        try (Connection connection = database.openConnection(); RecordingWriter writer = new RecordingWriter(database, new SessionManager(null))) {
            legacy(connection); List<String> original = legacySnapshot(connection);
            long oldBytes = scalar(connection, "SELECT pg_total_relation_size('samples')");
            invoke("initialize", writer, connection);
            check(original.equals(chunkSnapshot(connection)), "Legacy UUID samples are migrated losslessly");
            check(scalar(connection, "SELECT count(*) FROM pg_class WHERE oid=to_regclass('samples')") == 0, "Legacy heap and indexes released");
            invoke("initialize", writer, connection); check(original.equals(chunkSnapshot(connection)), "Restart/migration is idempotent");
            long compressedBytes = scalar(connection, "SELECT pg_total_relation_size('sample_chunks')");
            check(compressedBytes < oldBytes / 2, "Chunks reduce total table/index storage substantially");
            sql(connection, "CREATE SCHEMA compact_test"); sql(connection, "SET search_path=compact_test");
            legacy(connection); original = legacySnapshot(connection);
            sql(connection, "CREATE TABLE recording_producers(producer_id BIGSERIAL PRIMARY KEY,recording_uuid UUID REFERENCES recordings(recording_uuid),producer_uuid UUID,UNIQUE(recording_uuid,producer_uuid))");
            sql(connection, "INSERT INTO recording_producers(recording_uuid,producer_uuid) SELECT DISTINCT recording_uuid,producer_uuid FROM samples");
            sql(connection, "CREATE TABLE compact_rows AS SELECT s.signal_id,s.timestamp_ns,p.producer_id,s.sample_seq,COALESCE(s.integer_value,CASE WHEN s.bool_value THEN 1 WHEN NOT s.bool_value THEN 0 END) integer_value,s.real_value,s.text_value FROM samples s JOIN recording_producers p USING(recording_uuid,producer_uuid)");
            sql(connection, "DROP TABLE samples"); sql(connection, "ALTER TABLE compact_rows RENAME TO samples");
            RecordingSampleSchema.initialize(connection); check(original.equals(chunkSnapshot(connection)), "Compact BIGINT row schema is migrated losslessly");
            sql(connection, "CREATE SCHEMA rollback_test"); sql(connection, "SET search_path=rollback_test");
            legacy(connection); original = legacySnapshot(connection); sql(connection, "CREATE VIEW dependent_view AS SELECT recording_uuid FROM samples");
            try { RecordingSampleSchema.initialize(connection); throw new AssertionError("Expected migration dependency failure"); } catch (SQLException expectedFailure) { }
            check(original.equals(legacySnapshot(connection)) && scalar(connection, "SELECT count(*) FROM pg_class WHERE oid=to_regclass('sample_chunks')") == 0, "Late migration failure restores the original schema and every sample");
            sql(connection, "DROP VIEW dependent_view"); RecordingSampleSchema.initialize(connection); check(original.equals(chunkSnapshot(connection)), "Failed migration retries safely");
            sql(connection, "SET search_path=public");
            UUID synthetic = writer.createBooleanTestRecording();
            final long[] generated = {0}; RecordingChunkStore.recording(connection, synthetic, row -> generated[0]++);
            check(generated[0] == 1_000_000 && scalar(connection, "SELECT sample_count FROM recordings WHERE recording_uuid='" + synthetic + "'") == 1_000_000, "Synthetic generator keeps every sample and exact counts");
            System.out.printf("PASS: UUID and compact-row migrations, exact values/BOOL conversion, restart, atomic rollback, synthetic million samples; fixture bytes %d -> %d%n", oldBytes, compressedBytes);
        }
    }
    private static void throughput(PostgresDatabase database) throws Exception {
        SessionManager manager = new SessionManager(null); Session session = new Session(); session.ip = "test-plc"; manager.restoreSession(session);
        ArrayList<DBValue> signals = new ArrayList<>();
        for (int i = 0; i < 8_000; i++) signals.add(signal(100 + i, DBValue.DBValueType.DINT, Integer.toString(i)));
        RecordingSession recording = session.recordingSession; recording.updateObservedSignals(signals); recording.start();
        try (RecordingWriter writer = new RecordingWriter(database, manager); Connection connection = database.openConnection()) {
            invoke("initialize", writer, connection);
            long before = scalar(connection, "SELECT pg_total_relation_size('sample_chunks')");
            fill(recording, signals, 80_000); long start = System.nanoTime();
            while (recording.getBufferedSampleCount() > 0) batch(writer, connection, recording);
            double elapsed = (System.nanoTime() - start) / 1e9;
            long bytes = scalar(connection, "SELECT pg_total_relation_size('sample_chunks')") - before;
            System.out.printf("BULK: 80000 samples / %.3fs = %.0f samples/s; chunk table+indexes %.2f bytes/sample%n", elapsed, 80_000 / elapsed, bytes / 80_000.0);
            check(80_000 / elapsed >= 8000, "Bulk throughput reaches 8000/s");
            writer.start(); int produced = 0, peak = 0; start = System.nanoTime();
            for (int tick = 0; tick < 1_200; tick++) {
                for (int j = 0; j < 80; j++) {
                    DBValue signal = signals.get(produced++ % signals.size()); signal.lastUpdateTime = System.currentTimeMillis(); recording.bufferSample(session.ip, signal);
                }
                peak = Math.max(peak, recording.getBufferedSampleCount());
                long wait = start + TimeUnit.MILLISECONDS.toNanos((tick + 1) * 10L) - System.nanoTime();
                if (wait > 0) TimeUnit.NANOSECONDS.sleep(wait);
            }
            check(recording.recording, "Sustained recording stays active"); recording.stop();
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
            while (recording.getBufferedSampleCount() > 0 && System.nanoTime() < deadline) Thread.sleep(25);
            check(recording.getBufferedSampleCount() == 0, "All samples flush without another PLC read");
            check(scalar(connection, "SELECT sample_count FROM recordings WHERE recording_uuid='" + recording.recordingId + "'") == 176_000, "Every sustained sample counted exactly once");
            final long[] count = {0}; RecordingChunkStore.recording(connection, recording.recordingId, row -> count[0]++);
            check(count[0] == 176_000, "Every sustained sample decompresses");
            System.out.printf("SUSTAINED: %d samples at 8000/s, peak backlog %d, final backlog 0%n", produced, peak);
        }
    }
    public static void main(String[] args) throws Exception {
        codec();
        if (args.length == 0) return;
        if (args.length < 2 || args.length > 3) throw new IllegalArgumentException("Supply disposable PostgreSQL port, empty database and optional migration/bulk mode");
        Properties settings = new Properties(); settings.setProperty("db-server", "127.0.0.1:" + Integer.parseInt(args[0]));
        settings.setProperty("db-database", args[1]); settings.setProperty("db-user", "bulk_test"); settings.setProperty("db-password", "");
        PostgresDatabase database = new PostgresDatabase(settings);
        if (args.length == 3 && args[2].equals("migration")) migration(database);
        else { basic(database); throughput(database); }
    }
}
