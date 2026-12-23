package djera.control.dbstorage;

import djera.analyzer.models.DBValue;
import djera.session.manager.RecordingSession;
import djera.session.manager.SessionManager;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;

/** Integration test: supply a disposable local PostgreSQL port and an empty database. */
public final class RecordingCompactSchemaTest {
    private static final UUID FIRST = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID SECOND = UUID.fromString("00000000-0000-0000-0000-000000000002");
    private static final UUID PRODUCER = UUID.fromString("00000000-0000-0000-0000-000000000003");
    private static final long START_MS = 1_700_000_000_000L;
    private static void check(boolean value, String message) { if (!value) throw new AssertionError(message); }
    private static void sql(Connection connection, String sql) throws SQLException {
        try (Statement query = connection.createStatement()) { query.execute(sql); }
    }
    private static long scalar(Connection connection, String sql) throws SQLException {
        try (Statement query = connection.createStatement(); ResultSet row = query.executeQuery(sql)) { row.next(); return row.getLong(1); }
    }
    private static void legacy(Connection connection) throws SQLException {
        sql(connection, "CREATE TABLE recordings(recording_uuid UUID PRIMARY KEY,session_ip TEXT NOT NULL,started_at_ns BIGINT NOT NULL,stopped_at_ns BIGINT,recording BOOLEAN NOT NULL,sample_count BIGINT NOT NULL DEFAULT 0)");
        sql(connection, "CREATE TABLE recording_signals(signal_id BIGSERIAL PRIMARY KEY,recording_uuid UUID NOT NULL REFERENCES recordings(recording_uuid),mem_address TEXT NOT NULL,definition JSONB NOT NULL,min_value NUMERIC,max_value NUMERIC,UNIQUE(recording_uuid,mem_address),UNIQUE(recording_uuid,signal_id))");
        sql(connection, "CREATE TABLE samples(recording_uuid UUID NOT NULL,signal_id BIGINT NOT NULL,timestamp_ns BIGINT NOT NULL,producer_uuid UUID NOT NULL,sample_seq BIGINT NOT NULL,integer_value NUMERIC(20,0),real_value DOUBLE PRECISION,text_value TEXT,bool_value BOOLEAN,PRIMARY KEY(recording_uuid,producer_uuid,sample_seq,timestamp_ns),FOREIGN KEY(recording_uuid,signal_id) REFERENCES recording_signals(recording_uuid,signal_id))");
        sql(connection, "CREATE INDEX samples_recording_signal_time ON samples(recording_uuid,signal_id,timestamp_ns)");
        sql(connection, "INSERT INTO recordings(recording_uuid,session_ip,started_at_ns,recording,sample_count) VALUES ('" + FIRST + "','legacy',1700000000000000000,false,20001),('" + SECOND + "','legacy',1700000000000000000,false,3)");
        sql(connection, "INSERT INTO recording_signals(recording_uuid,mem_address,definition) VALUES ('" + FIRST + "','legacy-1','{}'),('" + SECOND + "','legacy-2','{}')");
        // Same sequence at different timestamps and the same producer across recordings were legal before migration.
        sql(connection, "INSERT INTO samples SELECT '" + FIRST + "',1,1700000000000000000+n*1000000::bigint,'" + PRODUCER + "',n/2+1,n,NULL,NULL,NULL FROM generate_series(0,19999) n");
        sql(connection, "INSERT INTO samples VALUES ('" + FIRST + "',1,1700000000020000000,'" + PRODUCER + "',50000,NULL,NULL,NULL,true)");
        sql(connection, "INSERT INTO samples SELECT '" + SECOND + "',2,1700000000000000000+n*1000000::bigint,'" + PRODUCER + "',n/2+1,NULL,1.25,NULL,NULL FROM generate_series(0,2) n");
        sql(connection, "SELECT setval(pg_get_serial_sequence('recording_signals','signal_id'),2)");
    }
    private static void invoke(Method method, Object target, Object... args) throws Exception {
        try { method.invoke(target, args); } catch (InvocationTargetException failure) { throw (Exception)failure.getCause(); }
    }
    private static RecordingSession replay(UUID recording, UUID producer, String address, long timestamp) throws Exception {
        RecordingSession result = new RecordingSession(recording); result.recording = true; result.startedAtNs = START_MS * 1_000_000L;
        Field field = RecordingSession.class.getDeclaredField("producerId"); field.setAccessible(true); field.set(result, producer);
        DBValue value = new DBValue(); value.memAddress = address; value.name = address; value.type = DBValue.DBValueType.DINT;
        value.lastUpdateTime = timestamp; value.actualValue = "42"; result.bufferSample("legacy", value); return result;
    }
    public static void main(String[] args) throws Exception {
        if (args.length != 2) throw new IllegalArgumentException("Supply disposable PostgreSQL port and empty test database");
        Properties settings = new Properties(); settings.setProperty("db-server", "127.0.0.1:" + Integer.parseInt(args[0]));
        settings.setProperty("db-database", args[1]); settings.setProperty("db-user", "bulk_test"); settings.setProperty("db-password", "");
        PostgresDatabase database = new PostgresDatabase(settings);
        Method initialize = RecordingWriter.class.getDeclaredMethod("initialize", Connection.class); initialize.setAccessible(true);
        Method write = RecordingWriter.class.getDeclaredMethod("writeBatch", Connection.class, String.class, RecordingSession.class); write.setAccessible(true);
        try (Connection connection = database.openConnection(); RecordingWriter writer = new RecordingWriter(database, new SessionManager(null))) {
            legacy(connection);
            long oldSize = scalar(connection, "SELECT pg_total_relation_size('samples')");
            long oldRow = scalar(connection, "SELECT avg(pg_column_size(s))::bigint FROM samples s");
            sql(connection, "CREATE TEMP TABLE original AS SELECT recording_uuid,signal_id,timestamp_ns,producer_uuid,sample_seq,COALESCE(integer_value,CASE WHEN bool_value THEN 1 WHEN NOT bool_value THEN 0 END) integer_value,real_value,text_value FROM samples");
            int timeout = connection.getNetworkTimeout();
            invoke(initialize, writer, connection);
            check(connection.getAutoCommit() && connection.getNetworkTimeout() == timeout, "Migration restores connection settings");
            check(scalar(connection, "SELECT count(*) FROM information_schema.columns WHERE table_schema='public' AND table_name='samples'") == 7, "Seven compact raw columns");
            check(scalar(connection, "SELECT count(*) FROM information_schema.columns WHERE table_schema='public' AND table_name='samples' AND data_type='uuid'") == 0, "No UUIDs in raw samples");
            check(scalar(connection, "SELECT count(*) FROM recording_producers") == 2, "Producer pair normalized once per recording");
            String migrated = "SELECT r.recording_uuid,s.signal_id,s.timestamp_ns,p.producer_uuid,s.sample_seq,s.integer_value,s.real_value,s.text_value FROM samples s JOIN recording_signals r USING(signal_id) JOIN recording_producers p USING(producer_id)";
            check(scalar(connection, "SELECT count(*) FROM ((SELECT * FROM original EXCEPT ALL " + migrated + ") UNION ALL (" + migrated + " EXCEPT ALL SELECT * FROM original)) differences") == 0, "Every legacy sample and typed value is preserved exactly");
            long newSize = scalar(connection, "SELECT pg_total_relation_size('samples')");
            long newRow = scalar(connection, "SELECT avg(pg_column_size(s))::bigint FROM samples s");
            check(newRow <= oldRow - 24 && newSize < oldSize, "Table copy physically reclaims old UUID columns and indexes");
            invoke(initialize, writer, connection);
            check(scalar(connection, "SELECT count(*) FROM samples") == 20_004 && scalar(connection, "SELECT count(*) FROM recording_producers") == 2, "Repeated initialization is idempotent");
            Map<String, Object> raw = writer.getSignalData(FIRST, "legacy-1", START_MS, START_MS + 3, 16);
            check(((List<?>)raw.get("points")).size() == 3 && ((Number)raw.get("resolutionMs")).longValue() == 0, "Raw reader uses compact signal/time index");
            check(((List<?>)writer.getSignalData(SECOND, "legacy-2", START_MS, START_MS + 3, 16).get("points")).size() == 3, "Recording signal lookup remains scoped");
            check(((List<?>)writer.getSignalList(FIRST).get(0).get("rawData")).size() == 20_001, "Full raw signal export uses compact schema");
            Map<Long, RecordingRollups.Summary> rollups = RecordingRollups.aggregateRaw(connection, 1, START_MS * 1_000_000L, (START_MS + 21_000) * 1_000_000L, RecordingRollups.MINUTE_NS);
            check(rollups.values().stream().mapToLong(summary -> summary.count).sum() == 20_001, "Rollups preserve sample counts and numeric aggregation");
            long dirty = scalar(connection, "SELECT count(*) FROM recording_rollup_dirty");
            invoke(write, writer, connection, "legacy", replay(FIRST, PRODUCER, "legacy-1", START_MS));
            check(scalar(connection, "SELECT count(*) FROM samples") == 20_004 && scalar(connection, "SELECT count(*) FROM recording_rollup_dirty") == dirty, "Migrated retry identity deduplicates without rollup/count changes");
            invoke(write, writer, connection, "legacy", replay(SECOND, PRODUCER, "legacy-2", START_MS));
            check(scalar(connection, "SELECT count(*) FROM samples") == 20_004, "Same producer/sequence in another recording deduplicates independently");
            invoke(write, writer, connection, "legacy", replay(FIRST, PRODUCER, "legacy-1", START_MS + 30_000));
            invoke(write, writer, connection, "legacy", replay(FIRST, UUID.randomUUID(), "legacy-1", START_MS));
            check(scalar(connection, "SELECT count(*) FROM samples") == 20_006, "Different timestamps and new producers preserve distinct samples");
            check(scalar(connection, "SELECT sample_count FROM recordings WHERE recording_uuid='" + FIRST + "'") == 20_003, "Counts derive recording identity through signal_id");
            // A late failure must roll back both the data copy and the schema swap.
            sql(connection, "CREATE SCHEMA rollback_test"); sql(connection, "SET search_path=rollback_test");
            legacy(connection); sql(connection, "CREATE VIEW dependent_view AS SELECT recording_uuid FROM samples");
            try { RecordingSampleSchema.initialize(connection); throw new AssertionError("Expected protected view dependency to block migration"); }
            catch (SQLException expected) { }
            check(scalar(connection, "SELECT count(*) FROM samples") == 20_004, "Failed migration leaves legacy data intact");
            check(scalar(connection, "SELECT count(*) FROM information_schema.columns WHERE table_schema='rollback_test' AND table_name='samples' AND column_name='producer_uuid'") == 1, "Failed schema swap is rolled back");
            check(scalar(connection, "SELECT count(*) FROM pg_class WHERE oid=to_regclass('samples_compact')") == 0, "No partial replacement table survives rollback");
            sql(connection, "DROP VIEW dependent_view"); RecordingSampleSchema.initialize(connection);
            check(scalar(connection, "SELECT count(*) FROM samples") == 20_004, "Migration retries successfully after a late failure");
            sql(connection, "SET search_path=public");
            System.out.printf("PASS: migration, BOOL conversion, exact values, restart/idempotency, scoped readers, rollups, migrated retry identity, atomic rollback; raw row %d -> %d bytes; table/indexes %d -> %d bytes%n", oldRow, newRow, oldSize, newSize);
            // Exercise the synthetic generator and background rollup/backfill against the compact schema too.
            UUID synthetic = writer.createBooleanTestRecording();
            check(scalar(connection, "SELECT count(*) FROM samples s JOIN recording_signals r USING(signal_id) WHERE r.recording_uuid='" + synthetic + "'") == 1_000_000, "Synthetic recording writes compact producer references");
            Method backfill = RecordingRollups.class.getDeclaredMethod("backfill", Connection.class); backfill.setAccessible(true);
            try (RecordingRollups worker = new RecordingRollups(database, () -> true)) {
                connection.setAutoCommit(false);
                sql(connection, "INSERT INTO recording_rollup_progress(signal_id) SELECT signal_id FROM recording_signals ON CONFLICT DO NOTHING");
                invoke(backfill, worker, connection); connection.commit(); connection.setAutoCommit(true);
            }
            System.out.println("PASS: synthetic million-sample generation and compact rollup backfill");
        }
    }
}
