package djera.analyzer.program.elements.instructions;

import java.util.function.LongSupplier;

/** Classic S5 timer instruction; the clock is injectable for deterministic simulation. */
public final class CoilSdElement extends S5TimerElement {
    public CoilSdElement() { this(() -> System.nanoTime() / 1_000_000L); }
    public CoilSdElement(LongSupplier clock) { super("SD", false, clock); }
}
