package djera.analyzer.program.elements.instructions;

import djera.analyzer.program.elements.Element;
import djera.analyzer.program.elements.PinDefinition;
import djera.analyzer.program.elements.Port;
import djera.analyzer.program.elements.TickResult;

/** Imported from the saved LAD manual: ProgKOP2MenUS/10867183243/10152308235.htm. */
public final class OutRangeElement extends Element {
    public OutRangeElement() {
        super("OUT_RANGE",
                "OUT_RANGE: Value outside range (S7-1200, S7-1500)",
                "ProgKOP2MenUS/10867183243/10152308235.htm",
                new PinDefinition("Box input", PinDefinition.Direction.INPUT, "BOOL", "I, Q, M, D, L or constant", "Result of the previous logic operation"),
                new PinDefinition("MIN", PinDefinition.Direction.INPUT, "Integers, floating-point numbers", "I, Q, M, D, L or constant", "Low limit of the value range"),
                new PinDefinition("VAL", PinDefinition.Direction.INPUT, "Integers, floating-point numbers", "I, Q, M, D, L or constant", "Comparison value"),
                new PinDefinition("MAX", PinDefinition.Direction.INPUT, "Integers, floating-point numbers", "I, Q, M, D, L or constant", "High limit of the value range"),
                new PinDefinition("Box output", PinDefinition.Direction.OUTPUT, "BOOL", "I, Q, M, D, L", "Result of the comparison"));
    }

    @Override
    public boolean isImplemented() { return false; }

    @Override
    public TickResult tick() {
        return unsupported("Instruction definition imported; OUT_RANGE execution is not implemented");
    }
}
