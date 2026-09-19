package djera.analyzer.transform;

public final class BigIntMultiplication {
    public static final int DESTINATION_SIZE = 24;
    private BigIntMultiplication() {}
    public static void execute(byte[] destination, byte[] source1, byte[] source2) {
        TransformSupport.require(destination, 24, "destination");
        TransformSupport.require(source1, 24, "source1");
        TransformSupport.require(source2, 24, "source2");
        BigIntField.encode(destination, BigIntField.decode(source1).multiply(BigIntField.decode(source2)));
    }
}
