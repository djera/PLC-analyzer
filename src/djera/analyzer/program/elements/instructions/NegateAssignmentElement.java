package djera.analyzer.program.elements.instructions;

import djera.analyzer.program.elements.Element;
import djera.analyzer.program.elements.PinDefinition;
import djera.analyzer.program.elements.Port;
import djera.analyzer.program.elements.TickResult;

/** Imported from the saved LAD manual: ProgKOP2MenUS/10867183243/10152248587.htm. */
public final class NegateAssignmentElement extends Element {
    public NegateAssignmentElement() {
        super("--( / )--",
                "--( / )--: Negate assignment (S7-1200, S7-1500)",
                "ProgKOP2MenUS/10867183243/10152248587.htm",
                new PinDefinition("<Operand>", PinDefinition.Direction.OUTPUT, "BOOL", "I, Q, M, D, L", "Operand to which the RLO is assigned."),
                new PinDefinition("in", PinDefinition.Direction.INPUT, "BOOL", "Ladder incoming RLO (graph pin)"),
                new PinDefinition("out", PinDefinition.Direction.OUTPUT, "BOOL", "Ladder outgoing RLO (graph pin)"));
    }

    @Override
    public boolean isImplemented() { return true; }

    @Override
    public TickResult tick() {
        return execute(() -> {
            boolean power = bool("in");
            write("<Operand>", !power);
            write("out", power);
        });
    }
}
