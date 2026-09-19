package iba.integrity;

import java.nio.charset.StandardCharsets;

public final class IntegritySmokeTest {
    public static void main(String[] args) {
        byte[] digest = HarpoPacketDigest.calculateDigest(
                "abc".getBytes(StandardCharsets.US_ASCII), new byte[24]);
        String expected = "fd7adb152c05ef80dccf50a1fa4c05d5a3ec6da95575fc312ae7c5d091836351";
        if (!expected.equals(hex(digest))) throw new AssertionError("HMAC-SHA256 mismatch");

        HarpoCrc32 whole = new HarpoCrc32();
        whole.update("Siemens");
        HarpoCrc32 incremental = new HarpoCrc32();
        for (byte value : "Siemens".getBytes(StandardCharsets.UTF_8)) incremental.updateWith(value);
        if (whole.getResult() != incremental.getResult()) throw new AssertionError("CRC update mismatch");
        System.out.printf("integrity smoke test passed: digest=%s crc=%08x%n",
                hex(digest), whole.getResult());
    }

    private static String hex(byte[] value) {
        StringBuilder result = new StringBuilder(value.length * 2);
        for (byte item : value) result.append(String.format("%02x", item & 0xff));
        return result.toString();
    }
}
