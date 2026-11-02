package djera.control.dbstorage;

import com.google.gson.Gson;
import com.google.gson.JsonObject;

import java.sql.*;
import java.math.BigDecimal;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import djera.session.manager.RecordingSession;
import djera.session.manager.RecordingSession.Sample;
import djera.session.manager.RecordingSession.Boundary;
import djera.session.manager.RecordingSession.SignalDefinition;
import djera.session.manager.Session;
import djera.session.manager.SessionManager;

/** One database writer; buffers are acknowledged only after their transaction commits. */
public final class RecordingWriter implements AutoCloseable {
    private final PostgresDatabase database;
    private final SessionManager manager;
    private final ConcurrentMap<RecordingSession, String> tracked = new ConcurrentHashMap<>();
    private final AtomicBoolean requested = new AtomicBoolean();
    private final ScheduledExecutorService worker = Executors.newSingleThreadScheduledExecutor(task -> {
        Thread thread = new Thread(task, "Recording bulk writer");
        thread.setDaemon(true);
        return thread;
    });
    private volatile boolean initialized;
    private final RecordingRollups rollups;
    private volatile Map<String, List<Map<String, Object>>> recordedSessions = Collections.emptyMap();

    public List<Map<String, Object>> getRecordedSessions(String ip) {
        Map<String, List<Map<String, Object>>> snapshot = recordedSessions;
        if (ip != null) return snapshot.getOrDefault(ip, Collections.emptyList());
        List<Map<String, Object>> result = new ArrayList<>();
        for (List<Map<String, Object>> recordings : snapshot.values()) result.addAll(recordings);
        result.sort((a, b) -> Long.compare(((Number) b.get("startedAt")).longValue(), ((Number) a.get("startedAt")).longValue()));
        return Collections.unmodifiableList(result);
    }

    public List<Map<String, Object>> getSignalList(UUID recordingId) throws SQLException {
        List<Map<String, Object>> result = new ArrayList<>();
        String sql = "SELECT r.recording_uuid, r.mem_address, r.definition::text, r.min_value, r.max_value, "
            + "s.timestamp_ns, s.integer_value, s.real_value, s.text_value "
            + "FROM recording_signals r LEFT JOIN samples s ON s.recording_uuid=r.recording_uuid AND s.signal_id=r.signal_id "
            + "WHERE r.recording_uuid=? ORDER BY r.mem_address, s.timestamp_ns, s.producer_uuid, s.sample_seq";
        try (Connection connection = database.openConnection();
             PreparedStatement query = connection.prepareStatement(sql)) {
            query.setObject(1, recordingId);
            try (ResultSet rows = query.executeQuery()) {
                String address = null;
                List<Map<String, Object>> readings = null;
                while (rows.next()) {
                    String currentAddress = rows.getString(2);
                    if (readings == null || !currentAddress.equals(address)) {
                        address = currentAddress;
                        Map<String, Object> signal = new LinkedHashMap<>(readSignal(rows));
                        readings = new ArrayList<>();
                        signal.put("rawData", readings);
                        result.add(signal);
                    }
                    long timestampNs = rows.getLong(6);
                    if (rows.wasNull()) continue;
                    Object value = rows.getBigDecimal(7);
                    if (value == null) value = rows.getObject(8);
                    if (value == null) value = rows.getString(9);
                    if (value instanceof Double && !Double.isFinite((Double) value)) value = value.toString();
                    Map<String, Object> reading = new LinkedHashMap<>();
                    reading.put("timestamp", timestampNs / 1_000_000L);
                    reading.put("timestampNs", Long.toString(timestampNs));
                    reading.put("value", value);
                    readings.add(reading);
                }
            }
        }
        return result;
    }

