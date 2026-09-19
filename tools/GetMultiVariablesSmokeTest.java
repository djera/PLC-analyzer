package ledinek.iba;

import java.io.ByteArrayOutputStream;
import java.util.Arrays;
import ledinek.iba.S7CommPlusPacket.*;
import ledinek.iba.integrity.HarpoPacketDigest;

public class GetMultiVariablesSmokeTest {
    public static void main(String[] args) {
        ObjectQualifier qualifier = new ObjectQualifier(1256);
        GetMultiVariablesRequest request = new GetMultiVariablesRequest(0,
            new ItemAddress[] {
                new ItemAddress(0x8A0E0003L, S7CommPlusPacket.AccessSubArea.DB_VALUE_ACTUAL, new long[] {23}),
                new ItemAddress(0x8A0E0003L, S7CommPlusPacket.AccessSubArea.DB_VALUE_ACTUAL, new long[] {28, 9})
            }, new ObjectQualifier(1256), 128);
        ByteArrayOutputStream encoded = new ByteArrayOutputStream();
        request.encode(encoded);
        byte[] body = encoded.toByteArray();
        // Two items, 5 + 6 address fields; DB3 area and subarea use multibyte VLQs.
        byte[] prefix = hex("00000000020b0088d0b88003029376170088d0b880030393761c09");
        check(Arrays.equals(prefix, Arrays.copyOf(body, prefix.length)));
        check(Arrays.equals(hex("810000000000"), Arrays.copyOfRange(body, body.length - 6, body.length)));
        byte[] key = new byte[24];
        byte[] tcp = S7CommPlusPacket.v3GetMultiVariables(key, 0x70000e4cL, 7, request).encodeTcpPayload();
        check(tcp[7] == 0x72 && tcp[8] == 3);
        byte[] pdu = Arrays.copyOfRange(tcp, 44, tcp.length - 4);
        check(pdu[3] == 5 && pdu[4] == 0x4c);
        check(Arrays.equals(body, Arrays.copyOfRange(pdu, 14, pdu.length)));
        check(Arrays.equals(Arrays.copyOfRange(tcp, 12, 44), HarpoPacketDigest.calculateDigest(pdu, key)));
        System.out.println("GetMultiVariables smoke test passed");
    }
    private static byte[] hex(String text) {
        byte[] bytes = new byte[text.length() / 2];
        for (int i = 0; i < bytes.length; i++) bytes[i] = (byte) Integer.parseInt(text.substring(i*2, i*2+2), 16);
        return bytes;
    }
    private static void check(boolean ok) { if (!ok) throw new AssertionError(); }
}

