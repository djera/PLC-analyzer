package djera.analyzer.program.elements.instructions;

import djera.analyzer.program.elements.Element;
import djera.analyzer.program.elements.PinDefinition;
import djera.analyzer.program.elements.Port;
import djera.analyzer.program.elements.TickResult;

/** Imported from the saved LAD manual: ProgKOP2MenUS/10867183243/10867188619.htm. */
public final class InvertRloElement extends Element {
    public InvertRloElement() {
        super("--|NOT|--",
                "--|NOT|--: Invert RLO (S7-1200, S7-1500)",
                "ProgKOP2MenUS/10867183243/10867188619.htm",
                new PinDefinition("in", PinDefinition.Direction.INPUT, "BOOL", "Ladder incoming RLO (graph pin)"),
                new PinDefinition("out", PinDefinition.Direction.OUTPUT, "BOOL", "Ladder outgoing RLO (graph pin)"));
    }

    @Override
    public boolean isImplemented() { return true; }

    @Override
    public TickResult tick() {
        return execute(() -> {
            write("out", !bool("in"));
        });
    }
}