    public List<Map<String, Object>> getSignalMetadata(UUID recordingId) throws SQLException {
        List<Map<String, Object>> signals = new ArrayList<>();
        try (Connection connection = database.openConnection();
             PreparedStatement query = connection.prepareStatement("SELECT recording_uuid, mem_address, definition::text, min_value, max_value FROM recording_signals WHERE recording_uuid=? ORDER BY mem_address")) {
            query.setObject(1, recordingId);
            try (ResultSet rows = query.executeQuery()) { while (rows.next()) signals.add(readSignal(rows)); }
        }
        return signals;
    }

    public Map<String, Object> getSignalData(UUID recordingId, String address, long from, long to, int maxPoints) throws SQLException {
        return new RecordedSignalReader(database).read(recordingId, address, from, to, maxPoints);
    }


    /** Creates a 1 Hz square wave sampled at 100 Hz, then queues durable background summaries. */
    public UUID createBooleanTestRecording() throws SQLException {
        UUID recordingId = UUID.randomUUID();
        UUID producerId = UUID.randomUUID();
        String address = "test-" + UUID.randomUUID();
        long count = 1_000_000L;
        long endNs = System.currentTimeMillis() * 1_000_000L;
        long startNs = endNs - count * 10_000_000L;
        try (Connection connection = database.openConnection()) {
            if (!initialized) throw new SQLException("Recording storage is still initializing");
            connection.setNetworkTimeout(Runnable::run, 120_000);
            connection.setAutoCommit(false);
            try {
                try (PreparedStatement sql = connection.prepareStatement("INSERT INTO recordings(recording_uuid,session_ip,started_at_ns,stopped_at_ns,recording,sample_count) VALUES(?,'test-100hz',?,?,false,?)")) {
                    sql.setObject(1, recordingId); sql.setLong(2, startNs); sql.setLong(3, endNs); sql.setLong(4, count);
                    sql.executeUpdate();
                }
                long signalId;
                try (PreparedStatement sql = connection.prepareStatement("INSERT INTO recording_signals(recording_uuid,mem_address,definition,min_value,max_value) VALUES(?,?,CAST(? AS jsonb),0,1) RETURNING signal_id")) {
                    sql.setObject(1, recordingId); sql.setString(2, address);
                    sql.setString(3, "{\"name\":\"Test: 1 Hz BOOL at 100 Hz (1,000,000 samples)\",\"type\":\"BOOL\",\"synthetic\":true}");
                    try (ResultSet row = sql.executeQuery()) { row.next(); signalId = row.getLong(1); }
                }
                try (PreparedStatement sql = connection.prepareStatement("INSERT INTO samples(recording_uuid,signal_id,timestamp_ns,producer_uuid,sample_seq,integer_value) SELECT ?,?,? + n * 10000000::bigint,?,n+1,(n/50)%2 FROM generate_series(0,999999) AS series(n)")) {
                    sql.setObject(1, recordingId); sql.setLong(2, signalId); sql.setLong(3, startNs); sql.setObject(4, producerId);
                    sql.executeUpdate();
                }
                try (PreparedStatement sql = connection.prepareStatement("INSERT INTO recording_rollup_progress(signal_id) VALUES(?)")) {
                    sql.setLong(1, signalId); sql.executeUpdate();
                }
                connection.commit();
            } catch (SQLException | RuntimeException e) {
                try { connection.rollback(); } catch (SQLException rollback) { e.addSuppressed(rollback); }
                throw e;
            }
            refreshHistory(connection);
        }
        return recordingId;
    }

    private Map<String, Object> readSignal(ResultSet rows) throws SQLException {
        Map<String, Object> signal = new LinkedHashMap<>();
        signal.put("identifier", rows.getString(1) + "-" + rows.getString(2));
        signal.put("recordingId", rows.getString(1));
        signal.put("memAddress", rows.getString(2));
        signal.put("definition", new Gson().fromJson(rows.getString(3), JsonObject.class));
        signal.put("minValue", rows.getBigDecimal(4));
        signal.put("maxValue", rows.getBigDecimal(5));
        return Collections.unmodifiableMap(signal);
    }

