package djera.analyzer.program.elements.instructions;

import java.util.function.LongSupplier;

/** S5 pulse timer; a falling input cancels the pulse before its preset expires. */
public final class CoilSpElement extends S5TimerElement {
    public CoilSpElement() { this(() -> System.nanoTime() / 1_000_000L); }
    public CoilSpElement(LongSupplier clock) { super("SP", false, clock); }
}
