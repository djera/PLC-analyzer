package djera.analyzer.monolith;

public final class MonolithBufferSizes {

    private static final int[] SOURCE_SIZES = {
        0x12 * Integer.BYTES,
        0x12 * Integer.BYTES,
        0x2A * Integer.BYTES,
        0x24 * Integer.BYTES,
        0x36 * Integer.BYTES,
        0x36 * Integer.BYTES,
        0x18 * Integer.BYTES,
        0x12 * Integer.BYTES,
        0xC5 * Integer.BYTES,
        0x12 * Integer.BYTES,
        0x1E * Integer.BYTES
    };

    private static final int[] DESTINATION_SIZES = {
        0x12 * Integer.BYTES,
        0x05 * Integer.BYTES,
        0x24 * Integer.BYTES,
        0x12 * Integer.BYTES,
        0x0C * Integer.BYTES,
        0x24 * Integer.BYTES,
        0x24 * Integer.BYTES,
        0x0F * Integer.BYTES,
        0x06 * Integer.BYTES,
        0xC0 * Integer.BYTES,
        0x05 * Integer.BYTES
    };

    private MonolithBufferSizes() {
        // Utility class.
    }

    public static int getSourceBufferSize(int monolithIndex) {
        validateIndex(monolithIndex);
        return SOURCE_SIZES[monolithIndex - 1];
    }

    public static int getDestinationBufferSize(int monolithIndex) {
        validateIndex(monolithIndex);
        return DESTINATION_SIZES[monolithIndex - 1];
    }

    private static void validateIndex(int monolithIndex) {
        if (monolithIndex < 1 || monolithIndex > SOURCE_SIZES.length) {
            throw new IllegalArgumentException(
                    "Monolith index must be between 1 and " + SOURCE_SIZES.length + ", received " + monolithIndex
            );
        }
    }
}