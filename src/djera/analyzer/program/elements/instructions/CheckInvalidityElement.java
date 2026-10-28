package djera.analyzer.program.elements.instructions;

import djera.analyzer.program.elements.Element;
import djera.analyzer.program.elements.PinDefinition;
import djera.analyzer.program.elements.Port;
import djera.analyzer.program.elements.TickResult;

/** Imported from the saved LAD manual: ProgKOP2MenUS/10867183243/10152309771.htm. */
public final class CheckInvalidityElement extends Element {
    public CheckInvalidityElement() {
        super("----I NOT_OK I----",
                "----I NOT_OK I----: Check invalidity (S7-1200, S7-1500)",
                "ProgKOP2MenUS/10867183243/10152309771.htm",
                new PinDefinition("<Operand>", PinDefinition.Direction.INPUT, "Floating-point numbers", "I, Q, M, D, L", "Value to be queried."));
    }

    @Override
    public boolean isImplemented() { return false; }

    @Override
    public TickResult tick() {
        return unsupported("Instruction definition imported; ----I NOT_OK I---- execution is not implemented");
    }
}
