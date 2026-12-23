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
    private static final int SAMPLE_BATCH_SIZE = 5_000;
    private static final int SIGNAL_BATCH_SIZE = 1_000;
    private static final int MAX_CACHED_SIGNAL_IDS = 65_536;
    private static final long HISTORY_REFRESH_NANOS = TimeUnit.SECONDS.toNanos(5);
    private long nextHistoryRefresh;
    // Accessed only by the single writer; populate only after committing the IDs' transaction.
    private final Map<String, Long> signalIdCache = new LinkedHashMap<String, Long>(256, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, Long> eldest) {
            return size() > MAX_CACHED_SIGNAL_IDS;
        }
    };
    private final Map<String, Long> producerIdCache = new LinkedHashMap<String, Long>(64, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, Long> eldest) {
            return size() > MAX_CACHED_SIGNAL_IDS;
        }
    };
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
            + "FROM recording_signals r LEFT JOIN samples s ON s.signal_id=r.signal_id "
            + "WHERE r.recording_uuid=? ORDER BY r.mem_address, s.timestamp_ns, s.producer_id, s.sample_seq";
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
                long producer = insertProducers(connection, recordingId, Collections.singleton(producerId)).get(producerId);
                try (PreparedStatement sql = connection.prepareStatement("INSERT INTO samples(signal_id,timestamp_ns,producer_id,sample_seq,integer_value) SELECT ?,? + n * 10000000::bigint,?,n+1,(n/50)%2 FROM generate_series(0,999999) AS series(n)")) {
                    sql.setLong(1, signalId); sql.setLong(2, startNs); sql.setLong(3, producer);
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
        worker.scheduleWithFixedDelay(() -> { if (flush()) requestFlush(); }, 1, 1, TimeUnit.SECONDS);
        rollups.start();
    }

    public void track(String ip, RecordingSession recording) {
        if (tracked.putIfAbsent(recording, ip) == null) recording.setBatchReady(this::requestFlush);
    }

    private void requestFlush() {
        if (!requested.compareAndSet(false, true)) return;
        try {
            worker.execute(() -> {
                boolean pending = false;
                try { pending = flush(); }
                finally { requested.set(false); }
                if (pending) requestFlush();
            });
        } catch (RejectedExecutionException e) { requested.set(false); }
    }

    private void initialize(Connection connection) throws SQLException {
        try (Statement sql = connection.createStatement()) {
            sql.executeUpdate("CREATE TABLE IF NOT EXISTS recordings (recording_uuid UUID PRIMARY KEY, session_ip TEXT NOT NULL, started_at_ns BIGINT NOT NULL, stopped_at_ns BIGINT, recording BOOLEAN NOT NULL, sample_count BIGINT NOT NULL DEFAULT 0)");
            sql.executeUpdate("CREATE TABLE IF NOT EXISTS recording_signals (signal_id BIGSERIAL PRIMARY KEY, recording_uuid UUID NOT NULL REFERENCES recordings(recording_uuid), mem_address TEXT NOT NULL, definition JSONB NOT NULL, UNIQUE(recording_uuid, mem_address), UNIQUE(recording_uuid, signal_id))");
            sql.executeUpdate("ALTER TABLE recording_signals ADD COLUMN IF NOT EXISTS min_value NUMERIC, ADD COLUMN IF NOT EXISTS max_value NUMERIC");
        }
        RecordingSampleSchema.initialize(connection);
        RecordingRollups.initialize(connection);
        initialized = true;
    }

    private boolean flush() {
        boolean pending = false, failed = false;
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
                    for (int i = 0; i < 2; i++) {
                        if (!writeBatch(connection, entry.getValue(), entry.getKey())) break;
                    }
                    RecordingSession recording = entry.getKey();
                    pending |= recording.getBufferedSampleCount() > 0;
                    synchronized (recording) {
                        if (!live.contains(recording) && !recording.recording
                                && recording.getBufferedSampleCount() == 0 && recording.peekBoundaries().isEmpty() && recording.peekSignalDefinitions().isEmpty()) {
                            tracked.remove(recording, entry.getValue());
                        }
                    }
                } catch (Exception e) {
                    failed = true;
                    System.err.println("Recording write failed for " + entry.getValue() + "; samples retained: " + e);
                }
            }
            if (System.nanoTime() - nextHistoryRefresh >= 0) {
                refreshHistory(connection);
                nextHistoryRefresh = System.nanoTime() + HISTORY_REFRESH_NANOS;
            }
        } catch (SQLException e) {
            System.err.println("Recording database unavailable; samples retained: " + e.getMessage());
            return false;
        }
        // Drain sustained backlog immediately; database errors retry on the periodic tick.
        return pending && !failed;
    }

    private boolean writeBatch(Connection connection, String ip, RecordingSession recording) throws SQLException {
        ArrayList<Sample> samples;
        ArrayList<Boundary> boundaries;
        ArrayList<SignalDefinition> definitions;
        synchronized (recording) {
            samples = recording.peekBufferedSamples(SAMPLE_BATCH_SIZE);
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
            Map<String, Long> signalIds = resolveSignalIds(connection, ip, samples, definitions);
            Map<String, Long> producers = resolveProducerIds(connection, samples);
            if (!samples.isEmpty()) insertSamples(connection, samples, signalIds, producers);
            connection.commit();
            signalIdCache.putAll(signalIds);
            producerIdCache.putAll(producers);
        } catch (SQLException | RuntimeException e) {
            signalIdCache.clear();
            producerIdCache.clear();
            try { connection.rollback(); } catch (SQLException rollback) { e.addSuppressed(rollback); }
            throw e;
        } finally { connection.setAutoCommit(true); }
        recording.acknowledgeBufferedSamples(samples);
        recording.acknowledgeBoundaries(boundaries);
        recording.acknowledgeSignalDefinitions(definitions);
        return samples.size() == SAMPLE_BATCH_SIZE;
    }

    private static final class SignalMetadata {
        final UUID recordingId;
        final long startedAtNs;
        final String ip, address, definition;
        SignalMetadata(UUID recordingId, long startedAtNs, String ip, String address, String definition) {
            this.recordingId = recordingId; this.startedAtNs = startedAtNs;
            this.ip = ip; this.address = address; this.definition = definition;
        }
    }

    private static String signalKey(UUID recordingId, String address) { return recordingId + ":" + address; }

    private Map<String, Long> resolveSignalIds(Connection connection, String ip, List<Sample> samples,
            List<SignalDefinition> definitions) throws SQLException {
        Map<String, Long> ids = new HashMap<>();
        Map<String, SignalMetadata> missing = new LinkedHashMap<>();
        for (SignalDefinition definition : definitions)
            missing.put(signalKey(definition.recordingId, definition.memAddress), new SignalMetadata(
                definition.recordingId, definition.startedAtNs, ip, definition.memAddress, definition.definitionJson));
        for (Sample sample : samples) {
            String key = signalKey(sample.recordingId, sample.memAddress);
            Long id = signalIdCache.get(key);
            if (id != null) ids.put(key, id);
            else missing.putIfAbsent(key, new SignalMetadata(sample.recordingId, sample.startedAtNs,
                sample.sessionIp, sample.memAddress, sample.definitionJson));
        }
        if (missing.isEmpty()) return ids;
        Set<UUID> runs = new HashSet<>();
        try (PreparedStatement run = connection.prepareStatement("INSERT INTO recordings (recording_uuid, session_ip, started_at_ns, recording) VALUES (?, ?, ?, true) ON CONFLICT DO NOTHING")) {
            for (SignalMetadata signal : missing.values()) if (runs.add(signal.recordingId)) {
                run.setObject(1, signal.recordingId); run.setString(2, signal.ip); run.setLong(3, signal.startedAtNs); run.addBatch();
            }
            run.executeBatch();
        }
        ArrayList<SignalMetadata> selected = new ArrayList<>(missing.values());
        for (int offset = 0; offset < selected.size(); offset += SIGNAL_BATCH_SIZE) {
            int count = Math.min(SIGNAL_BATCH_SIZE, selected.size() - offset);
            String sql = "INSERT INTO recording_signals (recording_uuid, mem_address, definition) VALUES "
                + String.join(",", Collections.nCopies(count, "(?,?,CAST(? AS jsonb))"))
                + " ON CONFLICT (recording_uuid, mem_address) DO UPDATE SET definition=EXCLUDED.definition RETURNING recording_uuid,mem_address,signal_id";
            try (PreparedStatement insert = connection.prepareStatement(sql)) {
                for (int i = 0; i < count; i++) {
                    SignalMetadata signal = selected.get(offset + i);
                    insert.setObject(i * 3 + 1, signal.recordingId); insert.setString(i * 3 + 2, signal.address);
                    insert.setString(i * 3 + 3, signal.definition);
                }
                try (ResultSet rows = insert.executeQuery()) {
                    while (rows.next()) ids.put(signalKey((UUID)rows.getObject(1), rows.getString(2)), rows.getLong(3));
                }
            }
        }
        for (String key : missing.keySet()) if (!ids.containsKey(key)) throw new SQLException("Missing recording signal " + key);
        return ids;
    }

    private Map<String, Long> resolveProducerIds(Connection connection, List<Sample> samples) throws SQLException {
        Map<String, Long> ids = new HashMap<>();
        Map<UUID, Set<UUID>> missing = new LinkedHashMap<>();
        for (Sample sample : samples) {
            String key = signalKey(sample.recordingId, sample.producerId.toString());
            Long id = producerIdCache.get(key);
            if (id != null) ids.put(key, id);
            else missing.computeIfAbsent(sample.recordingId, ignored -> new LinkedHashSet<>()).add(sample.producerId);
        }
        for (Map.Entry<UUID, Set<UUID>> entry : missing.entrySet())
            for (Map.Entry<UUID, Long> producer : insertProducers(connection, entry.getKey(), entry.getValue()).entrySet())
                ids.put(signalKey(entry.getKey(), producer.getKey().toString()), producer.getValue());
        return ids;
    }

    private static Map<UUID, Long> insertProducers(Connection connection, UUID recording, Collection<UUID> producers) throws SQLException {
        ArrayList<UUID> selected = new ArrayList<>(producers);
        Map<UUID, Long> result = new HashMap<>();
        for (int offset = 0; offset < selected.size(); offset += SIGNAL_BATCH_SIZE) {
            int count = Math.min(SIGNAL_BATCH_SIZE, selected.size() - offset);
            String sql = "INSERT INTO recording_producers(recording_uuid,producer_uuid) VALUES "
                + String.join(",", Collections.nCopies(count, "(?,?)"))
                + " ON CONFLICT(recording_uuid,producer_uuid) DO UPDATE SET producer_uuid=EXCLUDED.producer_uuid RETURNING producer_uuid,producer_id";
            try (PreparedStatement insert = connection.prepareStatement(sql)) {
                for (int i = 0; i < count; i++) {
                    insert.setObject(i * 2 + 1, recording); insert.setObject(i * 2 + 2, selected.get(offset + i));
                }
                try (ResultSet rows = insert.executeQuery()) {
                    while (rows.next()) result.put((UUID)rows.getObject(1), rows.getLong(2));
                }
            }
        }
        return result;
    }

    private static void insertSamples(Connection connection, List<Sample> samples, Map<String, Long> signalIds, Map<String, Long> producers) throws SQLException {
        // Aggregate only newly inserted rows: retries must not inflate counts or repeat rollup notifications.
        String sql = "WITH inserted AS (INSERT INTO samples (signal_id,timestamp_ns,producer_id,sample_seq,integer_value,real_value,text_value) VALUES "
            + String.join(",", Collections.nCopies(samples.size(), "(?,?,?,?,?,?,?)"))
            + " ON CONFLICT DO NOTHING RETURNING signal_id,timestamp_ns,integer_value,real_value), "
            + "counted AS (UPDATE recordings r SET sample_count=r.sample_count+c.n FROM "
            + "(SELECT s.recording_uuid,count(*) n FROM inserted i JOIN recording_signals s ON s.signal_id=i.signal_id GROUP BY s.recording_uuid) c WHERE r.recording_uuid=c.recording_uuid RETURNING r.recording_uuid), "
            + "numeric_samples AS (SELECT signal_id,COALESCE(integer_value,CASE WHEN real_value NOT IN ('NaN'::float8,'Infinity'::float8,'-Infinity'::float8) THEN real_value::numeric END) AS numeric_value FROM inserted), "
            + "ranges AS (UPDATE recording_signals r SET min_value=LEAST(r.min_value,v.lo),max_value=GREATEST(r.max_value,v.hi) FROM "
            + "(SELECT signal_id,min(numeric_value) AS lo,max(numeric_value) AS hi FROM numeric_samples GROUP BY signal_id) v WHERE r.signal_id=v.signal_id RETURNING r.signal_id) "
            + "INSERT INTO recording_rollup_dirty(signal_id,bucket_ns) SELECT signal_id,(timestamp_ns/60000000000)*60000000000 FROM inserted "
            + "GROUP BY signal_id,(timestamp_ns/60000000000)*60000000000 ORDER BY signal_id,(timestamp_ns/60000000000)*60000000000 "
            + "ON CONFLICT(signal_id,bucket_ns) DO UPDATE SET revision=recording_rollup_dirty.revision+1";
        try (PreparedStatement insert = connection.prepareStatement(sql)) {
            for (int i = 0; i < samples.size(); i++) {
                Sample sample = samples.get(i); int base = i * 7;
                insert.setLong(base + 1, signalIds.get(signalKey(sample.recordingId, sample.memAddress)));
                insert.setLong(base + 2, sample.timestampNs);
                insert.setLong(base + 3, producers.get(signalKey(sample.recordingId, sample.producerId.toString())));
                insert.setLong(base + 4, sample.sequence);
                setValue(insert, sample, base);
            }
            insert.executeUpdate();
        }
    }

    private static void setValue(PreparedStatement sql, Sample sample, int base) throws SQLException {
        sql.setNull(base + 5, Types.NUMERIC);
        sql.setNull(base + 6, Types.DOUBLE);
        sql.setNull(base + 7, Types.VARCHAR);
        if (sample.type != null && sample.value != null) {
            try {
                switch (sample.type) {
                    case BOOL:
                        if ("true".equalsIgnoreCase(sample.value) || "false".equalsIgnoreCase(sample.value)) {
                            sql.setInt(base + 5, Boolean.parseBoolean(sample.value) ? 1 : 0); return;
                        }
                        break;
                    case BYTE: case WORD: case DWORD: case INT: case DINT: case USINT:
                    case UINT: case UDINT: case ULINT: case LINT: case TIME: case TIMESTAMP: case TIMESPAN: case RID:
                        BigDecimal integer = new BigDecimal(sample.value);
                        if (integer.stripTrailingZeros().scale() <= 0 && integer.abs().compareTo(new BigDecimal("100000000000000000000")) < 0) {
                            sql.setBigDecimal(base + 5, integer); return;
                        }
                        break;
                    case REAL: case LREAL:
                        sql.setDouble(base + 6, Double.parseDouble(sample.value)); return;
                    default: break;
                }
            } catch (NumberFormatException ignored) { /* Preserve nonnumeric representations as text. */ }
        }
        sql.setString(base + 7, sample.value);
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
