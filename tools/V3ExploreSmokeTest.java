package iba;

import java.nio.ByteBuffer;
import java.util.Arrays;
import iba.integrity.HarpoPacketDigest;

public final class V3ExploreSmokeTest {
    public static void main(String[] args) {
        byte[] sessionKey = new byte[24];
        byte[] packet = S7CommPlusPacket.v3Explore(sessionKey).encodeTcpPayload();
        check(packet.length == 92, "TCP packet length");
        check((packet[7] & 0xff) == 0x72 && (packet[8] & 0xff) == 3, "V3 header");
        check((packet[9] & 0xff) == 0 && (packet[10] & 0xff) == 77, "V3 data length");
        check((packet[11] & 0xff) == 32, "digest length");

        byte[] body = Arrays.copyOfRange(packet, 44, 88);
        byte[] expectedBody = hex(
                "31000004bb0000000470000e4c36"
              + "00000003000100010007"
              + "81699359935ba3629374a12fc039"
              + "010000000000");
        check(Arrays.equals(body, expectedBody), "Explore body differs from wat4.json: " + toHex(body));
        check(Arrays.equals(Arrays.copyOfRange(packet, 12, 44),
                HarpoPacketDigest.calculateDigest(body, sessionKey)), "Explore digest coverage");
        check(Arrays.equals(Arrays.copyOfRange(packet, 88, 92), hex("72030000")), "V3 trailer");

        Telegram validTelegram = PLCS7PlusConn.tryReadTelegram(ByteBuffer.wrap(packet));
        check(validTelegram != null && validTelegram.getType() == Telegram.Type.S7PLUS_V3,
                "valid V3 telegram classification");
        ByteBuffer fragmented = ByteBuffer.allocate(packet.length);
        fragmented.put(packet, 0, packet.length - 4);
        fragmented.flip();
        int fragmentStart = fragmented.position();
        check(PLCS7PlusConn.tryReadTelegram(fragmented) == null, "fragment must wait for trailer");
        check(fragmented.position() == fragmentStart, "incomplete fragment must not be consumed");
        fragmented.compact();
        fragmented.put(packet, packet.length - 4, 4);
        fragmented.flip();
        Telegram reassembledTelegram = PLCS7PlusConn.tryReadTelegram(fragmented);
        check(reassembledTelegram != null && reassembledTelegram.getType() == Telegram.Type.S7PLUS_V3,
                "reassembled V3 telegram classification");
        System.out.println("V3 Explore smoke test passed");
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
