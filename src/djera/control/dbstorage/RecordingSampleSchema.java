package djera.control.dbstorage;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;

/** Raw chunk initialization and migration from either legacy row schema commit atomically. */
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
            RecordingChunkStore.create(connection);
            if (hasColumn(connection, "samples", "sample_seq")) {
                System.out.println("Migrating raw samples to lossless chunks; the source table is locked until the atomic replacement completes");
                sql.execute("LOCK TABLE samples IN ACCESS EXCLUSIVE MODE");
                try (ResultSet existing = sql.executeQuery("SELECT EXISTS(SELECT 1 FROM sample_chunks)")) {
                    existing.next();
                    if (existing.getBoolean(1)) throw new SQLException("Both raw samples and populated chunks exist; refusing an ambiguous migration");
                }
                boolean legacyIds = hasColumn(connection, "samples", "recording_uuid");
                boolean legacyBool = hasColumn(connection, "samples", "bool_value");
                sql.executeUpdate("ALTER TABLE samples ADD COLUMN IF NOT EXISTS integer_value NUMERIC(20,0)");
                if (legacyIds) sql.executeUpdate("INSERT INTO recording_producers(recording_uuid,producer_uuid) SELECT DISTINCT recording_uuid,producer_uuid FROM samples WHERE true ON CONFLICT DO NOTHING");
                String integers = legacyBool ? "COALESCE(s.integer_value,CASE WHEN s.bool_value THEN 1 WHEN NOT s.bool_value THEN 0 END)" : "s.integer_value";
                String producer = legacyIds ? "p.producer_id" : "s.producer_id";
                String source = "SELECT s.signal_id,s.timestamp_ns," + producer + ",s.sample_seq," + integers + ",s.real_value,s.text_value FROM samples s "
                    + (legacyIds ? "JOIN recording_producers p ON p.recording_uuid=s.recording_uuid AND p.producer_uuid=s.producer_uuid " : "")
                    + "ORDER BY " + producer + ",s.sample_seq,s.timestamp_ns";
                long count = 0;
                try (PreparedStatement read = connection.prepareStatement(source)) {
                    read.setFetchSize(2048);
                    try (ResultSet rows = read.executeQuery()) {
                        ArrayList<RecordingChunkCodec.Row> block = new ArrayList<>();
                        RecordingChunkStore.Key key = null;
                        while (rows.next()) {
                            RecordingChunkCodec.Row row = RecordingChunkCodec.Row.fromSql(rows);
                            RecordingChunkStore.Key next = new RecordingChunkStore.Key(row);
                            if (key != null && (key.producer != next.producer || key.sequence != next.sequence)) {
                                RecordingChunkStore.migrate(connection, block); block.clear();
                            }
                            block.add(row); key = next; count++;
                            if (block.size() > 1_000_000) throw new SQLException("Legacy sequence block exceeds bounded migration size");
                        }
                        RecordingChunkStore.migrate(connection, block);
                    }
                }
                // No CASCADE: unexpected dependencies abort migration and retain the original table.
                sql.executeUpdate("DROP TABLE samples");
                System.out.println("Encoded " + count + " raw samples into lossless recording chunks");
            }
            RecordingChunkStore.indexes(connection);
            connection.commit();
        } catch (SQLException | RuntimeException failure) {
            try { connection.rollback(); } catch (SQLException rollback) { failure.addSuppressed(rollback); }
            throw failure;
        } finally {
            connection.setAutoCommit(true);
            connection.setNetworkTimeout(Runnable::run, networkTimeout);
        }
    }

    private static boolean hasColumn(Connection connection, String table, String column) throws SQLException {
        try (PreparedStatement query = connection.prepareStatement("SELECT EXISTS(SELECT 1 FROM pg_attribute WHERE attrelid=to_regclass(?) AND attname=? AND NOT attisdropped)")) {
            query.setString(1, table); query.setString(2, column);
            try (ResultSet row = query.executeQuery()) { row.next(); return row.getBoolean(1); }
        }
    }
}
