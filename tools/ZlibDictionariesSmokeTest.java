package iba.zlib;

public final class ZlibDictionariesSmokeTest {
    private static final int[] IDS = {
            (int) 0x845fc605L, (int) 0xefaeae49L, (int) 0xab6fa31eL,
            (int) 0xc5d26ac3L, (int) 0x0fd9ac74L, (int) 0x1bac39f0L,
            (int) 0x66052b13L, (int) 0x9b6a3a92L, (int) 0xda4a88f4L,
            (int) 0xb0155ff8L, (int) 0xce9b821bL, (int) 0x4b8416f0L,
            (int) 0xe2729ea1L, (int) 0x79b2bda3L, (int) 0x3c55436aL,
            (int) 0xdf91b6bbL, (int) 0x81d8db20L, (int) 0x5814b03bL,
            (int) 0x1398a37fL
    };
    private static final int[] LENGTHS = {
            571, 3068, 463, 301, 503, 189, 2298, 1792, 2003, 1018,
            1178, 4942, 455, 534, 206, 1325, 1436, 1273, 442
    };

    public static void main(String[] args) {
        if (ZlibDictionaries.size() != IDS.length) {
            throw new AssertionError("Unexpected dictionary count: " + ZlibDictionaries.size());
        }

        for (int i = 0; i < IDS.length; i++) {
            int id = IDS[i];
            byte[] dictionary = ZlibDictionaries.get(id);
            if (dictionary == null) {
                throw new AssertionError(String.format("Missing dictionary %08x", id));
            }
            if (dictionary.length != LENGTHS[i]) {
                throw new AssertionError(String.format(
                        "Unexpected length for %08x: %d", id, dictionary.length));
            }
        }

        System.out.println("Zlib dictionary smoke test passed");
    }
}
