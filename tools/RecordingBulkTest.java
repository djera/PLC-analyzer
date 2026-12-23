package djera.control.dbstorage;

import djera.analyzer.models.DBValue;
import djera.session.manager.RecordingSession;
import djera.session.manager.RecordingSession.Sample;
import djera.session.manager.Session;
import djera.session.manager.SessionManager;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/** Uses only a caller-supplied disposable PostgreSQL port; never reads application.properties. */
public final class RecordingBulkTest {
    private static Method write;
    private static void check(boolean value, String message) { if (!value) throw new AssertionError(message); }
    private static boolean batch(RecordingWriter writer, Connection connection, RecordingSession recording) throws Exception {
        try { return (Boolean)write.invoke(writer, connection, "test-plc", recording); }
        catch (InvocationTargetException failure) { throw (Exception)failure.getCause(); }
    }
    private static long scalar(Connection connection, String sql) throws SQLException {
        try (Statement query = connection.createStatement(); ResultSet rows = query.executeQuery(sql)) { rows.next(); return rows.getLong(1); }
    }
    private static void sql(Connection connection, String sql) throws SQLException {
        try (Statement query = connection.createStatement()) { query.execute(sql); }
    }
    private static void initialize(RecordingWriter writer, Connection connection) throws Exception {
        Method method = RecordingWriter.class.getDeclaredMethod("initialize", Connection.class); method.setAccessible(true); method.invoke(writer, connection);
    }
    private static DBValue signal(int id, DBValue.DBValueType type, String value) {
        DBValue signal = new DBValue(); signal.memAddress = "signal-" + id; signal.name = signal.memAddress;
        signal.type = type; signal.actualValue = value; signal.lastUpdateTime = System.currentTimeMillis(); return signal;
    }
    private static void fill(RecordingSession recording, List<DBValue> signals, int count) {
        for (int i = 0; i < count; i++) {
            DBValue signal = signals.get(i % signals.size()); signal.lastUpdateTime = System.currentTimeMillis();
            recording.bufferSample("test-plc", signal);
        }
    }
    public static void main(String[] args) throws Exception {
        if (args.length < 1 || args.length > 2) throw new IllegalArgumentException("Supply the disposable PostgreSQL port and optional empty database");
        Properties settings = new Properties(); settings.setProperty("db-server", "127.0.0.1:" + Integer.parseInt(args[0]));
        settings.setProperty("db-database", args.length == 2 ? args[1] : "postgres"); settings.setProperty("db-user", "bulk_test"); settings.setProperty("db-password", "");
        PostgresDatabase database = new PostgresDatabase(settings);
        write = RecordingWriter.class.getDeclaredMethod("writeBatch", Connection.class, String.class, RecordingSession.class); write.setAccessible(true);
        try (Connection connection = database.openConnection(); RecordingWriter writer = new RecordingWriter(database, new SessionManager(null))) {
            initialize(writer, connection);
            List<DBValue> signals = Arrays.asList(signal(0, DBValue.DBValueType.BOOL, "true"), signal(1, DBValue.DBValueType.DINT, "-42"),
                signal(2, DBValue.DBValueType.REAL, "1.25"), signal(3, DBValue.DBValueType.STRING, "line\nquote'\tunicode-ž"),
                signal(4, DBValue.DBValueType.ULINT, "18446744073709551615"), signal(5, DBValue.DBValueType.LREAL, "NaN"));
            RecordingSession recording = new RecordingSession(); recording.updateObservedSignals(new ArrayList<>(signals)); recording.start();
            fill(recording, signals, 12_000); List<Sample> retried = recording.peekBufferedSamples(5_000);
            AtomicInteger metadata = new AtomicInteger();
            Connection measured = (Connection)Proxy.newProxyInstance(RecordingBulkTest.class.getClassLoader(), new Class<?>[]{Connection.class}, (proxy, method, values) -> {
                if (method.getName().equals("prepareStatement") && ((String)values[0]).contains("INSERT INTO recording_signals")) metadata.incrementAndGet();
                try { return method.invoke(connection, values); } catch (InvocationTargetException failure) { throw failure.getCause(); }
            });
            check(batch(writer, measured, recording), "First batch has 5000 rows");
            check(metadata.get() == 1, "Signal IDs resolved in one SQL statement");
            check(batch(writer, measured, recording), "Second batch is full");
            check(!batch(writer, measured, recording), "Partial final batch completes the buffer");
            check(metadata.get() == 1, "Warm batches reuse committed signal IDs");
            check(recording.getBufferedSampleCount() == 0 && scalar(connection, "SELECT count(*) FROM samples") == 12_000, "All raw samples persisted");
            check(scalar(connection, "SELECT sum(sample_count) FROM recordings") == 12_000, "Recording count aggregates all inserted rows");
            try (Statement query = connection.createStatement(); ResultSet rows = query.executeQuery("SELECT text_value FROM samples WHERE text_value IS NOT NULL LIMIT 1")) {
                rows.next(); check(rows.getString(1).equals(signals.get(3).actualValue), "Text, newline, quotes and Unicode preserved");
            }
            check(scalar(connection, "SELECT count(*) FROM samples WHERE integer_value=18446744073709551615") == 2_000, "Unsigned 64-bit values preserved");
            check(scalar(connection, "SELECT count(*) FROM recording_signals WHERE min_value=1.25 AND max_value=1.25") == 1, "Real ranges aggregated");
            check(scalar(connection, "SELECT count(*) FROM recording_signals WHERE min_value IS NULL AND max_value IS NULL") == 2, "Text and nonfinite real do not poison numeric ranges");
            long dirty = scalar(connection, "SELECT sum(revision) FROM recording_rollup_dirty");
            Field buffer = RecordingSession.class.getDeclaredField("sampleBuffer"); buffer.setAccessible(true);
            @SuppressWarnings("unchecked") ArrayDeque<Sample> pending = (ArrayDeque<Sample>)buffer.get(recording); pending.addAll(retried);
            batch(writer, measured, recording);
            check(scalar(connection, "SELECT count(*) FROM samples") == 12_000 && scalar(connection, "SELECT sum(sample_count) FROM recordings") == 12_000, "Duplicate retry does not duplicate rows or counts");
            check(scalar(connection, "SELECT sum(revision) FROM recording_rollup_dirty") == dirty, "Duplicate retry adds no rollup work");
            fill(recording, signals, 120); long failedSequence = recording.peekBufferedSamples(120).get(60).sequence;
            sql(connection, "ALTER TABLE samples ADD CONSTRAINT test_failure CHECK (sample_seq<>" + failedSequence + ")");
            try { batch(writer, measured, recording); throw new AssertionError("Expected SQL failure"); } catch (SQLException expected) { }
            check(recording.getBufferedSampleCount() == 120 && scalar(connection, "SELECT count(*) FROM samples") == 12_000, "SQL rollback retains samples and leaves no partial insertion");
            sql(connection, "ALTER TABLE samples DROP CONSTRAINT test_failure"); batch(writer, measured, recording);
            check(recording.getBufferedSampleCount() == 0 && scalar(connection, "SELECT sum(sample_count) FROM recordings") == 12_120, "Rollback retry commits samples exactly once");
            fill(recording, signals, 120); AtomicBoolean uncertain = new AtomicBoolean(true);
            Connection ambiguous = (Connection)Proxy.newProxyInstance(RecordingBulkTest.class.getClassLoader(), new Class<?>[]{Connection.class}, (proxy, method, values) -> {
                try {
                    Object result = method.invoke(connection, values);
                    if (method.getName().equals("commit") && uncertain.getAndSet(false)) throw new SQLException("Simulated lost commit acknowledgement", "08006");
                    return result;
                } catch (InvocationTargetException failure) { throw failure.getCause(); }
            });
            try { batch(writer, ambiguous, recording); throw new AssertionError("Expected ambiguous commit"); } catch (SQLException expected) { }
            check(recording.getBufferedSampleCount() == 120, "Uncertain commit retains samples for retry"); batch(writer, measured, recording);
            check(scalar(connection, "SELECT sum(sample_count) FROM recordings") == 12_240, "Uncertain commit retry counts only newly inserted rows");
            recording.stop(); recording.start(); fill(recording, signals, 60); recording.stop(); batch(writer, measured, recording);
            check(scalar(connection, "SELECT count(*) FROM recordings WHERE recording=false") == 2, "Stop/start boundaries preserved");
            check(scalar(connection, "SELECT sum(sample_count) FROM recordings") == 12_300, "Counts scoped to each recording");
            System.out.println("PASS: typed values, cached IDs, counts/ranges, boundaries, dirty rollups, rollback and ambiguous-commit retry");
        }
        SessionManager manager = new SessionManager(null); Session session = new Session(); session.ip = "test-plc"; manager.restoreSession(session);
        ArrayList<DBValue> signals = new ArrayList<>();
        for (int i = 0; i < 8_000; i++) signals.add(signal(100 + i, DBValue.DBValueType.DINT, Integer.toString(i)));
        RecordingSession recording = session.recordingSession; recording.updateObservedSignals(signals); recording.start();
        try (RecordingWriter writer = new RecordingWriter(database, manager); Connection connection = database.openConnection()) {
            initialize(writer, connection); fill(recording, signals, 80_000); long start = System.nanoTime();
            while (recording.getBufferedSampleCount() > 0) batch(writer, connection, recording);
            double seconds = (System.nanoTime() - start) / 1e9;
            System.out.printf("BULK: 80000 samples / %.3fs = %.0f samples/s (includes cold IDs for 8000 signals)%n", seconds, 80_000 / seconds);
            check(80_000 / seconds >= 8_000, "Local PostgreSQL bulk throughput must exceed 8000 samples/s");
            writer.start(); int produced = 0, peak = 0; start = System.nanoTime();
            for (int tick = 0; tick < 1_200; tick++) {
                for (int j = 0; j < 80; j++) {
                    DBValue signal = signals.get(produced++ % signals.size()); signal.lastUpdateTime = System.currentTimeMillis();
                    recording.bufferSample(session.ip, signal);
                }
                peak = Math.max(peak, recording.getBufferedSampleCount());
                long wait = start + TimeUnit.MILLISECONDS.toNanos((tick + 1) * 10L) - System.nanoTime();
                if (wait > 0) TimeUnit.NANOSECONDS.sleep(wait);
            }
            check(recording.recording, "Sustained 8000 samples/s must not stop recording"); recording.stop();
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
            while (recording.getBufferedSampleCount() > 0 && System.nanoTime() < deadline) Thread.sleep(25);
            check(recording.getBufferedSampleCount() == 0, "Writer drains without waiting for another PLC sample");
            check(scalar(connection, "SELECT sample_count FROM recordings WHERE recording_uuid='" + recording.recordingId + "'") == 80_000 + produced, "All sustained samples counted exactly once");
            System.out.printf("SUSTAINED: %d samples at 8000/s, peak backlog %d, final backlog 0%n", produced, peak);
        }
    }
}
