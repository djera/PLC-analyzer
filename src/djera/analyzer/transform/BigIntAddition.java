package djera.analyzer.transform;

public final class BigIntAddition {
    public static final int DESTINATION_SIZE = 24;
    public static final int SOURCE1_SIZE = 24;
    public static final int SOURCE2_SIZE = 24;
    private BigIntAddition() {}
    public static void execute(byte[] destination, byte[] source1, byte[] source2) {
        TransformSupport.require(destination, DESTINATION_SIZE, "destination");
        TransformSupport.require(source1, SOURCE1_SIZE, "source1");
        TransformSupport.require(source2, SOURCE2_SIZE, "source2");
        BigIntField.encode(destination, BigIntField.decode(source1).add(BigIntField.decode(source2)));
    }
}
