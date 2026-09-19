package ledinek.iba.models;

import java.io.ByteArrayOutputStream;
import java.util.Arrays;
import ledinek.iba.models.S7CommPlusPacket.*;
import ledinek.iba.models.S7CommPlusRequests.*;

public class SetMultiVariablesWriteSmokeTest {
    public static void main(String[] args) {
        checkDint(666, "851a");
        checkDint(0, "00");
        checkDint(63, "3f");
        checkDint(64, "8040");
        checkDint(-64, "40");
        checkDint(-65, "ff3f");
        checkDint(Integer.MIN_VALUE, "f880808000");
        checkDint(Integer.MAX_VALUE, "87ffffff7f");

        // Synthetic LIDs, not the actual address of DB184.DBD34.
        ItemAddress[] addresses = {new ItemAddress(0x8a0e00b8L, AccessSubArea.DB_VALUE_ACTUAL, 23, 2, 1),
                new ItemAddress(0x8a0e00b8L, AccessSubArea.DB_VALUE_ACTUAL, 24)};
        S7Value[] values = {new DIntValue(666), new BoolValue(true)};
        SetMultiVariablesRequest request = new SetMultiVariablesRequest(addresses, values,
                new ObjectQualifier(1256), 128);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        request.encode(out);
        // ObjectId, count=2, fields=7+5, addresses, numbered typed values,
        // list terminator, qualifier, integrity VLQ, final U32 zero.
        expect(out.toByteArray(), "00000000020c"
                + "0088d0b88138049376170201"
                + "0088d0b8813802937618"
                + "010008851a02000101"
                + "00000004e800810000000000");
        try {
            new SetMultiVariablesRequest(addresses, new S7Value[0], new ObjectQualifier(1256), 1);
            throw new AssertionError("Mismatched counts accepted");
        } catch (IllegalArgumentException expected) { }
        System.out.println("SetMultiVariables write smoke test passed");
    }
    private static void checkDint(int value, String hex) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        new DIntValue(value).encode(out);
        expect(out.toByteArray(), "0008" + hex);
    }
    private static void expect(byte[] actual, String hex) {
        byte[] expected = new byte[hex.length() / 2];
        for (int i = 0; i < expected.length; i++) expected[i] = (byte) Integer.parseInt(hex.substring(2*i, 2*i+2), 16);
        if (!Arrays.equals(actual, expected)) throw new AssertionError(Arrays.toString(actual));
    }
}
