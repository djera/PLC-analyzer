package djera.analyzer.transform;

import java.math.BigInteger;
import java.util.Arrays;

final class TransformSupport {
    private TransformSupport() {}

    static void require(byte[] value, int length, String name) {
        if (value == null || value.length < length) {
            throw new IllegalArgumentException(name + " must contain at least " + length + " bytes");
        }
    }

    static byte[] slice(byte[] source, int offset) {
        return Arrays.copyOfRange(source, offset, source.length);
    }

    static byte[] slice(byte[] source, int offset, int length) {
        return Arrays.copyOfRange(source, offset, offset + length);
    }

    static void put(byte[] destination, int offset, byte[] source) {
        System.arraycopy(source, 0, destination, offset, source.length);
    }

    static int getInt(byte[] value, int offset) {
        return (value[offset] & 0xff) | ((value[offset + 1] & 0xff) << 8)
                | ((value[offset + 2] & 0xff) << 16) | ((value[offset + 3] & 0xff) << 24);
    }

    static void putInt(byte[] value, int offset, int word) {
        value[offset] = (byte) word;
        value[offset + 1] = (byte) (word >>> 8);
        value[offset + 2] = (byte) (word >>> 16);
        value[offset + 3] = (byte) (word >>> 24);
    }

    static long getLong(byte[] value, int offset) {
        return (getInt(value, offset) & 0xffffffffL) | ((getInt(value, offset + 4) & 0xffffffffL) << 32);
    }

    static void putLong(byte[] value, int offset, long word) {
        putInt(value, offset, (int) word);
        putInt(value, offset + 4, (int) (word >>> 32));
    }

    static BigInteger fromUnsignedLittleEndian(byte[] value) {
        byte[] bigEndian = new byte[value.length + 1];
        for (int i = 0; i < value.length; i++) bigEndian[value.length - i] = value[i];
        return new BigInteger(bigEndian);
    }

    static byte[] toUnsignedLittleEndian(BigInteger value, int minimumLength) {
        byte[] bigEndian = value.toByteArray();
        int useful = bigEndian.length > 1 && bigEndian[0] == 0 ? bigEndian.length - 1 : bigEndian.length;
        byte[] result = new byte[Math.max(minimumLength, useful)];
        for (int i = 0; i < useful; i++) result[i] = bigEndian[bigEndian.length - 1 - i];
        return result;
    }
}