    private void refreshHistory(Connection connection) throws SQLException {
        Map<String, List<Map<String, Object>>> signals = new HashMap<>();
        try (Statement sql = connection.createStatement();
             ResultSet rows = sql.executeQuery("SELECT recording_uuid, mem_address, definition::text, min_value, max_value FROM recording_signals ORDER BY recording_uuid, mem_address")) {
            while (rows.next()) {
                signals.computeIfAbsent(rows.getString(1), key -> new ArrayList<>()).add(readSignal(rows));
            }
        }
        signals.replaceAll((id, list) -> Collections.unmodifiableList(list));
        Map<String, List<Map<String, Object>>> history = new LinkedHashMap<>();
        try (Statement sql = connection.createStatement();
             ResultSet rows = sql.executeQuery("SELECT recording_uuid, session_ip, started_at_ns, stopped_at_ns, sample_count FROM recordings ORDER BY started_at_ns DESC")) {
            while (rows.next()) {
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("recordingId", rows.getString(1));
                item.put("ip", rows.getString(2));
                item.put("startedAt", rows.getLong(3) / 1_000_000L);
                long stopped = rows.getLong(4);
                item.put("endedAt", rows.wasNull() ? null : stopped / 1_000_000L);
                item.put("sampleCount", rows.getLong(5));
                item.put("signals", signals.getOrDefault(rows.getString(1), Collections.emptyList()));
                history.computeIfAbsent(rows.getString(2), key -> new ArrayList<>()).add(Collections.unmodifiableMap(item));
            }
        }
        history.replaceAll((ip, list) -> Collections.unmodifiableList(list));
        recordedSessions = Collections.unmodifiableMap(history);
    }

    public RecordingWriter(PostgresDatabase database, SessionManager manager) {
        this.database = database;
        this.manager = manager;
        this.rollups = new RecordingRollups(database, () -> initialized);
    }

    public void start() {
        for (Session session : manager.snapshotSessions()) track(session.ip, session.recordingSession);
        worker.scheduleWithFixedDelay(this::flush, 1, 1, TimeUnit.SECONDS);
        rollups.start();
    }

    public void track(String ip, RecordingSession recording) {
        if (tracked.putIfAbsent(recording, ip) == null) recording.setBatchReady(this::requestFlush);
    }

    private void requestFlush() {
        if (!requested.compareAndSet(false, true)) return;
        try {
            worker.execute(() -> { try { flush(); } finally { requested.set(false); } });
        } catch (RejectedExecutionException e) { requested.set(false); }
    }

    private void initialize(Connection connection) throws SQLException {
        try (Statement sql = connection.createStatement()) {
            sql.executeUpdate("CREATE TABLE IF NOT EXISTS recordings (recording_uuid UUID PRIMARY KEY, session_ip TEXT NOT NULL, started_at_ns BIGINT NOT NULL, stopped_at_ns BIGINT, recording BOOLEAN NOT NULL, sample_count BIGINT NOT NULL DEFAULT 0)");
            sql.executeUpdate("CREATE TABLE IF NOT EXISTS recording_signals (signal_id BIGSERIAL PRIMARY KEY, recording_uuid UUID NOT NULL REFERENCES recordings(recording_uuid), mem_address TEXT NOT NULL, definition JSONB NOT NULL, UNIQUE(recording_uuid, mem_address), UNIQUE(recording_uuid, signal_id))");
            sql.executeUpdate("ALTER TABLE recording_signals ADD COLUMN IF NOT EXISTS min_value NUMERIC, ADD COLUMN IF NOT EXISTS max_value NUMERIC");
            sql.executeUpdate("CREATE TABLE IF NOT EXISTS samples (recording_uuid UUID NOT NULL, signal_id BIGINT NOT NULL, timestamp_ns BIGINT NOT NULL, producer_uuid UUID NOT NULL, sample_seq BIGINT NOT NULL, integer_value NUMERIC(20,0), real_value DOUBLE PRECISION, text_value TEXT, PRIMARY KEY(recording_uuid, producer_uuid, sample_seq, timestamp_ns), FOREIGN KEY(recording_uuid, signal_id) REFERENCES recording_signals(recording_uuid, signal_id))");
            sql.executeUpdate("DO $$ BEGIN IF EXISTS (SELECT 1 FROM pg_attribute WHERE attrelid=to_regclass('samples') AND attname='bool_value' AND NOT attisdropped) THEN "
                + "UPDATE samples SET integer_value=CASE WHEN bool_value THEN 1 ELSE 0 END WHERE bool_value IS NOT NULL; "
                + "ALTER TABLE samples DROP COLUMN bool_value; END IF; END; $$;");
            sql.executeUpdate("CREATE INDEX IF NOT EXISTS samples_recording_signal_time ON samples(recording_uuid, signal_id, timestamp_ns)");
        }
        RecordingRollups.initialize(connection);
        initialized = true;
    }

