package ledinek.iba;

import java.io.ByteArrayOutputStream;
import java.lang.reflect.*;
import java.util.Arrays;
import ledinek.iba.S7CommPlusPacket.S7Value;

/** Run without a PLC; each sample must leave the following item untouched. */
public class MultiVarValueSmokeTest {
    public static void main(String[] args) throws Exception {
        check(0x00, "", "null");
        check(0x01, "01", "true");
        check(0x02, "ff", "255");
        check(0x03, "ffff", "65535");
        check(0x04, "8fffffff7f", "4294967295");
        check(0x05, "ffffffffffffffffff", "18446744073709551615");
        check(0x06, "80", "-128");
        check(0x07, "8000", "-32768");
        check(0x08, "f880808000", "-2147483648");
        check(0x08, "87ffffff7f", "2147483647");
        check(0x09, "c08080808080808000", "-9223372036854775808");
        check(0x09, "bfffffffffffffffff", "9223372036854775807");
        check(0x0a, "ff", "255");
        check(0x0b, "ffff", "65535");
        check(0x0c, "ffffffff", "4294967295");
        check(0x0d, "ffffffffffffffff", "18446744073709551615");
        check(0x0e, "c0200000", "-2.5");
        check(0x0f, "c004000000000000", "-2.5");
        check(0x10, "ffffffffffffffff", "18446744073709551615");
        check(0x11, "7f", "-1");
        check(0x12, "ffffffff", "4294967295");
        check(0x13, "8100", "128");
        check(0x14, "0002abcd", "blob");
        check(0x15, "02c3a9", "é");
        check(0x16, "8100", "128");
        check(0x17, "00000001010007800000", "struct");
        reject(0x08, "808080808000");
        reject(0x04, "9080808000");
        reject(0x0f, "00");
        reject(0x18, "");
        System.out.println("Multivar value smoke test passed");
    }

    private static void reject(int type, String payload) throws Exception {
        try {
            check(type, payload, "unused");
            throw new AssertionError("Accepted invalid payload");
        } catch (InvocationTargetException expected) {
            if (!(expected.getCause() instanceof IllegalArgumentException)
                    && !(expected.getCause() instanceof UnsupportedOperationException)) throw expected;
        }
    }

    private static void check(int type, String hex, String expected) throws Exception {
        byte[] payload = new byte[hex.length() / 2];
        for (int i = 0; i < payload.length; i++)
            payload[i] = (byte) Integer.parseInt(hex.substring(i * 2, i * 2 + 2), 16);
        ByteArrayOutputStream input = new ByteArrayOutputStream();
        input.write(0x81); input.write(0); // Item number 128
        input.write(0); input.write(type); input.write(payload);
        input.write(0x55); // Next item sentinel
        Class<?> cursorType = Class.forName("ledinek.iba.S7CommPlusPacket$Cursor");
        Constructor<?> constructor = cursorType.getDeclaredConstructor(byte[].class);
        constructor.setAccessible(true);
        Object cursor = constructor.newInstance((Object) input.toByteArray());
        Method parse = S7CommPlusPacket.class.getDeclaredMethod("parseValueGetMultiVar", cursorType, int.class);
        parse.setAccessible(true);
        S7Value value = (S7Value) parse.invoke(null, cursor, 3);
        if (value.idNumber != 128 || !expected.equals(value.getString()))
            throw new AssertionError("Type " + type + ": " + value.getString());
        Field position = cursorType.getDeclaredField("pos");
        position.setAccessible(true);
        if (position.getInt(cursor) != input.size() - 1) throw new AssertionError("Misaligned type " + type);
        ByteArrayOutputStream encoded = new ByteArrayOutputStream();
        value.encode(encoded);
        byte[] bytes = input.toByteArray();
        if (!Arrays.equals(encoded.toByteArray(), Arrays.copyOfRange(bytes, 2, bytes.length - 1)))
            throw new AssertionError("Round trip failed for type " + type);
    }
}
