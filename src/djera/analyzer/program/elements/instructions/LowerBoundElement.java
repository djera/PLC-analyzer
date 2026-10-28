package djera.analyzer.program.elements.instructions;

import djera.analyzer.program.elements.Element;
import djera.analyzer.program.elements.PinDefinition;
import djera.analyzer.program.elements.Port;
import djera.analyzer.program.elements.TickResult;

/** Imported from the saved LAD manual: ProgKOP2MenUS/10867183243/81576807307.htm. */
public final class LowerBoundElement extends Element {
    public LowerBoundElement() {
        super("LOWER_BOUND",
                "LOWER_BOUND: Read out low ARRAY limit (S7-1200, S7-1500)",
                "ProgKOP2MenUS/10867183243/81576807307.htm",
                new PinDefinition("EN", PinDefinition.Direction.INPUT, "BOOL", "I, Q, M, D, L or constant", "Enable input"),
                new PinDefinition("ENO", PinDefinition.Direction.OUTPUT, "BOOL", "I, Q, M, D, L", "Enable output"),
                new PinDefinition("ARR", PinDefinition.Direction.INPUT, "ARRAY\u200b[*]", "FB => Section InOut FC => Sections Input and InOut", "ARRAY of which the variable low limit is to be read."),
                new PinDefinition("DIM", PinDefinition.Direction.INPUT, "UDINT", "I, Q, M, D, L, P or constant", "Dimension of the ARRAY of which the variable low limit is to be read."),
                new PinDefinition("OUT", PinDefinition.Direction.OUTPUT, "DINT", "I, Q, M, D, L, P", "Result"));
    }

    @Override
    public boolean isImplemented() { return false; }

    @Override
    public TickResult tick() {
        return unsupported("Instruction definition imported; LOWER_BOUND execution is not implemented");
    }
}
