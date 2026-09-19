package iba.fingerprint;

import java.util.Arrays;

public final class FingerprintSmokeTest {
    public static void main(String[] args) {
        if (FingerprintConsts.DATA1_COLLECTION.length != 20
                || FingerprintConsts.DATA2_COLLECTION.length != 20
                || FingerprintConsts.XOR_MAGIC.length != 20
                || FingerprintConsts.BIG_CONTEXT_INITIAL_VALUE.length != 47) {
            throw new AssertionError("Fingerprint constant table length mismatch");
        }
        byte[] challenge = new byte[18];
        for (int i = 0; i < challenge.length; i++) challenge[i] = (byte) i;
        byte[] first = new byte[8];
        byte[] second = new byte[8];
        HarpoFingerprint.fingerprintChallenge(first, challenge);
        HarpoFingerprint.fingerprintChallenge(second, challenge);
        if (!Arrays.equals(first, second)) throw new AssertionError("Fingerprint is not deterministic");
        System.out.printf("fingerprint smoke test passed: %02x%02x%02x%02x%02x%02x%02x%02x%n",
                first[0], first[1], first[2], first[3], first[4], first[5], first[6], first[7]);
    }
}
