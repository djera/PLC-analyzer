package djera.analyzer.program.elements.instructions;

import djera.analyzer.program.elements.Element;
import djera.analyzer.program.elements.PinDefinition;
import djera.analyzer.program.elements.Port;
import djera.analyzer.program.elements.TickResult;

/** Imported from the saved LAD manual: ProgKOP2MenUS/10867183243/11901098507.htm. */
public final class FloorElement extends Element {
    public FloorElement() {
        super("FLOOR",
                "FLOOR: Generate next lower integer from floating-point number (S7-1200, S7-1500)",
                "ProgKOP2MenUS/10867183243/11901098507.htm",
                new PinDefinition("EN", PinDefinition.Direction.INPUT, "BOOL", "I, Q, M, D, L or constant", "Enable input"),
                new PinDefinition("ENO", PinDefinition.Direction.OUTPUT, "BOOL", "I, Q, M, D, L", "Enable output"),
                new PinDefinition("IN", PinDefinition.Direction.INPUT, "Floating-point numbers", "I, Q, M, D, L, P, or constant", "Input value"),
                new PinDefinition("OUT", PinDefinition.Direction.OUTPUT, "Integers, floating-point numbers", "I, Q, M, D, L, P", "Result with next lower integer"));
    }

    @Override
    public boolean isImplemented() { return false; }

    @Override
    public TickResult tick() {
        return unsupported("Instruction definition imported; FLOOR execution is not implemented");
    }
}
