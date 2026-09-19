import java.io.FileInputStream;
import java.sql.*;
import java.util.*;
import ledinek.control.storage.*;
import ledinek.session.manager.*;
import ledinek.iba.models.*;

public class SessionStoreSmokeTest {
    private static void check(boolean value) { if (!value) throw new AssertionError(); }

    public static void main(String[] args) throws Exception {
        Properties config = new Properties();
        try (FileInputStream input = new FileInputStream("resources/application.properties")) { config.load(input); }
        PostgresDatabase database = new PostgresDatabase(config);
        database.initialize();
        SessionManager source = new SessionManager(null);
        Session original = new Session("Stored PLC", "192.0.2.1", (short) 5);
        DBValue value = new DBValue();
        value.name = "Speed"; value.type = DBValue.DBValueType.REAL;
        value.lid = new long[]{1, 2}; value.relationId = 123;
        value.memAddress = DBValue.addressKey(value.relationId, value.lid);
        value.readable = true; value.controllerArea = true;
        DBValue structure = new DBValue();
        structure.name = "Data"; structure.type = DBValue.DBValueType.STRUCT;
        structure.children.add(value);
        original.updateDbList(new ArrayList<>(Arrays.asList(new DataBlock(1, "DB1", new ArrayList<>(Arrays.asList(structure)), 123))));
        original.updateObservingValues(new ArrayList<>(Arrays.asList(value)));
        original.recordingSession.start();
        original.running = original.connected = true;
        original.connectionState = "CONNECTED";
        source.restoreSession(original);

        // A temporary table shadows the real sessions table. No fixture rows persist.
        try (Connection connection = database.openConnection(); Statement sql = connection.createStatement();
             SessionStore store = new SessionStore(database, source)) {
            sql.executeUpdate("CREATE TEMP TABLE sessions (\"sessionIp\" TEXT PRIMARY KEY, \"sessionHash\" TEXT NOT NULL, \"bytePayload\" BYTEA NOT NULL)");
            store.initialize(connection);
            store.saveMissing(connection);
            original.name = "Changed after first save";
            store.saveMissing(connection);
            try (ResultSet rows = sql.executeQuery("SELECT count(*) FROM sessions")) { rows.next(); check(rows.getInt(1) == 1); }

            SessionManager restoredManager = new SessionManager(null);
            try (SessionStore reader = new SessionStore(database, restoredManager)) {
                reader.initialize(connection);
                Session restored = restoredManager.getSession("192.0.2.1");
                check(restored != null && "Stored PLC".equals(restored.name));
                check(!restored.connected && !restored.running && "NO_CONNECTION".equals(restored.connectionState));
                check(!restored.recordingSession.recording && restored.getConnection() == null);
                check(restored.schemaHash.equals(original.schemaHash));
                check(restored.observingHash.equals(original.observingHash));
                check(restored.observingList.get(0).controllerArea);
                java.lang.reflect.Field field = Session.class.getDeclaredField("flatList");
                field.setAccessible(true);
                check(((Map<?, ?>) field.get(restored)).containsKey(value.memAddress));
                restored.name = "Already loaded";
                reader.initialize(connection);
                check("Already loaded".equals(restoredManager.getSession(restored.ip).name));
                sql.executeUpdate("INSERT INTO sessions VALUES ('192.0.2.2', 'invalid', decode('000102', 'hex'))");
                reader.initialize(connection); // One corrupt row must not prevent restoration.
                check(restoredManager.snapshotSessions().size() == 1);
            }
        }

        // Create the real table and verify existing rows can be read without starting PLCs.
        try (Connection connection = database.openConnection();
             SessionStore store = new SessionStore(database, new SessionManager(null))) {
            store.initialize(connection);
        }
        System.out.println("SessionStore passed: insert-only, byte round-trip, runtime reset, nested address index, duplicate restore and corrupt-row isolation; liba.sessions is ready");
    }
}
