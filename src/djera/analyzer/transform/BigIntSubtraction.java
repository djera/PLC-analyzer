package djera.analyzer.transform;

public final class BigIntSubtraction {
    public static final int DESTINATION_SIZE = 24;
    private BigIntSubtraction() {}
    public static void execute(byte[] destination, byte[] minuend, byte[] subtrahend) {
        TransformSupport.require(destination, 24, "destination");
        TransformSupport.require(minuend, 24, "minuend");
        TransformSupport.require(subtrahend, 24, "subtrahend");
        BigIntField.encode(destination, BigIntField.decode(minuend).subtract(BigIntField.decode(subtrahend)));
    }
}
