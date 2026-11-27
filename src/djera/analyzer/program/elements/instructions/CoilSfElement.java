package djera.analyzer.program.elements.instructions;

import java.util.function.LongSupplier;

/** Classic S5 timer instruction; the clock is injectable for deterministic simulation. */
public final class CoilSfElement extends S5TimerElement {
    public CoilSfElement() { this(() -> System.nanoTime() / 1_000_000L); }
    public CoilSfElement(LongSupplier clock) { super("SF", true, clock); }
}
