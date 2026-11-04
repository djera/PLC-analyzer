package djera.analyzer.program.elements.instructions;

import djera.analyzer.program.elements.Element;
import djera.analyzer.program.elements.PinDefinition;
import djera.analyzer.program.elements.Port;
import djera.analyzer.program.elements.TickResult;

/** Imported from the saved LAD manual: ProgKOP2MenUS/10867183243/23683034763.htm. */
public final class NormallyClosedContactElement extends Element {
    public NormallyClosedContactElement() {
        super("---| / |---",
                "---| / |---: Normally closed contact (S7-1200, S7-1500)",
                "ProgKOP2MenUS/10867183243/23683034763.htm",
                new PinDefinition("<Operand>", PinDefinition.Direction.INPUT, "BOOL", "I, Q, M, D, L or constant", "I, Q, M, D, L, T, C or constant", "Operand whose signal state is queried."),
                new PinDefinition("in", PinDefinition.Direction.INPUT, "BOOL", "Ladder incoming RLO (graph pin)"),
                new PinDefinition("out", PinDefinition.Direction.OUTPUT, "BOOL", "Ladder outgoing RLO (graph pin)"));
    }

    @Override
    public boolean isImplemented() { return true; }

    @Override
    public TickResult tick() {
        return execute(() -> {
            Object value = input("<Operand>").value;
            boolean operand = value != null && value != Unknown.VALUE && bool("<Operand>");
            write("out", bool("in") & !operand);
        });
    }
}
