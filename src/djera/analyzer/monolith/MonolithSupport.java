package djera.analyzer.monolith;

final class MonolithSupport {
    private MonolithSupport() { }

    static void checkBuffers(int index, byte[] destination, byte[] source) {
        requireLength(destination, MonolithBufferSizes.getDestinationBufferSize(index), "destination");
        requireLength(source, MonolithBufferSizes.getSourceBufferSize(index), "source");
    }

    static void requireLength(byte[] value, int required, String name) {
        if (value == null || value.length < required) {
            throw new IllegalArgumentException(name + " must contain at least " + required + " bytes");
        }
    }

    static byte[] join(int index, Object... parts) {
        byte[] result = new byte[MonolithBufferSizes.getSourceBufferSize(index)];
        int destinationOffset = 0;
        for (int i = 0; i < parts.length; i += 2) {
            byte[] source = (byte[]) parts[i];
            int length = (Integer) parts[i + 1];
            requireLength(source, length, "source" + (i / 2 + 1));
            System.arraycopy(source, 0, result, destinationOffset, length);
            destinationOffset += length;
        }
        return result;
    }

    static void copy(byte[] source, int sourceOffset, byte[] destination,
            int length, String destinationName) {
        requireLength(destination, length, destinationName);
        System.arraycopy(source, sourceOffset, destination, 0, length);
    }
}
