package djera.analyzer.program.elements.instructions;

import djera.analyzer.program.elements.Element;
import djera.analyzer.program.elements.PinDefinition;
import djera.analyzer.program.elements.Port;
import djera.analyzer.program.elements.TickResult;

/** Imported from the saved LAD manual: ProgKOP2MenUS/10867183243/23684476427.htm. */
public final class ResetOutputElement extends Element {
    public ResetOutputElement() {
        super("---( R )---",
                "---( R )---: Reset output (S7-1200, S7-1500)",
                "ProgKOP2MenUS/10867183243/23684476427.htm",
                new PinDefinition("<Operand>", PinDefinition.Direction.OUTPUT, "BOOL", "I, Q, M, D, L", "I, Q, M, D, L, T, C", "Operand that is reset when RLO = \"1\"."),
                new PinDefinition("in", PinDefinition.Direction.INPUT, "BOOL", "Ladder incoming RLO (graph pin)"),
                new PinDefinition("out", PinDefinition.Direction.OUTPUT, "BOOL", "Ladder outgoing RLO (graph pin)"));
    }

    @Override
    public boolean isImplemented() { return true; }

    @Override
    public TickResult tick() {
        return execute(() -> {
            boolean power = bool("in");
            if (power) write("<Operand>", false);
            write("out", power);
        });
    }
}
