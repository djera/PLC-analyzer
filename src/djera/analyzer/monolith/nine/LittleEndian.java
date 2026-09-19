package djera.analyzer.monolith.nine;

final class LittleEndian {

    private LittleEndian() {
    }

    static int[] toIntArray(byte[] source) {
        if (source == null) {
            throw new IllegalArgumentException("source cannot be null");
        }
        if ((source.length & 3) != 0) {
            throw new IllegalArgumentException("source length must be divisible by 4");
        }

        int[] result = new int[source.length / Integer.BYTES];
        for (int i = 0; i < result.length; i++) {
            int offset = i * Integer.BYTES;
            result[i] = (source[offset] & 0xFF) | ((source[offset + 1] & 0xFF) << 8) | ((source[offset + 2] & 0xFF) << 16) | ((source[offset + 3] & 0xFF) << 24);
        }
        return result;
    }

    static void writeInts(byte[] destination, int[] source) {
        if (destination == null || source == null) {
            throw new IllegalArgumentException("destination and source cannot be null");
        }
        if (destination.length < source.length * Integer.BYTES) {
            throw new IllegalArgumentException("destination is too small");
        }

        for (int i = 0; i < source.length; i++) {
            int value = source[i];
            int offset = i * Integer.BYTES;
            destination[offset] = (byte) value;
            destination[offset + 1] = (byte) (value >>> 8);
            destination[offset + 2] = (byte) (value >>> 16);
            destination[offset + 3] = (byte) (value >>> 24);
        }
    }
}
