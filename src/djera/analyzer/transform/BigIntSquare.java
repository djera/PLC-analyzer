package djera.analyzer.transform;

import java.math.BigInteger;

public final class BigIntSquare {
    public static final int DESTINATION_SIZE = 24;
    private BigIntSquare() {}
    public static void execute(byte[] destination, byte[] source) {
        TransformSupport.require(destination, 24, "destination");
        TransformSupport.require(source, 24, "source");
        BigInteger value = BigIntField.decode(source);
        BigIntField.encode(destination, value.multiply(value));
    }
}
