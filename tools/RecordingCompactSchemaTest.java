package djera.control.dbstorage;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.UUID;

/** Legacy fixture and compatibility entry point for the current chunk migration checks. */
public final class RecordingCompactSchemaTest {
    private static final UUID FIRST = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID SECOND = UUID.fromString("00000000-0000-0000-0000-000000000002");
    private static final UUID PRODUCER = UUID.fromString("00000000-0000-0000-0000-000000000003");
    private static void sql(Connection connection, String sql) throws SQLException {
        try (Statement query = connection.createStatement()) { query.execute(sql); }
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
    public static void main(String[] args) throws Exception {
        if (args.length != 2) throw new IllegalArgumentException("Supply disposable PostgreSQL port and empty database");
        RecordingChunkTest.main(new String[]{args[0], args[1], "migration"});
    }
}
