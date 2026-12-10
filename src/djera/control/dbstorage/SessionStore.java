package djera.control.dbstorage;

import java.io.*;
import java.sql.*;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;
import djera.analyzer.models.S7CommPlusPacket;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import djera.session.manager.Session;
import djera.session.manager.RecordingSession;
import djera.analyzer.models.DBValue;
import djera.analyzer.models.ProgramNode;
import java.util.ArrayList;
import java.util.UUID;
import djera.session.manager.SessionManager;

/** Session snapshots plus schema-versioned, compressed discovery data. Owned by Line. */
public final class SessionStore implements AutoCloseable {
    // Bump when parser/normalization/binding changes require regeneration from saved discovery.
    public static final int COMPILED_PROGRAM_CACHE_VERSION = 1;
    private final PostgresDatabase database;
    private final SessionManager manager;
    private final ScheduledExecutorService worker = Executors.newSingleThreadScheduledExecutor(task -> {
        Thread thread = new Thread(task, "Session database persistence");
        thread.setDaemon(true);
        return thread;
    });
    private boolean initialized;
    private boolean started;

    public SessionStore(PostgresDatabase database, SessionManager manager) {
        this.database = database;
        this.manager = manager;
    }

    /** Restore synchronously before WebSocket startup, then check every five seconds. */
    public synchronized void start() {
        if (started) return;
        started = true;
        try { initialize(); }
        catch (Exception e) { report(e); }
        worker.scheduleWithFixedDelay(this::check, 5, 5, TimeUnit.SECONDS);
    }

    private void initialize() throws SQLException {
        database.initialize();
        try (Connection connection = database.openConnection()) {
            initialize(connection);
        }
        initialized = true;
    }

    private void check() {
        try {
            if (!initialized) initialize();
            try (Connection connection = database.openConnection()) {
                saveMissing(connection);
            }
        } catch (Exception e) { report(e); }
    }

