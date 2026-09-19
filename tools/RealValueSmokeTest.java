package ledinek.iba;

import java.io.ByteArrayOutputStream;
import java.util.Arrays;
import ledinek.iba.S7CommPlusPacket.RealValue;

public class RealValueSmokeTest {
    public static void main(String[] args) {
        check(new byte[] {0x3f, (byte) 0x80, 0, 0}, 1.0f);
        check(new byte[] {(byte) 0xc0, 0x20, 0, 0}, -2.5f);
        check(new byte[] {(byte) 0x80, 0, 0, 0}, -0.0f);
        check(new byte[] {0x7f, (byte) 0x80, 0, 0}, Float.POSITIVE_INFINITY);
        try {
            new RealValue(new byte[3]);
            throw new AssertionError("Accepted invalid length");
        } catch (IllegalArgumentException expected) { }
        System.out.println("RealValue smoke test passed");
    }
    private static void check(byte[] bytes, float expected) {
        RealValue value = new RealValue(bytes);
        if (Float.floatToRawIntBits(value.getValue()) != Float.floatToRawIntBits(expected)) throw new AssertionError();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        value.encodePayload(out);
        if (!Arrays.equals(bytes, out.toByteArray())) throw new AssertionError();
    }
}
