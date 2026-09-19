package djera.analyzer;

import java.security.SecureRandom;
import java.util.Arrays;

public final class S7CryptoContext {

    private static final int IV_SIZE = 16;
    private static final int KEY_MATERIAL_SIZE = 24;
    private static final int AES_KEY_SIZE = 16;
    private static final int CHECKSUM_SIZE = 16;

    private final SecureRandom secureRandom = new SecureRandom();

    private final byte[] iv;
    private final byte[] key1;
    private final byte[] key2;
    private final byte[] lookupTable;
    private final byte[] checksum;

    private final byte[] challengeEncryptionKey;
    private final byte[] checksumEncryptionKey;

    public S7CryptoContext(byte[] suppliedKey1, byte[] suppliedKey2, int lookupTableSize) {
        this.iv = randomBytes(IV_SIZE);
        if (suppliedKey1 == null ||
                suppliedKey1.length == 0) {
            this.key1 = randomBytes(KEY_MATERIAL_SIZE);
        } else {
            if (suppliedKey1.length > KEY_MATERIAL_SIZE) {
                throw new IllegalArgumentException( "key1 must not exceed 24 bytes" );
            }
            this.key1 = new byte[KEY_MATERIAL_SIZE];

            System.arraycopy(suppliedKey1, 0, this.key1, 0, suppliedKey1.length);
        }

        if (suppliedKey2 == null || suppliedKey2.length == 0) {
            this.key2 = randomBytes(KEY_MATERIAL_SIZE);
        } else {
            this.key2 = Arrays.copyOf(suppliedKey2, suppliedKey2.length);
        }

        this.lookupTable = new byte[lookupTableSize];
        this.checksum = new byte[CHECKSUM_SIZE];
        // Equivalent to renting two 128-bit AES-key buffers.
        this.challengeEncryptionKey = new byte[AES_KEY_SIZE];
        this.checksumEncryptionKey = new byte[AES_KEY_SIZE];
    }

    private byte[] randomBytes(int size) {
        byte[] result = new byte[size];
        secureRandom.nextBytes(result);
        return result;
    }

    public byte[] getIv() {
        return iv.clone();
    }

    byte[] mutableIv() {
        return iv;
    }

    public byte[] getKey1() {
        return key1.clone();
    }

    public byte[] getKey2() {
        return key2.clone();
    }

    public byte[] getLookupTable() {
        return lookupTable;
    }

    public byte[] getChecksum() {
        return checksum;
    }

    public byte[] getChallengeEncryptionKey() {
        return challengeEncryptionKey;
    }

    public byte[] getChecksumEncryptionKey() {
        return checksumEncryptionKey;
    }

}
