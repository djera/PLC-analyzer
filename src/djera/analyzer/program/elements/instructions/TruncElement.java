package djera.analyzer.program.elements.instructions;

import djera.analyzer.program.elements.Element;
import djera.analyzer.program.elements.PinDefinition;
import djera.analyzer.program.elements.Port;
import djera.analyzer.program.elements.TickResult;

/** Imported from the saved LAD manual: ProgKOP2MenUS/10867183243/41307795851.htm. */
public final class TruncElement extends Element {
    public TruncElement() {
        super("TRUNC",
                "TRUNC: Truncate numerical value (S7-1200, S7-1500)",
                "ProgKOP2MenUS/10867183243/41307795851.htm",
                new PinDefinition("EN", PinDefinition.Direction.INPUT, "BOOL", "I, Q, M, D, L or constant", "Enable input"),
                new PinDefinition("ENO", PinDefinition.Direction.OUTPUT, "BOOL", "I, Q, M, D, L", "Enable output"),
                new PinDefinition("IN", PinDefinition.Direction.INPUT, "Floating-point numbers", "I, Q, M, D, L or constant", "Input value"),
                new PinDefinition("OUT", PinDefinition.Direction.OUTPUT, "Integers, floating-point numbers", "I, Q, M, D, L", "Integer part of the input value"));
    }

    @Override
    public boolean isImplemented() { return false; }

    @Override
    public TickResult tick() {
        return unsupported("Instruction definition imported; TRUNC execution is not implemented");
    }
}
