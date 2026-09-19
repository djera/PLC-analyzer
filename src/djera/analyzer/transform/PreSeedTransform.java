package djera.analyzer.transform;

import djera.analyzer.monolith.Monolith9;
import djera.analyzer.monolith.MonolithBufferSizes;

public final class PreSeedTransform {
    public static final int SOURCE_SIZE = 0x18;
    public static final int DESTINATION_SIZE = 0x3c;
    private static final int[] MAGIC = { 0x4f5bb379, 0x90ba725f, 0x36a4d7bb };
    private PreSeedTransform() {}

    public static void execute(byte[] destination, byte[] source) {
        TransformSupport.require(destination, DESTINATION_SIZE, "destination");
        TransformSupport.require(source, SOURCE_SIZE, "source");
        byte[] work = new byte[0xc5 * 4];
        for (int i = 0; i < Transform1Data.DATA.length; i++) TransformSupport.putInt(work, i * 4, Transform1Data.DATA[i]);
        for (int i = 0; i < MAGIC.length; i++) TransformSupport.putInt(work, (0xc2 + i) * 4, MAGIC[i]);
        byte[] monolithResult = new byte[MonolithBufferSizes.getDestinationBufferSize(9)];
        for (int i = 0; i < 3; ++i) {
            TransformSupport.putInt(work, 0xc0 * 4, TransformSupport.getInt(source, i * 8));
            TransformSupport.putInt(work, 0xc1 * 4, TransformSupport.getInt(source, i * 8 + 4));
            Monolith9.execute(monolithResult, work);
            System.arraycopy(monolithResult, 0, destination, i * 24, i < 2 ? 24 : 12);
        }
    }
}
