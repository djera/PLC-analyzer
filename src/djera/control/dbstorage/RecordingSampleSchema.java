package djera.control.dbstorage;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

/** Compact raw samples; initialization and the legacy-table replacement commit atomically. */
final class RecordingSampleSchema {
    private RecordingSampleSchema() { }

    static void initialize(Connection connection) throws SQLException {
        if (!connection.getAutoCommit()) throw new SQLException("Raw sample migration needs an auto-commit connection");
        int networkTimeout = connection.getNetworkTimeout();
        // Existing recordings can be large: the ordinary ten-second socket timeout cannot cover migration.
        connection.setNetworkTimeout(Runnable::run, 0);
        connection.setAutoCommit(false);
        try (Statement sql = connection.createStatement()) {
            sql.execute("SELECT pg_advisory_xact_lock(7248312901452)");
            sql.executeUpdate("CREATE TABLE IF NOT EXISTS recording_producers (producer_id BIGSERIAL PRIMARY KEY, recording_uuid UUID NOT NULL REFERENCES recordings(recording_uuid), producer_uuid UUID NOT NULL, UNIQUE(recording_uuid,producer_uuid))");
            if (hasColumn(connection, "samples", "recording_uuid")) {
                System.out.println("Migrating raw samples to compact producer IDs; existing samples are locked until the atomic table replacement completes");
                sql.execute("LOCK TABLE samples IN ACCESS EXCLUSIVE MODE");
                sql.executeUpdate("ALTER TABLE samples ADD COLUMN IF NOT EXISTS integer_value NUMERIC(20,0)");
                boolean legacyBool = hasColumn(connection, "samples", "bool_value");
                sql.executeUpdate("INSERT INTO recording_producers(recording_uuid,producer_uuid) SELECT DISTINCT recording_uuid,producer_uuid FROM samples WHERE true ON CONFLICT DO NOTHING");
                sql.executeUpdate(createTable("samples_compact"));
                String integers = legacyBool ? "COALESCE(s.integer_value,CASE WHEN s.bool_value THEN 1 WHEN NOT s.bool_value THEN 0 END)" : "s.integer_value";
                long rows = sql.executeLargeUpdate("INSERT INTO samples_compact(signal_id,timestamp_ns,producer_id,sample_seq,integer_value,real_value,text_value) "
                    + "SELECT s.signal_id,s.timestamp_ns,p.producer_id,s.sample_seq," + integers + ",s.real_value,s.text_value "
                    + "FROM samples s JOIN recording_producers p ON p.recording_uuid=s.recording_uuid AND p.producer_uuid=s.producer_uuid");
                sql.executeUpdate("ALTER TABLE samples RENAME TO samples_legacy");
                sql.executeUpdate("ALTER TABLE samples_compact RENAME TO samples");
                // No CASCADE: unexpected external dependencies abort migration instead of being deleted.
                sql.executeUpdate("DROP TABLE samples_legacy");
                sql.executeUpdate("ALTER TABLE samples RENAME CONSTRAINT samples_compact_pkey TO samples_pkey");
                sql.executeUpdate("CREATE INDEX samples_signal_time ON samples(signal_id,timestamp_ns)");
                sql.execute("ANALYZE samples");
                System.out.println("Migrated " + rows + " raw samples to compact storage");
            } else {
                sql.executeUpdate(createTable("samples").replace("CREATE TABLE ", "CREATE TABLE IF NOT EXISTS "));
                sql.executeUpdate("CREATE INDEX IF NOT EXISTS samples_signal_time ON samples(signal_id,timestamp_ns)");
            }
            connection.commit();
        } catch (SQLException | RuntimeException failure) {
            try { connection.rollback(); } catch (SQLException rollback) { failure.addSuppressed(rollback); }
            throw failure;
        } finally {
            connection.setAutoCommit(true);
            connection.setNetworkTimeout(Runnable::run, networkTimeout);
        }
    }

    private static String createTable(String name) {
        return "CREATE TABLE " + name + " (signal_id BIGINT NOT NULL REFERENCES recording_signals(signal_id), "
            + "timestamp_ns BIGINT NOT NULL, producer_id BIGINT NOT NULL REFERENCES recording_producers(producer_id), "
            + "sample_seq BIGINT NOT NULL, integer_value NUMERIC(20,0), real_value DOUBLE PRECISION, text_value TEXT, "
            + "PRIMARY KEY(producer_id,sample_seq,timestamp_ns))";
    }

    private static boolean hasColumn(Connection connection, String table, String column) throws SQLException {
        try (PreparedStatement query = connection.prepareStatement("SELECT EXISTS(SELECT 1 FROM pg_attribute WHERE attrelid=to_regclass(?) AND attname=? AND NOT attisdropped)")) {
            query.setString(1, table); query.setString(2, column);
            try (ResultSet row = query.executeQuery()) { row.next(); return row.getBoolean(1); }
        }
    }
}
