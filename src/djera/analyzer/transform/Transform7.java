package djera.analyzer.transform;

import djera.analyzer.monolith.Monolith4;

public final class Transform7 {
    public static final int DESTINATION_SIZE = Monolith4.DESTINATION_SIZE;
    private Transform7() {}

    public static void execute(byte[] destination, byte[] prng1, byte[] prng2, byte[] source) {
        TransformSupport.require(destination, DESTINATION_SIZE, "destination");
        TransformSupport.require(prng1, 20, "prng1");
        TransformSupport.require(prng2, 20, "prng2");
        TransformSupport.require(source, 40, "source");
        byte[] work = new byte[600 * 4];
        System.arraycopy(prng1, 0, work, 0x0c * 4, 20);
        TransformSupport.putInt(work, 0x0c * 4, TransformSupport.getInt(work, 0x0c * 4) | 4);
        System.arraycopy(source, 0, work, 0, 20);
        System.arraycopy(source, 20, work, 0x12 * 4, 20);
        TransformSupport.putInt(work, 0x12 * 4, TransformSupport.getInt(work, 0x12 * 4) | 4);
        byte[] data = Transform7Data.DATA;

        TransformMonoliths.m3(work, 0xa8, 0x60, data, 0, data, 0x48, work, 0x30);
        TransformMonoliths.m3(work, 0x2a0, 0x210, data, 0, data, 0x48, work, 0x48);
        TransformMonoliths.m3(work, 0x1c8, 0xf0, work, 0xa8, work, 0x60, work, 0);
        TransformMonoliths.m3(work, 0x180, 0x138, work, 0x1c8, work, 0xf0, work, 0x48);
        TransformMonoliths.m4(work, 0x4e0, work, 0x180, work, 0x138);

        byte[] context = new byte[Transform12.CONTEXT_SIZE];
        TransformMonoliths.m5(context, 0x450, work, 0x18, work, 0x4e0, work, 0x180, work, 0x138);
        bigAdd(context, 0x450, context, 0x450, work, 0x18);
        TransformMonoliths.m3(work, 0x498, 0x768, work, 0x180, work, 0x138, work, 0x30);
        TransformMonoliths.m4(work, 0x648, data, 0, data, 0x48);
        TransformMonoliths.m6(work, 0x8d0, 0x888, work, 0x648, work, 0xa8, work, 0x60);
        TransformMonoliths.m4(work, 0x570, work, 0x498, work, 0x768);
        TransformMonoliths.m6(work, 0x330, 0x690, work, 0x570, work, 0x2a0, work, 0x210);
        TransformMonoliths.m4(work, 0x840, work, 0xa8, work, 0x60);
        TransformMonoliths.m6(work, 0x7f8, 0x6d8, work, 0x840, work, 0x1c8, work, 0xf0);
        TransformMonoliths.m4(work, 0x5b8, work, 0x7f8, work, 0x6d8);
        TransformMonoliths.m6(work, 0x3c0, 0x450, work, 0x5b8, work, 0x2a0, work, 0x210);
        TransformMonoliths.m4(work, 0x600, work, 0x3c0, work, 0x450);
        TransformMonoliths.m5(context, 0x690, work, 0x18, work, 0x600, work, 0x3c0, work, 0x450);
        bigAdd(context, 0x690, context, 0x690, work, 0x18);
        TransformMonoliths.m4(work, 0x378, work, 0x330, work, 0x690);
        TransformMonoliths.m6(work, 0x2e8, 0x258, work, 0x378, work, 0x3c0, work, 0x450);
        TransformMonoliths.m4(work, 0x408, work, 0x2e8, work, 0x258);
        TransformMonoliths.m5(context, 0x480, work, 0x18, work, 0x408, work, 0x2e8, work, 0x258);
        bigAdd(context, 0x480, context, 0x480, work, 0x18);

        byte[] rotated = TransformSupport.slice(work, 0, 24);
        BigIntOperations.rotateRight30(rotated); TransformSupport.put(work, 0, rotated);
        TransformMonoliths.m3(work, 0xa8, 0x60, data, 0, data, 0, work, 0);
        TransformMonoliths.m5(context, 0x8d0, work, 0x18, data, 0, work, 0xa8, work, 0x60);
        bigAdd(context, 0x8d0, context, 0x8d0, work, 0x18);

        for (int i = 0; i < 0xa0; ++i) {
            int prngIndex = (0x9f - i) >>> 5;
            int selector = TransformSupport.getInt(prng2, prngIndex * 4) >>> ((-1 - i) & 0x1f) & 1;
            int tableIndex = selector + i * 2;
            Transform12.execute(context, Transform7Data.INDEXES[tableIndex], Transform7Data.COUNTS[tableIndex]);
        }
        for (int i = 0xa0; i < 0xf9; ++i) {
            int selector = TransformSupport.getInt(work, (((i - 0xa0) >>> 5) + 0x0c) * 4);
            selector = selector >>> (i & 0x1f) & 1;
            int tableIndex = selector + i * 2;
            Transform12.execute(context, Transform7Data.INDEXES[tableIndex], Transform7Data.COUNTS[tableIndex]);
        }

        prepareFinalize(context, 0x918); prepareFinalize(context, 0x6a8);
        prepareFinalize(context, 0x5b8); prepareFinalize(context, 0x288);
        TransformMonoliths.m7(work, 0x7b0, 0x720, context, 0x288, data, 0x90);
        TransformMonoliths.m4(work, 0x528, work, 0x7b0, work, 0x720);
        TransformMonoliths.m7(work, 0xa8, 0x60, context, 0x288, work, 0x528);
        TransformMonoliths.m4(work, 0x2a0, work, 0xa8, work, 0x60);
        TransformMonoliths.m7(work, 0x210, 0x1c8, context, 0x5b8, work, 0x2a0);
        TransformMonoliths.m4(work, 0xf0, work, 0x210, work, 0x1c8);
        TransformMonoliths.m7(work, 0x180, 0x138, context, 0x918, work, 0xf0);
        TransformMonoliths.m7(work, 0x4e0, 0x498, context, 0x6a8, work, 0xf0);
        TransformMonoliths.m4(work, 0x330, work, 0x180, work, 0x138);
        TransformMonoliths.m6(work, 0x2e8, 0x258, work, 0x330, work, 0xa8, work, 0x60);
        TransformMonoliths.m6(work, 0x378, 0x408, work, 0x528, work, 0x2e8, work, 0x258);
        byte[] result = new byte[72];
        djera.analyzer.monolith.Monolith4.withCopy(result, TransformSupport.slice(work, 0x378, 72), TransformSupport.slice(work, 0x408, 72));
        System.arraycopy(result, 0, destination, 0, 72);
    }

    private static void bigAdd(byte[] destination, int destinationOffset, byte[] a, int aOffset, byte[] b, int bOffset) {
        byte[] result = new byte[24];
        BigIntAddition.execute(result, TransformSupport.slice(a, aOffset, 24), TransformSupport.slice(b, bOffset, 24));
        TransformSupport.put(destination, destinationOffset, result);
    }
    private static void prepareFinalize(byte[] context, int offset) {
        byte[] value = TransformSupport.slice(context, offset, 24);
        BigIntOperations.prepareFinalize(value); TransformSupport.put(context, offset, value);
    }
}
