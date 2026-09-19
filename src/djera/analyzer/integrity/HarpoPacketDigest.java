package djera.analyzer.integrity;

import java.security.GeneralSecurityException;
import java.util.Arrays;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

public final class HarpoPacketDigest {
    public static final int DIGEST_LENGTH = 32;
    public static final int SESSION_KEY_LENGTH = 24;
    private HarpoPacketDigest() {}

    public static void calculateDigest(byte[] destination, byte[] data, byte[] sessionKey) {
        if (destination == null || destination.length < DIGEST_LENGTH) {
            throw new IllegalArgumentException("destination must contain at least 32 bytes");
        }
        if (data == null) {
            throw new IllegalArgumentException("data cannot be null");
        }
        if (sessionKey == null || sessionKey.length < SESSION_KEY_LENGTH) {
            throw new IllegalArgumentException("sessionKey must contain at least 24 bytes");
        }
        try {
            Mac hmac = Mac.getInstance("HmacSHA256");
            hmac.init(new SecretKeySpec(Arrays.copyOf(sessionKey, SESSION_KEY_LENGTH), "HmacSHA256"));
            byte[] digest = hmac.doFinal(data);
            System.arraycopy(digest, 0, destination, 0, DIGEST_LENGTH);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HMAC-SHA256 is unavailable", e);
        }
    }

    public static byte[] calculateDigest(byte[] data, byte[] sessionKey) {
        byte[] digest = new byte[DIGEST_LENGTH];
        calculateDigest(digest, data, sessionKey);
        return digest;
    }
}
