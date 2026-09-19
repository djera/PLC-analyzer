package ledinek.iba;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.util.Arrays;
import ledinek.iba.S7CommPlusPacket.DoubleValue;

public class DoubleValueSmokeTest {
    public static void main(String[] args) {
        long[] samples = {0, 0x8000000000000000L, 0x3ff0000000000001L,
                0xc004000000000000L, 1, 0x7fefffffffffffffL,
                0x7ff0000000000000L, 0xfff0000000000000L, 0x7ff8000000000042L};
        for (long bits : samples) {
            byte[] bytes = ByteBuffer.allocate(8).putLong(bits).array();
            DoubleValue decoded = new DoubleValue(0, bytes, 23);
            if (Double.doubleToRawLongBits(decoded.getValue()) != bits || decoded.idNumber != 23)
                throw new AssertionError("Decode failed");
            for (DoubleValue value : new DoubleValue[] {decoded, new DoubleValue(Double.longBitsToDouble(bits))}) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                value.encodePayload(out);
                if (!Arrays.equals(bytes, out.toByteArray())) throw new AssertionError("Encode failed");
                out.reset(); value.encode(out);
                if (out.size() != 10 || out.toByteArray()[1] != 0x0f) throw new AssertionError("Wrong header");
            }
        }
        for (byte[] invalid : new byte[][] {null, new byte[4], new byte[7], new byte[9]}) {
            try { new DoubleValue(invalid); throw new AssertionError("Invalid length accepted"); }
            catch (IllegalArgumentException expected) { }
        }
        System.out.println("DoubleValue smoke test passed");
    }
}
