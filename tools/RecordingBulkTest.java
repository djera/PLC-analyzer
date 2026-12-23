package djera.control.dbstorage;

/** Compatibility entry point; validates the current raw storage implementation. */
public final class RecordingBulkTest {
    public static void main(String[] args) throws Exception {
        if (args.length < 1 || args.length > 2) throw new IllegalArgumentException("Supply disposable PostgreSQL port and optional empty database");
        RecordingChunkTest.main(new String[]{args[0], args.length == 2 ? args[1] : "postgres", "bulk"});
    }
}
