package djera.analyzer.program.elements.instructions;

import djera.analyzer.program.elements.Element;
import djera.analyzer.program.elements.PinDefinition;
import djera.analyzer.program.elements.Port;
import djera.analyzer.program.elements.TickResult;

/** Imported from the saved LAD manual: ProgKOP2MenUS/10867183243/23685631499.htm. */
public final class NegativeEdgeContactElement extends Element {
    public NegativeEdgeContactElement() {
        super("--|N|--",
                "--|N|--: Scan operand for negative signal edge (S7-1200, S7-1500)",
                "ProgKOP2MenUS/10867183243/23685631499.htm",
                new PinDefinition("<Operand1>", PinDefinition.Direction.INPUT, "BOOL", "I, Q, M, D, L or constant", "I, Q, M, D, L, T, C or constant", "Signal to be scanned"),
                new PinDefinition("<Operand2>", PinDefinition.Direction.IN_OUT, "BOOL", "I, Q, M, D, L", "I, Q, M, D, L", "Edge memory bit in which the signal state of the previous query is saved."));
    }

    @Override
    public boolean isImplemented() { return false; }

    @Override
    public TickResult tick() {
        return unsupported("Instruction definition imported; --|N|-- execution is not implemented");
    }
}
