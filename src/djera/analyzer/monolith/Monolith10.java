package djera.analyzer.monolith;

import djera.analyzer.monolith.ten.Part1;
import djera.analyzer.monolith.ten.Part2;
import djera.analyzer.monolith.ten.Part3;

public final class Monolith10 {
    private Monolith10() { }

    public static void execute(byte[] destination, byte[] source) {
        MonolithSupport.checkBuffers(10, destination, source);

        int[] locals = new int[301];
        Part1.execute(source, locals);
        Part2.execute(locals);
        Part3.execute(destination, locals);
    }
}
