package djera.analyzer.program.elements.instructions;

import djera.analyzer.program.elements.Element;
import djera.analyzer.program.elements.PinDefinition;
import djera.analyzer.program.elements.Port;
import djera.analyzer.program.elements.TickResult;

/** Imported from the saved LAD manual: ProgKOP2MenUS/10867183243/41979955467.htm. */
public final class FTrigElement extends Element {
    public FTrigElement() {
        super("F_TRIG",
                "F_TRIG: Detect negative signal edge (S7-1200, S7-1500)",
                "ProgKOP2MenUS/10867183243/41979955467.htm",
                new PinDefinition("EN", PinDefinition.Direction.INPUT, "BOOL", "I, Q, M, D, L or constant", "Enable input"),
                new PinDefinition("ENO", PinDefinition.Direction.OUTPUT, "BOOL", "I, Q, M, D, L", "Enable output"),
                new PinDefinition("CLK", PinDefinition.Direction.INPUT, "BOOL", "I, Q, M, D, L or constant", "Incoming signal, the edge of which is to be queried."),
                new PinDefinition("Q", PinDefinition.Direction.OUTPUT, "BOOL", "I, Q, M, D, L", "Result of edge evaluation"));
    }

    @Override
    public boolean isImplemented() { return false; }

    @Override
    public TickResult tick() {
        return unsupported("Instruction definition imported; F_TRIG execution is not implemented");
    }
}
