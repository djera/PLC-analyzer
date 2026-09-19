package djera.analyzer.transform;

public final class BigIntOperations {
    public static final int PREPARE_DESTINATION_SIZE = 20;
    public static final int PREPARE_SOURCE_SIZE = 24;
    public static final int FINALIZE_DESTINATION_SIZE = 24;
    public static final int FINALIZE_SOURCE_SIZE = 20;

    private BigIntOperations() {}

    public static void prepare(byte[] destination, byte[] source) {
        TransformSupport.require(destination, PREPARE_DESTINATION_SIZE, "destination");
        TransformSupport.require(source, PREPARE_SOURCE_SIZE, "source");
        int[] s = words(source, 6);
        int[] d = new int[5];
        int t0 = s[0];
        int t1 = (s[1] << 26) + (t0 >>> 2); d[0] = t1;
        t1 = (carry(t1, t0) >>> 2) + (s[1] >>> 6);
        t0 = s[2] * 0x400000 + t1; d[1] = t0;
        t1 = carry(t0, t1) + (s[2] >>> 10);
        t0 = s[3] * 0x40000 + t1; d[2] = t0;
        t1 = carry(t0, t1) + (s[3] >>> 14);
        t0 = s[4] * 0x4000 + t1; d[3] = t0;
        t1 = carry(t0, t1) + (s[4] >>> 18);
        t0 = s[5] * 0x400 + t1; d[4] = t0;
        t0 = (carry(t0, t1) + (s[5] >>> 22)) * 0x2f;
        if (t0 != 0) {
            d[0] += t0; d[1] += carry(d[0], t0);
            t0 = carry(d[1], carry(d[0], t0)); d[2] += t0;
            t0 = carry(d[2], t0); d[3] += t0;
            t0 = carry(d[3], t0); d[4] += t0;
            d[0] += carry(d[4], t0) * 0x2f;
        }
        writeWords(destination, d);
    }

    public static void finalizeValue(byte[] destination, byte[] source) {
        TransformSupport.require(destination, FINALIZE_DESTINATION_SIZE, "destination");
        if (source == null || source.length == 0) throw new IllegalArgumentException("source cannot be empty");
        byte[] real = new byte[FINALIZE_SOURCE_SIZE];
        System.arraycopy(source, 0, real, 0, Math.min(source.length, real.length));
        int[] s = words(real, 5);
        int[] d = new int[6];
        d[0] = (s[0] & 0x0fffffff) << 2;
        d[1] = (s[1] << 6 | s[0] >>> 26) & 0x3ffffffc;
        d[2] = (s[2] << 10 | s[1] >>> 22) & 0x3ffffffc;
        d[3] = (s[2] >>> 18 | s[3] << 14) & 0x3ffffffc;
        d[4] = (s[4] << 18 | s[3] >>> 14) & 0x3ffffffc;
        d[5] = s[4] >>> 10 & 0x003ffffc;
        writeWords(destination, d);
    }

    public static void prepareFinalize(byte[] value) {
        TransformSupport.require(value, FINALIZE_DESTINATION_SIZE, "destinationSource");
        byte[] prepared = new byte[PREPARE_DESTINATION_SIZE];
        prepare(prepared, value);
        finalizeValue(value, prepared);
    }

    public static void rotateRight30(byte[] value) {
        TransformSupport.require(value, 24, "destination");
        int[] d = words(value, 6);
        d[5] = d[4] >>> 30;
        for (int i = 4; i > 0; --i) d[i] = d[i - 1] >>> 30 | d[i] << 2;
        d[0] <<= 2;
        writeWords(value, d);
    }

    public static void rotateLeft31(byte[] value) {
        TransformSupport.require(value, 16, "destination");
        int[] d = words(value, 4);
        int first = d[0];
        for (int i = 0; i < 3; ++i) d[i] = d[i + 1] << 31 | d[i] >>> 1;
        d[3] = d[3] >>> 1 ^ -(first & 1) & 0xe1000000;
        writeWords(value, d);
    }

    private static int carry(int a, int b) { return Integer.compareUnsigned(a, b) < 0 ? 1 : 0; }
    private static int[] words(byte[] value, int count) {
        int[] result = new int[count];
        for (int i = 0; i < count; i++) result[i] = TransformSupport.getInt(value, i * 4);
        return result;
    }
    private static void writeWords(byte[] value, int[] words) {
        for (int i = 0; i < words.length; i++) TransformSupport.putInt(value, i * 4, words[i]);
    }
}
