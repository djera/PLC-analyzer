package djera.analyzer.transform;

public final class ChecksumTransform {
    public static final int KEY_SIZE = 0x10;
    public static final int DESTINATION_SIZE = 0x10;
    public static final int LOOKUP_TABLE_SIZE = LutGenerator.DESTINATION_SIZE;
    
    private ChecksumTransform() {}

    public static void execute(byte[] destination, byte[] key, byte[] lookupTable) {
        TransformSupport.require(destination, DESTINATION_SIZE, "destination");
        TransformSupport.require(key, KEY_SIZE, "key");
        TransformSupport.require(lookupTable, LOOKUP_TABLE_SIZE, "lookupTable");
        int[] work = new int[8];
        int[] keyWords = new int[4];
        for (int i = 0; i < 4; i++) keyWords[i] = TransformSupport.getInt(key, i * 4);
        for (int shift = 0x18; shift > 0; shift -= 8) {
            for (int j = 0; j < 4; ++j) xor128(work, j, lookupTable, ((keyWords[j] >>> shift) & 0xff) << 4);
            for (int j = 7; j >= 1; --j) work[j] = work[j - 1] >>> 24 | work[j] << 8;
            work[0] <<= 8;
        }
        for (int i = 0; i < 4; ++i) xor128(work, i, lookupTable, (keyWords[i] & 0xff) << 4);
        int temp = (work[7] >>> 13 ^ work[7]) >>> 17 ^ work[4] ^ work[7];
        TransformSupport.putInt(destination, 0, (temp << 13 ^ temp) << 2 ^ work[0] ^ temp);
        TransformSupport.putInt(destination, 4, (temp >>> 13 ^ temp) >>> 17
                ^ (work[5] << 13 ^ work[5]) << 2 ^ work[1] ^ temp ^ work[5]);
        TransformSupport.putInt(destination, 8, (work[5] >>> 13 ^ work[5]) >>> 17
                ^ (work[6] << 13 ^ work[6]) << 2 ^ work[2] ^ work[5] ^ work[6]);
        TransformSupport.putInt(destination, 12, (work[6] >>> 13 ^ work[6]) >>> 17
                ^ (work[7] << 13 ^ work[7]) << 2 ^ work[3] ^ work[6] ^ work[7]);
    }

    private static void xor128(int[] destination, int destinationOffset, byte[] source, int sourceOffset) {
        for (int i = 0; i < 4; i++) destination[destinationOffset + i] ^= TransformSupport.getInt(source, sourceOffset + i * 4);
    }
}