    private void flush() {
        Set<RecordingSession> live = new HashSet<>();
        for (Session session : manager.snapshotSessions()) {
            live.add(session.recordingSession);
            track(session.ip, session.recordingSession);
        }
        try (Connection connection = database.openConnection()) {
            if (!initialized) initialize(connection);
            for (Map.Entry<RecordingSession, String> entry : tracked.entrySet()) {
                try {
                    // Bound each turn so another PLC can also flush under continuous load.
                    for (int i = 0; i < 10; i++) {
                        if (!writeBatch(connection, entry.getValue(), entry.getKey())) break;
                    }
                    RecordingSession recording = entry.getKey();
                    synchronized (recording) {
                        if (!live.contains(recording) && !recording.recording
                                && recording.getBufferedSampleCount() == 0 && recording.peekBoundaries().isEmpty() && recording.peekSignalDefinitions().isEmpty()) {
                            tracked.remove(recording, entry.getValue());
                        }
                    }
                } catch (Exception e) {
                    System.err.println("Recording write failed for " + entry.getValue() + "; samples retained: " + e);
                }
            }
            refreshHistory(connection);
        } catch (SQLException e) {
            System.err.println("Recording database unavailable; samples retained: " + e.getMessage());
        }
    }

    private boolean writeBatch(Connection connection, String ip, RecordingSession recording) throws SQLException {
        ArrayList<Sample> samples;
        ArrayList<Boundary> boundaries;
        ArrayList<SignalDefinition> definitions;
        synchronized (recording) {
            samples = recording.peekBufferedSamples(1000);
            boundaries = recording.peekBoundaries();
            definitions = recording.peekSignalDefinitions();
        }
        if (samples.isEmpty() && boundaries.isEmpty() && definitions.isEmpty()) return false;
        connection.setAutoCommit(false);
        try {
            try (PreparedStatement event = connection.prepareStatement("INSERT INTO recordings (recording_uuid, session_ip, started_at_ns, stopped_at_ns, recording) VALUES (?, ?, ?, ?, ?) ON CONFLICT (recording_uuid) DO UPDATE SET stopped_at_ns=EXCLUDED.stopped_at_ns, recording=EXCLUDED.recording")) {
                for (Boundary boundary : boundaries) {
                    event.setObject(1, boundary.recordingId);
                    event.setString(2, ip);
                    event.setLong(3, boundary.startedAtNs);
                    if (boundary.stoppedAtNs == null) event.setNull(4, Types.BIGINT); else event.setLong(4, boundary.stoppedAtNs);
                    event.setBoolean(5, boundary.recording);
                    event.addBatch();
                }
                event.executeBatch();
            }
            try (PreparedStatement run = connection.prepareStatement("INSERT INTO recordings (recording_uuid, session_ip, started_at_ns, recording) VALUES (?, ?, ?, false) ON CONFLICT DO NOTHING");
                 PreparedStatement signal = connection.prepareStatement("INSERT INTO recording_signals (recording_uuid, mem_address, definition) VALUES (?, ?, CAST(? AS jsonb)) ON CONFLICT (recording_uuid, mem_address) DO UPDATE SET definition=EXCLUDED.definition")) {
                for (SignalDefinition definition : definitions) {
                    run.setObject(1, definition.recordingId);
                    run.setString(2, ip);
                    run.setLong(3, definition.startedAtNs);
                    run.addBatch();
                    signal.setObject(1, definition.recordingId);
                    signal.setString(2, definition.memAddress);
                    signal.setString(3, definition.definitionJson);
                    signal.addBatch();
                }
                run.executeBatch();
                signal.executeBatch();
            }
            Map<String, Long> signalIds = new HashMap<>();
            try (PreparedStatement run = connection.prepareStatement("INSERT INTO recordings (recording_uuid, session_ip, started_at_ns, recording) VALUES (?, ?, ?, true) ON CONFLICT DO NOTHING");
                 PreparedStatement signal = connection.prepareStatement("INSERT INTO recording_signals (recording_uuid, mem_address, definition) VALUES (?, ?, CAST(? AS jsonb)) ON CONFLICT (recording_uuid, mem_address) DO NOTHING");
                 PreparedStatement lookup = connection.prepareStatement("SELECT signal_id FROM recording_signals WHERE recording_uuid=? AND mem_address=?")) {
                Set<UUID> runs = new HashSet<>();
                for (Sample sample : samples) {
                    if (runs.add(sample.recordingId)) {
                        run.setObject(1, sample.recordingId); run.setString(2, sample.sessionIp); run.setLong(3, sample.startedAtNs); run.executeUpdate();
                    }
                    String key = sample.recordingId + ":" + sample.memAddress;
                    if (signalIds.containsKey(key)) continue;
                    signal.setObject(1, sample.recordingId); signal.setString(2, sample.memAddress); signal.setString(3, sample.definitionJson); signal.executeUpdate();
                    lookup.setObject(1, sample.recordingId); lookup.setString(2, sample.memAddress);
                    try (ResultSet rows = lookup.executeQuery()) {
                        if (!rows.next()) throw new SQLException("Missing recording signal " + key);
                        signalIds.put(key, rows.getLong(1));
                    }
                }
            }
            try (PreparedStatement insert = connection.prepareStatement("WITH inserted AS (INSERT INTO samples (recording_uuid, signal_id, timestamp_ns, producer_uuid, sample_seq, integer_value, real_value, text_value) VALUES (?, ?, ?, ?, ?, ?, ?, ?) ON CONFLICT DO NOTHING RETURNING recording_uuid,signal_id,timestamp_ns), counted AS (UPDATE recordings SET sample_count=sample_count+1 WHERE recording_uuid IN (SELECT recording_uuid FROM inserted) RETURNING recording_uuid) INSERT INTO recording_rollup_dirty(signal_id,bucket_ns) SELECT signal_id,(timestamp_ns/60000000000)*60000000000 FROM inserted ON CONFLICT(signal_id,bucket_ns) DO UPDATE SET revision=recording_rollup_dirty.revision+1")) {
                for (Sample sample : samples) {
                    insert.setObject(1, sample.recordingId);
                    insert.setLong(2, signalIds.get(sample.recordingId + ":" + sample.memAddress));
                    insert.setLong(3, sample.timestampNs);
                    insert.setObject(4, sample.producerId);
                    insert.setLong(5, sample.sequence);
                    setValue(insert, sample);
                    insert.addBatch();
                }
                insert.executeBatch();
            }
            Map<Long, BigDecimal[]> ranges = new HashMap<>();
            for (Sample sample : samples) {
                BigDecimal value = numericValue(sample);
                if (value == null) continue;
                long id = signalIds.get(sample.recordingId + ":" + sample.memAddress);
                BigDecimal[] range = ranges.computeIfAbsent(id, key -> new BigDecimal[] { value, value });
                range[0] = range[0].min(value);
                range[1] = range[1].max(value);
            }
            try (PreparedStatement update = connection.prepareStatement("UPDATE recording_signals SET min_value=LEAST(min_value, ?), max_value=GREATEST(max_value, ?) WHERE signal_id=?")) {
                for (Map.Entry<Long, BigDecimal[]> entry : ranges.entrySet()) {
                    update.setBigDecimal(1, entry.getValue()[0]);
                    update.setBigDecimal(2, entry.getValue()[1]);
                    update.setLong(3, entry.getKey());
                    update.addBatch();
                }
                update.executeBatch();
            }
            connection.commit();
        } catch (SQLException | RuntimeException e) {
            try { connection.rollback(); } catch (SQLException rollback) { e.addSuppressed(rollback); }
            throw e;
        } finally { connection.setAutoCommit(true); }
        recording.acknowledgeBufferedSamples(samples);
        recording.acknowledgeBoundaries(boundaries);
        recording.acknowledgeSignalDefinitions(definitions);
        return samples.size() == 1000;
    }

