package iba;

import java.util.Arrays;
import iba.integrity.HarpoPacketDigest;

public final class V3PacketSmokeTest {
    public static void main(String[] args) {
        byte[] sessionKey = new byte[24];
        byte[] packet = S7CommPlusPacket.v3GetVariableSubstreamed(sessionKey).encodeTcpPayload();
        check(packet.length == 102, "TCP packet length");
        check((packet[7] & 0xff) == 0x72 && (packet[8] & 0xff) == 3, "V3 header");
        check((packet[9] & 0xff) == 0 && (packet[10] & 0xff) == 87, "V3 data length");
        check((packet[11] & 0xff) == 32, "digest length");

        byte[] body = Arrays.copyOfRange(packet, 44, 98);
        byte[] expectedBody = hex(
                "31000005860000000370000e4c3470000e4c2004018e32"
              + "000004e88969001200000000896a001300896b000400000001000000000000");
        check(Arrays.equals(body, expectedBody), "V3 body differs from wat3.json: " + toHex(body));
        byte[] digest = Arrays.copyOfRange(packet, 12, 44);
        check(Arrays.equals(digest, HarpoPacketDigest.calculateDigest(body, sessionKey)), "V3 digest coverage");
        check(Arrays.equals(Arrays.copyOfRange(packet, 98, 102), hex("72030000")), "V3 trailer");
        System.out.println("V3 packet smoke test passed");
    }

    private static byte[] hex(String value) {
        byte[] result = new byte[value.length() / 2];
        for (int i = 0; i < result.length; i++)
            result[i] = (byte) Integer.parseInt(value.substring(i * 2, i * 2 + 2), 16);
        return result;
    }
    private static String toHex(byte[] value) {
        StringBuilder result = new StringBuilder();
        for (byte item : value) result.append(String.format("%02x", item & 0xff));
        return result.toString();
    }
    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
