package djera.control.dbstorage;

import java.io.*;
import java.sql.*;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import djera.session.manager.Session;
import djera.session.manager.SessionManager;

/** Insert-only session snapshots, keyed by IP. Owned and closed by Line. */
public final class SessionStore implements AutoCloseable {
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

    public void initialize(Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.executeUpdate("CREATE TABLE IF NOT EXISTS sessions ("
                + "\"sessionIp\" TEXT PRIMARY KEY, \"sessionHash\" TEXT NOT NULL, \"bytePayload\" BYTEA NOT NULL)");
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
                    manager.restoreSession(session);
                } catch (IOException | ClassNotFoundException | RuntimeException e) {
                    System.err.println("Cannot restore stored session " + ip + ": " + e.getMessage());
                }
            }
        }
    }

    public void saveMissing(Connection connection) throws SQLException {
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
                    synchronized (session) {
                        if (existing.contains(session.ip)) continue;
                        insert.setString(1, session.ip);
                        insert.setString(2, session.schemaHash);
                        insert.setBytes(3, serialize(session));
                    }
                    insert.executeUpdate();
                } catch (IOException e) {
                    System.err.println("Cannot save session " + session.ip + ": " + e.getMessage());
                }
            }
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
