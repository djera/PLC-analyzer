package djera.analyzer.program.elements.instructions;

import djera.analyzer.program.elements.Element;
import djera.analyzer.program.elements.PinDefinition;
import djera.analyzer.program.elements.Port;
import djera.analyzer.program.elements.TickResult;

/** Imported from the saved LAD manual: ProgKOP2MenUS/10867183243/10460032779.htm. */
public final class CtdElement extends Element {
    public CtdElement() {
        super("CTD",
                "CTD: Count down (S7-1200, S7-1500)",
                "ProgKOP2MenUS/10867183243/10460032779.htm",
                new PinDefinition("CD", PinDefinition.Direction.INPUT, "BOOL", "I, Q, M, D, L or constant", "I, Q, M, D, L or constant", "Count input"),
                new PinDefinition("LD", PinDefinition.Direction.INPUT, "BOOL", "I, Q, M, D, L, P or constant", "I, Q, M, T, C, D, L, P or constant", "Load input"),
                new PinDefinition("PV", PinDefinition.Direction.INPUT, "Integers", "I, Q, M, D, L, P or constant", "I, Q, M, D, L, P or constant", "Value to which the CV output is set with LD = 1."),
                new PinDefinition("Q", PinDefinition.Direction.OUTPUT, "BOOL", "I, Q, M, D, L", "I, Q, M, D, L", "Counter status"),
                new PinDefinition("CV", PinDefinition.Direction.OUTPUT, "Integers, CHAR, WCHAR, DATE", "I, Q, M, D, L, P", "I, Q, M, D, L, P", "Current counter value"));
    }

    @Override
    public boolean isImplemented() { return false; }

    @Override
    public TickResult tick() {
        return unsupported("Instruction definition imported; CTD execution is not implemented");
    }
}
