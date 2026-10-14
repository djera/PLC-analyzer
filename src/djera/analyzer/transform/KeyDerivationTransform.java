package djera.analyzer.transform;

import java.util.Arrays;

import djera.analyzer.monolith.Monolith10;
import djera.analyzer.monolith.Monolith9;
import djera.analyzer.monolith.MonolithBufferSizes;

public final class KeyDerivationTransform {
    public static final int SOURCE_SIZE = 0x3c;
    public static final int DESTINATION_SIZE = 0x30;
    private KeyDerivationTransform() {}

    public static void execute(byte[] destination, byte[] source) {
        TransformSupport.require(destination, DESTINATION_SIZE, "destination");
        TransformSupport.require(source, SOURCE_SIZE, "source");
        byte[] buffer1 = new byte[0x18 * 4];
        TransformSupport.putInt(buffer1, 0, -1);
        TransformSupport.putInt(buffer1, 4, -1);
        TransformSupport.putInt(buffer1, 8, 0xffff);
        System.arraycopy(source, 0, buffer1, 12, SOURCE_SIZE);
        byte[] buffer2 = new byte[0xc5 * 4];
        Monolith10.execute(buffer2, buffer1);
        byte[] result = new byte[MonolithBufferSizes.getDestinationBufferSize(9)];
        for (int i = 0; i < 6; ++i) {
            TransformSupport.putInt(buffer2, 0xc0 * 4, SharedData.DATA[i * 2]);
            TransformSupport.putInt(buffer2, 0xc1 * 4, SharedData.DATA[i * 2 + 1]);
            TransformSupport.putInt(buffer2, 0xc2 * 4, SharedData.DATA[0x12 + i * 3]);
            TransformSupport.putInt(buffer2, 0xc3 * 4, SharedData.DATA[0x13 + i * 3]);
            TransformSupport.putInt(buffer2, 0xc4 * 4, SharedData.DATA[0x14 + i * 3]);
            Monolith9.execute(result, buffer2);
            System.arraycopy(result, 0, destination, i * 8, 8);
            if (i == 2) {
                Arrays.fill(buffer1, 0, 12, (byte) 0);
                Monolith10.execute(buffer2, buffer1);
            }
        }
    }
}
