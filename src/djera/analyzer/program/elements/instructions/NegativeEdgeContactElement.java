package djera.analyzer.program.elements.instructions;

import djera.analyzer.program.elements.Element;
import djera.analyzer.program.elements.PinDefinition;
import djera.analyzer.program.elements.TickResult;

/** Imported from the saved LAD manual: ProgKOP2MenUS/10867183243/23685631499.htm. */
public final class NegativeEdgeContactElement extends Element {
    public NegativeEdgeContactElement() {
        super("--|N|--",
                "--|N|--: Scan operand for negative signal edge (S7-1200, S7-1500)",
                "ProgKOP2MenUS/10867183243/23685631499.htm",
                new PinDefinition("<Operand1>", PinDefinition.Direction.INPUT, "BOOL", "I, Q, M, D, L or constant", "I, Q, M, D, L, T, C or constant", "Signal to be scanned"),
                new PinDefinition("<Operand2>", PinDefinition.Direction.IN_OUT, "BOOL", "I, Q, M, D, L", "I, Q, M, D, L", "Edge memory bit in which the signal state of the previous query is saved."),
                new PinDefinition("in", PinDefinition.Direction.INPUT, "BOOL"),
                new PinDefinition("out", PinDefinition.Direction.OUTPUT, "BOOL"));
    }

    @Override
    public boolean isImplemented() { return true; }

    @Override
    public TickResult tick() {
        return execute(() -> {
            boolean current = bool("<Operand1>");
            boolean previous = bool("<Operand2>");
            boolean incoming = bool("in");
            write("<Operand2>", current);
            write("out", incoming && previous && !current);
        });
    }
}
