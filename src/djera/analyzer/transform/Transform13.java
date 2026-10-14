package djera.analyzer.transform;

import java.util.Arrays;

import djera.analyzer.monolith.Monolith10;
import djera.analyzer.monolith.Monolith9;
import djera.analyzer.monolith.MonolithBufferSizes;

public final class Transform13 {
    public static final int DESTINATION_SIZE = 0x3c;
    public static final int SOURCE_SIZE = 0x3c;
    private static final byte[] MASK = { -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, 0, 0 };
    private Transform13() {}

    public static void execute(byte[] destination, byte[] source) {
        TransformSupport.require(destination, DESTINATION_SIZE, "destination");
        TransformSupport.require(source, SOURCE_SIZE, "source");
        byte[] monolith10Source = new byte[MASK.length + SOURCE_SIZE];
        System.arraycopy(MASK, 0, monolith10Source, 0, MASK.length);
        System.arraycopy(source, 0, monolith10Source, MASK.length, SOURCE_SIZE);
        byte[] monolith10Result = new byte[MonolithBufferSizes.getDestinationBufferSize(10) + 20];
        Monolith10.execute(monolith10Result, monolith10Source);
        byte[] monolith9Result = new byte[MonolithBufferSizes.getDestinationBufferSize(9)];
        for (int i = 6; i < 9; ++i) {
            TransformSupport.putInt(monolith10Result, 0xc0 * 4, SharedData.DATA[i * 2]);
            TransformSupport.putInt(monolith10Result, 0xc1 * 4, SharedData.DATA[i * 2 + 1]);
            TransformSupport.putInt(monolith10Result, 0xc2 * 4, 0x4f5bb379);
            TransformSupport.putInt(monolith10Result, 0xc3 * 4, 0x90ba725f);
            TransformSupport.putInt(monolith10Result, 0xc4 * 4, 0x36a4d7bb);
            Monolith9.execute(monolith9Result, monolith10Result);
            System.arraycopy(monolith9Result, 0, destination, 0x18 * (i - 6), i < 8 ? 0x18 : 0x0c);
            if (i == 7) {
                Arrays.fill(monolith10Source, 0, MASK.length, (byte) 0);
                Monolith10.execute(monolith10Result, monolith10Source);
            }
        }
    }
}
