package djera.analyzer.monolith.ten;

final class LittleEndian {
    private LittleEndian() {}

    static int[] toIntArray(byte[] source) {
        if ((source.length & 3) != 0) {
            throw new IllegalArgumentException("Byte array length must be divisible by 4");
        }
        int[] result = new int[source.length / Integer.BYTES];
        for (int i = 0; i < result.length; i++) {
            int offset = i * Integer.BYTES;
            result[i] = (source[offset] & 0xff)
                    | ((source[offset + 1] & 0xff) << 8)
                    | ((source[offset + 2] & 0xff) << 16)
                    | ((source[offset + 3] & 0xff) << 24);
        }
        return result;
    }

    static void writeIntArray(int[] source, byte[] destination) {
        if (destination.length < source.length * Integer.BYTES) {
            throw new IllegalArgumentException("Destination is too small");
        }
        for (int i = 0; i < source.length; i++) {
            int offset = i * Integer.BYTES;
            int value = source[i];
            destination[offset] = (byte) value;
            destination[offset + 1] = (byte) (value >>> 8);
            destination[offset + 2] = (byte) (value >>> 16);
            destination[offset + 3] = (byte) (value >>> 24);
        }
    }
}
