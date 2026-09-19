package djera.analyzer.fingerprint;

public final class HarpoFingerprint {
    private HarpoFingerprint() {}

    public static void fingerprintChallenge(byte[] fingerprintDestination, byte[] challenge) {
        require(fingerprintDestination, FingerprintConsts.FINGERPRINT_LENGTH, "fingerprintDestination");
        require(challenge, 18, "challenge");
        byte[] smallContext = new byte[FingerprintConsts.SMALL_CONTEXT_LENGTH];
        int[] bigContext = new int[FingerprintConsts.BIG_CONTEXT_LENGTH_DWORD];
        initializeContexts(smallContext, bigContext, challenge);
        for (int i = 0; i < FingerprintConsts.NUMBER_OF_MUTATIONS; ++i) {
            fingerprintSubProcedure(FingerprintConsts.DATA1_COLLECTION[i],
                    FingerprintConsts.XOR_MAGIC[i], FingerprintConsts.DATA2_COLLECTION[i],
                    smallContext, bigContext);
            ContextMutator.mutate(bigContext, i);
        }
        finalFingerprint(fingerprintDestination, smallContext);
    }

    static void finalFingerprint(byte[] fingerprint, byte[] context) {
        fingerprint[0] = (byte) (u(context[93]) << 4 | u(context[224]) >>> 4);
        fingerprint[1] = (byte) (((((u(fingerprint[1]) ^ u(context[189])) & 0xf ^ u(context[189]))
                ^ u(context[53])) & 0xf) ^ ((u(fingerprint[1]) ^ u(context[189])) & 0xf ^ u(context[189])));
        fingerprint[2] = (byte) ((((u(fingerprint[2]) & 0xf | u(context[119]) << 4)
                ^ u(context[86])) & 0xf) ^ (u(fingerprint[2]) & 0xf | u(context[119]) << 4));
        fingerprint[3] = (byte) ((((u(fingerprint[3]) ^ u(context[83])) & 0xf
                ^ u(context[83])) & 0xf0) | u(context[33]) >>> 4);
        fingerprint[4] = (byte) (((((u(fingerprint[4]) ^ u(context[229])) & 0xf ^ u(context[229]))
                ^ u(context[58])) & 0xf) ^ ((u(fingerprint[4]) ^ u(context[229])) & 0xf ^ u(context[229])));
        fingerprint[5] = (byte) (((((u(fingerprint[5]) ^ u(context[69])) & 0xf ^ u(context[69]))
                ^ u(context[165])) & 0xf) ^ ((u(fingerprint[5]) ^ u(context[69])) & 0xf ^ u(context[69])));
        fingerprint[6] = (byte) ((((u(fingerprint[6]) ^ u(context[63])) & 0xf
                ^ u(context[63])) & 0xf0) | u(context[89]) >>> 4);
        fingerprint[7] = (byte) (((((u(fingerprint[7]) ^ u(context[172])) & 0xf ^ u(context[172]))
                ^ u(context[247])) & 0xf) ^ ((u(fingerprint[7]) ^ u(context[172])) & 0xf ^ u(context[172])));
    }

    static void initializeContexts(byte[] smallContext, int[] bigContext, byte[] challenge) {
        require(smallContext, FingerprintConsts.SMALL_CONTEXT_LENGTH, "smallContext");
        if (bigContext == null || bigContext.length < FingerprintConsts.BIG_CONTEXT_LENGTH_DWORD)
            throw new IllegalArgumentException("bigContext must contain at least 47 integers");
        require(challenge, 18, "challenge");
        System.arraycopy(FingerprintConsts.BIG_CONTEXT_INITIAL_VALUE, 0, bigContext, 0,
                FingerprintConsts.BIG_CONTEXT_INITIAL_VALUE.length);
        System.arraycopy(challenge, 2, smallContext, 0, 16);
    }

    static void fingerprintSubProcedure(short[] data1, int xorMagic, short[] data2,
            byte[] smallContext, int[] bigContext) {
        int index = 0;
        int contextOffset = 0;
        do {
            int pwVar0 = pwVarRead(data1[index++] & 0xffff, smallContext);
            int pwVar1 = pwVarRead(data1[index++] & 0xffff, smallContext);
            int pwVar2 = data1[index++] & 0xffff;
            int static3 = ((pwVar1 & 0xf) | pwVar0 << 4) & 0xff;
            int t1 = (static3 >>> 3) + (contextOffset >>> 2);
            int static6 = bigContext[t1 % 0x2f] ^ xorMagic;
            int static5 = static6 >>> (((7 - (pwVar1 & 7)) * 4) & 0x1f) & 0xff;
            int shift = (((pwVar2 & 1) * -4) + 4) & 0x1f;
            int contextIndex = pwVar2 >>> 1;
            int data2Index = (static3 >>> 1) + contextOffset;
            int dataByte = data2Byte(data2, data2Index);
            int value = ((((dataByte >>> pwVarMask(pwVar1)) ^ static5) & 0xf) << shift)
                    | ((0xf0 >>> shift) & u(smallContext[contextIndex]));
            smallContext[contextIndex] = (byte) value;
            contextOffset += 0x80;
        } while (index < data1.length);
    }

    private static int pwVarMask(int value) { return (((value & 1) * -4) + 4) & 0x1f; }
    private static int pwVarRead(int value, byte[] context) {
        return u(context[value >>> 1]) >>> pwVarMask(value);
    }
    private static int data2Byte(short[] data, int byteIndex) {
        int value = data[byteIndex >>> 1] & 0xffff;
        return byteIndex % 2 == 0 ? value & 0xff : value >>> 8;
    }
    private static int u(byte value) { return value & 0xff; }
    private static void require(byte[] value, int length, String name) {
        if (value == null || value.length < length)
            throw new IllegalArgumentException(name + " must contain at least " + length + " bytes");
    }
}