    private static BigDecimal numericValue(Sample sample) {
        if (sample.type == null || sample.value == null) return null;
        try {
            switch (sample.type) {
                case BOOL:
                    if ("true".equalsIgnoreCase(sample.value)) return BigDecimal.ONE;
                    if ("false".equalsIgnoreCase(sample.value)) return BigDecimal.ZERO;
                    return null;
                case BYTE: case WORD: case DWORD: case INT: case DINT: case USINT:
                case UINT: case UDINT: case ULINT: case LINT: case TIME: case TIMESTAMP: case TIMESPAN: case RID:
                    BigDecimal integer = new BigDecimal(sample.value);
                    return integer.stripTrailingZeros().scale() <= 0
                        && integer.abs().compareTo(new BigDecimal("100000000000000000000")) < 0 ? integer : null;
                case REAL: case LREAL:
                    double value = Double.parseDouble(sample.value);
                    return Double.isFinite(value) ? BigDecimal.valueOf(value) : null;
                default: return null;
            }
        } catch (NumberFormatException ignored) { return null; }
    }

    private static void setValue(PreparedStatement sql, Sample sample) throws SQLException {
        sql.setNull(6, Types.NUMERIC);
        sql.setNull(7, Types.DOUBLE);
        sql.setNull(8, Types.VARCHAR);
        if (sample.type != null && sample.value != null) {
            try {
                switch (sample.type) {
                    case BOOL:
                        if ("true".equalsIgnoreCase(sample.value) || "false".equalsIgnoreCase(sample.value)) {
                            sql.setInt(6, Boolean.parseBoolean(sample.value) ? 1 : 0); return;
                        }
                        break;
                    case BYTE: case WORD: case DWORD: case INT: case DINT: case USINT:
                    case UINT: case UDINT: case ULINT: case LINT: case TIME: case TIMESTAMP: case TIMESPAN: case RID:
                        BigDecimal integer = new BigDecimal(sample.value);
                        if (integer.stripTrailingZeros().scale() <= 0 && integer.abs().compareTo(new BigDecimal("100000000000000000000")) < 0) {
                            sql.setBigDecimal(6, integer); return;
                        }
                        break;
                    case REAL: case LREAL:
                        sql.setDouble(7, Double.parseDouble(sample.value)); return;
                    default: break;
                }
            } catch (NumberFormatException ignored) { /* Preserve nonnumeric representations as text. */ }
        }
        sql.setString(8, sample.value);
    }

    @Override public void close() {
        rollups.close();
        worker.shutdown();
        try {
            if (!worker.awaitTermination(15, TimeUnit.SECONDS)) {
                System.err.println("Recording writer did not stop in time; pending samples remain in memory");
                worker.shutdownNow();
                return;
            }
            flush();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            worker.shutdownNow();
        }
    }
}