    public synchronized void initialize(Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.executeUpdate("CREATE TABLE IF NOT EXISTS sessions ("
                + "\"sessionIp\" TEXT PRIMARY KEY, \"sessionHash\" TEXT NOT NULL, \"bytePayload\" BYTEA NOT NULL, "
                + "\"lastUpdateTime\" TIMESTAMPTZ DEFAULT CURRENT_TIMESTAMP)");
            // Existing snapshots have no known save time; leave those timestamps null.
            statement.executeUpdate("ALTER TABLE sessions ADD COLUMN IF NOT EXISTS \"lastUpdateTime\" TIMESTAMPTZ");
            statement.executeUpdate("ALTER TABLE sessions ALTER COLUMN \"lastUpdateTime\" SET DEFAULT CURRENT_TIMESTAMP");
            statement.executeUpdate("CREATE TABLE IF NOT EXISTS session_discovery ("
                + "\"sessionIp\" TEXT PRIMARY KEY REFERENCES sessions(\"sessionIp\") ON DELETE CASCADE, "
                + "\"sessionHash\" TEXT NOT NULL, \"gzipPayload\" BYTEA NOT NULL, "
                + "\"lastUpdateTime\" TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP)");
            statement.executeUpdate("ALTER TABLE session_discovery ADD COLUMN IF NOT EXISTS \"deviceRevision\" TEXT NOT NULL DEFAULT ''");
            statement.executeUpdate("ALTER TABLE session_discovery ADD COLUMN IF NOT EXISTS \"compiledPrograms\" BYTEA");
            statement.executeUpdate("ALTER TABLE session_discovery ADD COLUMN IF NOT EXISTS \"compiledVersion\" INTEGER NOT NULL DEFAULT 0");
        }
        try (Statement statement = connection.createStatement()) {
            statement.executeUpdate("CREATE TABLE IF NOT EXISTS recording_sessions ("
                + "\"sessionIp\" TEXT PRIMARY KEY REFERENCES sessions(\"sessionIp\") ON DELETE CASCADE, "
                + "\"recordingId\" UUID NOT NULL, recording BOOLEAN NOT NULL, \"startedAtNs\" BIGINT NOT NULL, "
                + "\"recordedSignals\" BYTEA NOT NULL, \"stateHash\" TEXT NOT NULL, "
                + "\"lastUpdateTime\" TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP)");
        }
        try (Statement statement = connection.createStatement();
             ResultSet rows = statement.executeQuery("SELECT \"sessionIp\", \"sessionHash\", \"bytePayload\" FROM sessions")) {
            while (rows.next()) {
                String ip = rows.getString(1);
                try {
                    Session session = deserialize(rows.getBytes(3));
                    if (!ip.equals(session.ip) || !rows.getString(2).equals(session.schemaHash)) {
                        throw new IOException("Session IP or hash does not match its payload");
                    }
                    restoreDiscovery(connection, session);
                    restoreRecording(connection, session);
                    manager.restoreSession(session);
                } catch (IOException | ClassNotFoundException | RuntimeException e) {
                    System.err.println("Cannot restore stored session " + ip + ": " + e.getMessage());
                }
            }
        }
    }

    public synchronized void saveMissing(Connection connection) throws SQLException {
        Set<String> existing = new HashSet<>();
        try (Statement statement = connection.createStatement();
             ResultSet rows = statement.executeQuery("SELECT \"sessionIp\" FROM sessions")) {
            while (rows.next()) existing.add(rows.getString(1));
        }
        try (PreparedStatement insert = connection.prepareStatement("INSERT INTO sessions "
                + "(\"sessionIp\", \"sessionHash\", \"bytePayload\") VALUES (?, ?, ?) "
                + "ON CONFLICT (\"sessionIp\") DO NOTHING")) {
            for (Session session : manager.snapshotSessions()) {
                try {
                    if (existing.contains(session.ip)) {
                        saveRecording(connection, session);
                        saveDiscovery(connection, session);
                        continue;
                    }
                    synchronized (session) {
                        insert.setString(1, session.ip);
                        insert.setString(2, session.schemaHash);
                        insert.setBytes(3, serialize(session));
                    }
                    insert.executeUpdate();
                    saveRecording(connection, session);
                    saveDiscovery(connection, session);
                } catch (IOException e) {
                    System.err.println("Cannot save session " + session.ip + ": " + e.getMessage());
                }
            }
        }
    }

    private void saveRecording(Connection connection, Session session) throws SQLException, IOException {
        RecordingSession recording = session.recordingSession;
        String savedHash = null;
        try (PreparedStatement query = connection.prepareStatement("SELECT \"stateHash\" FROM recording_sessions WHERE \"sessionIp\"=?")) {
            query.setString(1, session.ip);
            try (ResultSet rows = query.executeQuery()) {
                if (rows.next()) savedHash = rows.getString(1);
            }
        }
        String hash;
        UUID id;
        boolean active;
        long started;
        byte[] signals;
        synchronized (recording) {
            hash = recording.persistenceHash();
            if (hash.equals(savedHash)) return;
            id = recording.recordingId;
            active = recording.recording;
            started = recording.startedAtNs;
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (ObjectOutputStream output = new ObjectOutputStream(bytes)) {
                output.writeObject(recording.recordedSignals);
            }
            signals = bytes.toByteArray();
        }
        try (PreparedStatement update = connection.prepareStatement("INSERT INTO recording_sessions "
                + "(\"sessionIp\", \"recordingId\", recording, \"startedAtNs\", \"recordedSignals\", \"stateHash\") VALUES (?, ?, ?, ?, ?, ?) "
                + "ON CONFLICT (\"sessionIp\") DO UPDATE SET \"recordingId\"=EXCLUDED.\"recordingId\", recording=EXCLUDED.recording, "
                + "\"startedAtNs\"=EXCLUDED.\"startedAtNs\", \"recordedSignals\"=EXCLUDED.\"recordedSignals\", "
                + "\"stateHash\"=EXCLUDED.\"stateHash\", \"lastUpdateTime\"=CURRENT_TIMESTAMP")) {
            update.setString(1, session.ip);
            update.setObject(2, id);
            update.setBoolean(3, active);
            update.setLong(4, started);
            update.setBytes(5, signals);
            update.setString(6, hash);
            update.executeUpdate();
        }
    }

    private void restoreRecording(Connection connection, Session session) throws SQLException, IOException, ClassNotFoundException {
        try (PreparedStatement query = connection.prepareStatement("SELECT \"recordingId\", recording, \"startedAtNs\", \"recordedSignals\" FROM recording_sessions WHERE \"sessionIp\"=?")) {
            query.setString(1, session.ip);
            try (ResultSet rows = query.executeQuery()) {
                RecordingSession recording = session.recordingSession;
                boolean hasSavedRecording = rows.next();
                if (hasSavedRecording) {
                    recording = new RecordingSession(UUID.fromString(rows.getString(1)));
                    recording.recording = rows.getBoolean(2);
                    recording.startedAtNs = rows.getLong(3);
                    try (ObjectInputStream input = new ObjectInputStream(new ByteArrayInputStream(rows.getBytes(4)))) {
                        Object payload = input.readObject();
                        if (!(payload instanceof ArrayList<?>)) throw new IOException("Invalid recorded signals payload");
                        for (Object value : (ArrayList<?>) payload) {
                            if (!(value instanceof DBValue)) throw new IOException("Invalid recorded signal");
                            recording.recordedSignals.add((DBValue) value);
                        }
                    }
                }
                recording.rebuildReadAddresses();
                session.recordingSession = recording;
                // Session.refresh uses observingList to republish the recording read addresses.
                if (hasSavedRecording) session.updateObservingValues(recording.recordedSignals);
            }
        }
    }

    public synchronized void deleteSession(String ip) throws SQLException {
        try (Connection connection = database.openConnection();
             PreparedStatement delete = connection.prepareStatement("DELETE FROM sessions WHERE \"sessionIp\" = ?")) {
            delete.setString(1, ip);
            delete.executeUpdate();
        }
        manager.removeSession(ip);
    }

    private void saveDiscovery(Connection connection, Session session) throws SQLException, IOException {
        S7CommPlusPacket root = session.rootObject;
        if (root == null || !root.addressBookFinished || !root.addressBookCompiled) return;
        String hash = session.schemaHash;
        String deviceRevision = root.getDeviceDataRevision();
        try (PreparedStatement query = connection.prepareStatement("SELECT \"sessionHash\", \"deviceRevision\", \"compiledVersion\", (\"compiledPrograms\" IS NOT NULL) FROM session_discovery WHERE \"sessionIp\" = ?")) {
            query.setString(1, session.ip);
            try (ResultSet rows = query.executeQuery()) {
                if (rows.next() && hash.equals(rows.getString(1)) && deviceRevision.equals(rows.getString(2))
                    && rows.getInt(3) == COMPILED_PROGRAM_CACHE_VERSION && rows.getBoolean(4)
                    && !session.isCompiledProgramCacheDirty()) return;
            }
        }
        long started = System.nanoTime();
        ArrayList<ProgramNode> programs = session.programNodes;
        byte[] compiled = compressPrograms(programs);
        byte[] payload = compressDiscovery(root);
        // Publish both snapshots atomically so their hashes agree on restoration.
        boolean autoCommit = connection.getAutoCommit();
        if (!autoCommit) throw new SQLException("Discovery persistence requires an auto-commit connection");
        connection.setAutoCommit(false);
        try {
            synchronized (session) {
                if (session.rootObject != root || !hash.equals(session.schemaHash) || session.programNodes != programs) return;
                try (PreparedStatement update = connection.prepareStatement("UPDATE sessions SET \"sessionHash\"=?, \"bytePayload\"=?, \"lastUpdateTime\"=CURRENT_TIMESTAMP WHERE \"sessionIp\"=?")) {
                    update.setString(1, hash);
                    update.setBytes(2, serialize(session));
                    update.setString(3, session.ip);
                    update.executeUpdate();
                }
            }
            try (PreparedStatement update = connection.prepareStatement("INSERT INTO session_discovery (\"sessionIp\", \"sessionHash\", \"gzipPayload\", \"deviceRevision\", \"compiledPrograms\", \"compiledVersion\") VALUES (?, ?, ?, ?, ?, ?) ON CONFLICT (\"sessionIp\") DO UPDATE SET \"sessionHash\"=EXCLUDED.\"sessionHash\", \"gzipPayload\"=EXCLUDED.\"gzipPayload\", \"deviceRevision\"=EXCLUDED.\"deviceRevision\", \"compiledPrograms\"=EXCLUDED.\"compiledPrograms\", \"compiledVersion\"=EXCLUDED.\"compiledVersion\", \"lastUpdateTime\"=CURRENT_TIMESTAMP")) {
                update.setString(1, session.ip);
                update.setString(2, hash);
                update.setBytes(3, payload);
                update.setString(4, deviceRevision);
                update.setBytes(5, compiled);
                update.setInt(6, COMPILED_PROGRAM_CACHE_VERSION);
                update.executeUpdate();
            }
            connection.commit();
            session.markCompiledProgramsSaved(programs);
            System.out.println("Saved discovery for " + session.ip + ": " + payload.length
                + " compressed bytes in " + ((System.nanoTime() - started) / 1_000_000) + " ms");
        } finally {
            connection.rollback();
            connection.setAutoCommit(autoCommit);
        }
    }

    private void restoreDiscovery(Connection connection, Session session) throws SQLException {
        try (PreparedStatement query = connection.prepareStatement("SELECT \"sessionHash\", \"gzipPayload\", \"compiledPrograms\", \"compiledVersion\" FROM session_discovery WHERE \"sessionIp\"=?")) {
            query.setString(1, session.ip);
            try (ResultSet rows = query.executeQuery()) {
                if (rows.next() && session.schemaHash.equals(rows.getString(1))) {
                    try {
                        session.rootObject = decompressDiscovery(rows.getBytes(2));
                        session.rootObject.addressBookCompiled = false;
                        boolean restored = false;
                        if (rows.getInt(4) == COMPILED_PROGRAM_CACHE_VERSION) {
                            try {
                                SessionManager.restoreCompiledDiscovery(session, decompressPrograms(rows.getBytes(3)));
                                restored = true;
                            } catch (IOException | ClassNotFoundException | RuntimeException invalidCache) {
                                System.err.println("Rebuilding compiled programs for " + session.ip + ": " + invalidCache.getMessage());
                            }
                        }
                        if (!restored) SessionManager.compileDiscovery(session);
                    }
                    catch (IOException | ClassNotFoundException | RuntimeException e) {
                        // Leave the session unready so an incomplete restore cannot be exported as complete.
                        session.rootObject = null;
                        System.err.println("Cannot restore discovery for " + session.ip + ": " + e.getMessage());
                    }
                }
            }
        }
    }

    public static byte[] compressPrograms(ArrayList<ProgramNode> programs) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ObjectOutputStream output = new ObjectOutputStream(new GZIPOutputStream(bytes))) { output.writeObject(programs); }
        return bytes.toByteArray();
    }

    public static ArrayList<ProgramNode> decompressPrograms(byte[] bytes) throws IOException, ClassNotFoundException {
        if (bytes == null) throw new IOException("Missing compiled program cache");
        try (ObjectInputStream input = new ObjectInputStream(new GZIPInputStream(new ByteArrayInputStream(bytes)))) {
            Object value = input.readObject();
            if (!(value instanceof ArrayList<?>)) throw new IOException("Invalid compiled program cache");
            ArrayList<ProgramNode> programs = new ArrayList<>();
            for (Object entry : (ArrayList<?>)value) {
                if (!(entry instanceof ProgramNode)) throw new IOException("Invalid compiled program entry");
                programs.add((ProgramNode)entry);
            }
            return programs;
        }
    }

    public static byte[] compressDiscovery(S7CommPlusPacket root) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ObjectOutputStream output = new ObjectOutputStream(new GZIPOutputStream(bytes))) {
            output.writeObject(root);
        }
        return bytes.toByteArray();
    }

    public static S7CommPlusPacket decompressDiscovery(byte[] bytes) throws IOException, ClassNotFoundException {
        try (ObjectInputStream input = new ObjectInputStream(new GZIPInputStream(new ByteArrayInputStream(bytes)))) {
            Object root = input.readObject();
            if (!(root instanceof S7CommPlusPacket)) throw new IOException("Invalid discovery payload");
            return (S7CommPlusPacket) root;
        }
    }

    public static byte[] serialize(Session session) throws IOException {
        synchronized (session) {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (ObjectOutputStream output = new ObjectOutputStream(bytes)) { output.writeObject(session); }
            return bytes.toByteArray();
        }
    }

    public static Session deserialize(byte[] bytes) throws IOException, ClassNotFoundException {
        if (bytes == null) throw new IOException("Missing session payload");
        try (ObjectInputStream input = new ObjectInputStream(new ByteArrayInputStream(bytes))) {
            Object value = input.readObject();
            if (!(value instanceof Session)) throw new IOException("Payload is not a Session");
            return (Session) value;
        }
    }

    private static void report(Exception e) {
        System.err.println("Session persistence failed; retrying in five seconds: " + e.getMessage());
    }

    @Override public void close() { worker.shutdownNow(); }
}
