package djera.analyzer.transform;

import java.util.Arrays;

public final class LutGenerator {
    public static final int SOURCE_SIZE = 0x10;
    public static final int DESTINATION_SIZE = 0x1000;
    private LutGenerator() {}

    public static void execute(byte[] destination, byte[] source) {
        TransformSupport.require(destination, DESTINATION_SIZE, "destination");
        TransformSupport.require(source, SOURCE_SIZE, "source");
        Arrays.fill(destination, 0, 16, (byte) 0);
        System.arraycopy(source, 0, destination, 16, 16);
        for (int i = 1; i < 128; i *= 2) {
            long low = TransformSupport.getLong(destination, i * 16);
            long high = TransformSupport.getLong(destination, i * 16 + 8);
            long productLow = low << 1;
            long productHigh = high << 1 | low >>> 63;
            if ((high >>> 63) != 0) productLow ^= 0x0000000100008005L;
            int productIndex = i * 2;
            TransformSupport.putLong(destination, productIndex * 16, productLow);
            TransformSupport.putLong(destination, productIndex * 16 + 8, productHigh);
            for (int j = 1; j < productIndex; ++j) {
                TransformSupport.putLong(destination, (productIndex + j) * 16,
                        TransformSupport.getLong(destination, j * 16) ^ productLow);
                TransformSupport.putLong(destination, (productIndex + j) * 16 + 8,
                        TransformSupport.getLong(destination, j * 16 + 8) ^ productHigh);
            }
        }
    }
}
