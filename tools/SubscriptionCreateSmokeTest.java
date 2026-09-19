package ledinek.iba.models;

import java.util.Arrays;
import ledinek.iba.AuthorizationData;

public class SubscriptionCreateSmokeTest {
    public static void main(String[] args) {
        AuthorizationData auth = new AuthorizationData(new S7CommPlusPacket(3,
                S7CommPlusPacket.Opcode.RESPONSE, S7CommPlusPacket.Function.CREATE_OBJECT,
                0, 0, 0, null, new byte[0], null, null));
        auth.primaryObject = 0x120;
        auth.sessionKey = new byte[24];
        byte[] wire = S7CommPlusRequests.v3CreateDintSubscriptionExample(auth, 8, 0x121, 128, 100).encodeS7CommPlus();
        // V3 prefix, digest length and digest precede the ordinary request header.
        if (wire[0] != 0x72 || wire[1] != 3) throw new AssertionError("Not V3");
        int header = 5 + (wire[4] & 255);
        expect(wire, header, 0x31, 0, 0, 4, 0xca, 0, 0, 0, 8, 0, 0, 1, 0x20, 0x34);
        int body = header + 14;
        // RequestId, UDInt zero, fill, integrity=128, then object start.
        expect(wire, body, 0, 0, 1, 0x21, 0, 4, 0, 0, 0, 0, 0, 0x81, 0, 0xa1);
        int at = find(wire, new int[] {0xa3, 0x88, 0x18, 0x20, 4});
        int[] pos = {at + 5};
        if (vlq(wire, pos) != 11) throw new AssertionError("Wrong reference count");
        long[] expected = {0x80010000L, 0, 1, 0x80040003L, 1, 0, 0x8a0e0043L, 0, 2550, 12, 9};
        for (long field : expected) if (vlq(wire, pos) != field) throw new AssertionError("Wrong reference field");
        find(wire, new int[] {0xa3, 0x88, 0x19, 0, 4, 100}); // cycle time
        find(wire, new int[] {0xa3, 0x88, 0x1d, 0, 7, 0xff, 0xff}); // INT -1 credit
        // Existing CreateObject constructor still emits its object immediately after fill.
        java.io.ByteArrayOutputStream legacy = new java.io.ByteArrayOutputStream();
        new S7CommPlusRequests.CreateObjectRequest(1, new S7CommPlusPacket.UDIntValue(0), 0,
                new S7CommPlusPacket.S7Object(1, 1001, 0, 0)).encode(legacy);
        if ((legacy.toByteArray()[11] & 255) != 0xa1) throw new AssertionError("Legacy layout changed");
        System.out.println("Subscription create smoke test passed");
    }
    private static long vlq(byte[] data, int[] pos) {
        long value = 0; int octet;
        do { octet = data[pos[0]++] & 255; value = (value << 7) | (octet & 127); } while ((octet & 128) != 0);
        return value;
    }
    private static void expect(byte[] data, int pos, int... expected) {
        for (int value : expected) if ((data[pos++] & 255) != value) throw new AssertionError("Unexpected byte at " + (pos - 1));
    }
    private static int find(byte[] data, int[] expected) {
        outer: for (int i = 0; i <= data.length - expected.length; i++) {
            for (int j = 0; j < expected.length; j++) if ((data[i + j] & 255) != expected[j]) continue outer;
            return i;
        }
        throw new AssertionError("Missing " + Arrays.toString(expected));
    }
}
