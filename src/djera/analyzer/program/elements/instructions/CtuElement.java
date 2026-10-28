package djera.analyzer.program.elements.instructions;

import djera.analyzer.program.elements.Element;
import djera.analyzer.program.elements.PinDefinition;
import djera.analyzer.program.elements.Port;
import djera.analyzer.program.elements.TickResult;

/** Imported from the saved LAD manual: ProgKOP2MenUS/10867183243/10460030219.htm. */
public final class CtuElement extends Element {
    public CtuElement() {
        super("CTU",
                "CTU: Count up (S7-1200, S7-1500)",
                "ProgKOP2MenUS/10867183243/10460030219.htm",
                new PinDefinition("CU", PinDefinition.Direction.INPUT, "BOOL", "I, Q, M, D, L or constant", "I, Q, M, D, L or constant", "Count input"),
                new PinDefinition("R", PinDefinition.Direction.INPUT, "BOOL", "I, Q, M, D, L, P or constant", "I, Q, M, T, C, D, L, P or constant", "Reset input"),
                new PinDefinition("PV", PinDefinition.Direction.INPUT, "Integers", "I, Q, M, D, L, P or constant", "I, Q, M, D, L, P or constant", "Value at which the output Q is set."),
                new PinDefinition("Q", PinDefinition.Direction.OUTPUT, "BOOL", "I, Q, M, D, L", "I, Q, M, D, L", "Counter status"),
                new PinDefinition("CV", PinDefinition.Direction.OUTPUT, "Integers, CHAR, WCHAR, DATE", "I, Q, M, D, L, P", "I, Q, M, D, L, P", "Current counter value"));
    }

    @Override
    public boolean isImplemented() { return false; }

    @Override
    public TickResult tick() {
        return unsupported("Instruction definition imported; CTU execution is not implemented");
    }
}
