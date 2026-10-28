package djera.analyzer.program.elements.instructions;

import djera.analyzer.program.elements.Element;
import djera.analyzer.program.elements.PinDefinition;
import djera.analyzer.program.elements.Port;
import djera.analyzer.program.elements.TickResult;

/** Imported from the saved LAD manual: ProgKOP2MenUS/10867183243/10460035339.htm. */
public final class CtudElement extends Element {
    public CtudElement() {
        super("CTUD",
                "CTUD: Count up and down (S7-1200, S7-1500)",
                "ProgKOP2MenUS/10867183243/10460035339.htm",
                new PinDefinition("CU", PinDefinition.Direction.INPUT, "BOOL", "I, Q, M, D, L or constant", "I, Q, M, D, L or constant", "Count up input"),
                new PinDefinition("CD", PinDefinition.Direction.INPUT, "BOOL", "I, Q, M, D, L or constant", "I, Q, M, D, L or constant", "Count down input"),
                new PinDefinition("R", PinDefinition.Direction.INPUT, "BOOL", "I, Q, M, D, L, P or constant", "I, Q, M, T, C, D, L, P or constant", "Reset input"),
                new PinDefinition("LD", PinDefinition.Direction.INPUT, "BOOL", "I, Q, M, D, L, P or constant", "I, Q, M, T, C, D, L, P or constant", "Load input"),
                new PinDefinition("PV", PinDefinition.Direction.INPUT, "Integers", "I, Q, M, D, L, P or constant", "I, Q, M, D, L, P or constant", "Value at which the QU output is set / value to which the CV output is set when LD = 1."),
                new PinDefinition("QU", PinDefinition.Direction.OUTPUT, "BOOL", "I, Q, M, D, L", "I, Q, M, D, L", "Status of the up counter"),
                new PinDefinition("QD", PinDefinition.Direction.OUTPUT, "BOOL", "I, Q, M, D, L", "I, Q, M, D, L", "Status of the down counter"),
                new PinDefinition("CV", PinDefinition.Direction.OUTPUT, "Integers, CHAR, WCHAR, DATE", "I, Q, M, D, L, P", "I, Q, M, D, L, P", "Current counter value"));
    }

    @Override
    public boolean isImplemented() { return false; }

    @Override
    public TickResult tick() {
        return unsupported("Instruction definition imported; CTUD execution is not implemented");
    }
}
