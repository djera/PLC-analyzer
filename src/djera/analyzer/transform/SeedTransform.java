package djera.analyzer.transform;

import java.security.SecureRandom;
import java.util.Arrays;

import djera.analyzer.monolith.Monolith1;
import djera.analyzer.monolith.Monolith11;
import djera.analyzer.monolith.Monolith2;
import djera.analyzer.monolith.Monolith8;
import djera.analyzer.monolith.MonolithBufferSizes;

public final class SeedTransform {
    public static final int DESTINATION_SIZE = 0x3c;
    public static final int PUBLIC_KEY_LENGTH = 0x28;
    public static final int TRANSFORM1_SIZE = PreSeedTransform.DESTINATION_SIZE;
    private static final SecureRandom RANDOM = new SecureRandom();
    private SeedTransform() {}

    public static void execute(byte[] destination, byte[] publicKey, byte[] transform1) {
        TransformSupport.require(destination, DESTINATION_SIZE, "destination");
        TransformSupport.require(publicKey, PUBLIC_KEY_LENGTH, "publicKey");
        TransformSupport.require(transform1, TRANSFORM1_SIZE, "transform1");
        byte[] prng1 = new byte[20]; RANDOM.nextBytes(prng1);
        byte[] prng2 = new byte[20];
//        byte[] prng1 = getTestArr(); // TEST
//        byte[] prng2 = getTestArr(); // TEST
        byte[] transform7Result = new byte[Transform7.DESTINATION_SIZE];
        byte[] work = new byte[20];
        int nonzero = 0;
        while (nonzero == 0) {
            RANDOM.nextBytes(prng2);
//        	prng2 = getTestArr(); // TEST
            Transform7.execute(transform7Result, prng1, prng2, TransformSupport.slice(Transform7Data.DATA, 0xd8));
            Monolith1.loop(transform7Result, transform7Result);
            Monolith2.execute(work, transform7Result);
            for (int i = 0; i < 5; ++i) nonzero |= TransformSupport.getInt(work, i * 4);
        }
        System.arraycopy(work, 0, destination, 0x14, 20);
        System.arraycopy(prng1, 0, destination, 0x28, 20);
        Transform7.execute(transform7Result, prng1, prng2, publicKey);
        Monolith1.loop(transform7Result, transform7Result);
        byte[] monolith8Buffer = new byte[20 + MonolithBufferSizes.getSourceBufferSize(8)];
        byte[] m8Destination = new byte[MonolithBufferSizes.getDestinationBufferSize(8)];
        Monolith8.execute(m8Destination, transform7Result);
        System.arraycopy(m8Destination, 0, monolith8Buffer, 20, m8Destination.length);
        byte[] monolith11Source = new byte[MonolithBufferSizes.getSourceBufferSize(11)];
        byte[] transform13Result = new byte[Transform13.DESTINATION_SIZE];
        Transform13.execute(transform13Result, TransformSupport.slice(monolith8Buffer, 20));
        System.arraycopy(transform13Result, 0, monolith11Source, 0x3c, transform13Result.length);
        System.arraycopy(transform1, 0, monolith11Source, 0, 0x3c);
        byte[] monolith11Result = new byte[MonolithBufferSizes.getDestinationBufferSize(11)];
        Monolith11.execute(monolith11Result, monolith11Source);
        System.arraycopy(monolith11Result, 0, destination, 0, 20);
    }
    
    public static byte[] getTestArr() {
    	byte[] ret = new byte[20];
		Arrays.fill(ret, (byte) 0x2d);
		return ret;
    }
}
