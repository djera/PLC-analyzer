package djera.analyzer.transform;

import java.math.BigInteger;

final class BigIntField {
    private static final BigInteger MODULUS = BigInteger.ONE.shiftLeft(160).subtract(BigInteger.valueOf(47));
    private BigIntField() {}

    static BigInteger decode(byte[] encoded) {
        byte[] prepared = new byte[BigIntOperations.PREPARE_DESTINATION_SIZE];
        BigIntOperations.prepare(prepared, encoded);
        return TransformSupport.fromUnsignedLittleEndian(prepared);
    }

    static void encode(byte[] destination, BigInteger value) {
        value = value.mod(MODULUS);
        BigIntOperations.finalizeValue(destination,
                TransformSupport.toUnsignedLittleEndian(value, BigIntOperations.FINALIZE_SOURCE_SIZE));
    }
}
