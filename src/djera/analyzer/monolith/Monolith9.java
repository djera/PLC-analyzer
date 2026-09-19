package djera.analyzer.monolith;

import djera.analyzer.monolith.nine.Part1;
import djera.analyzer.monolith.nine.Part10;
import djera.analyzer.monolith.nine.Part11;
import djera.analyzer.monolith.nine.Part2;
import djera.analyzer.monolith.nine.Part3;
import djera.analyzer.monolith.nine.Part4;
import djera.analyzer.monolith.nine.Part5;
import djera.analyzer.monolith.nine.Part6;
import djera.analyzer.monolith.nine.Part7;
import djera.analyzer.monolith.nine.Part8;
import djera.analyzer.monolith.nine.Part9;

public final class Monolith9 {

    private static final int MONOLITH_INDEX = 9;
    private static final int LOCALS_LENGTH = 831;

    private Monolith9() {
        // Utility class.
    }

    public static void execute(byte[] destination, byte[] source) {
        int requiredDestinationSize = MonolithBufferSizes.getDestinationBufferSize(MONOLITH_INDEX);
        int requiredSourceSize = MonolithBufferSizes.getSourceBufferSize(MONOLITH_INDEX);

        if (destination == null) {
            throw new IllegalArgumentException("destination cannot be null");
        }

        if (source == null) {
            throw new IllegalArgumentException("source cannot be null");
        }

        if (destination.length < requiredDestinationSize) {
            throw new IllegalArgumentException("Destination buffer is too small (" + destination.length + " bytes, should be at least " + requiredDestinationSize + ")");
        }

        if (source.length < requiredSourceSize) {
            throw new IllegalArgumentException("Source buffer is too small (" + source.length + " bytes, should be at least " + requiredSourceSize + ")");
        }

        // Java initializes every value to zero.
        int[] locals = new int[LOCALS_LENGTH];

        Part1.execute(source, locals);
        Part2.execute(source, locals);
        Part3.execute(locals);
        Part4.execute(locals);
        Part5.execute(locals);
        Part6.execute(locals);
        Part7.execute(locals);
        Part8.execute(locals);
        Part9.execute(locals);
        Part10.execute(locals);
        Part11.execute(destination, locals);
    }
}
