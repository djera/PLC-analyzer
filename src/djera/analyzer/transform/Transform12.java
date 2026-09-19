package djera.analyzer.transform;

public final class Transform12 {
    public static final int CONTEXT_SIZE = 4 * 894;
    private Transform12() {}

    public static void execute(byte[] context, int index, int count) {
        if (count == 0) return;
        TransformSupport.require(context, CONTEXT_SIZE, "context");
        for (int i = 0; i < count; ++i) {
            int metadata = TransformSupport.getInt(Transform12Metadata.DATA, (index + i) * 4);
            int destinationOffset = (metadata >>> 22 & 0xff) * 24;
            int sourceIndex = metadata >>> 11 & 0x3ff;
            byte[] source1 = operand(context, sourceIndex);
            sourceIndex = metadata & 0x3ff;
            byte[] source2 = operand(context, sourceIndex);
            byte[] result = new byte[24];
            switch (metadata >>> 30) {
                case 0: BigIntMultiplication.execute(result, source1, source2); break;
                case 1: BigIntSquare.execute(result, source1); break;
                case 2: BigIntAddition.execute(result, source1, source2); break;
                default: BigIntSubtraction.execute(result, source1, source2); break;
            }
            TransformSupport.put(context, destinationOffset, result);
        }
    }

    private static byte[] operand(byte[] context, int index) {
        return index < 0x100 ? TransformSupport.slice(context, index * 24, 24)
                : TransformSupport.slice(Transform12Data.BIG_INT_DATA, (index - 0x100) * 24, 24);
    }
}
