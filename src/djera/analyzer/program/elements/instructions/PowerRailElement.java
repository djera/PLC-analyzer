package djera.analyzer.program.elements.instructions;

import djera.analyzer.program.elements.Element;
import djera.analyzer.program.elements.PinDefinition;
import djera.analyzer.program.elements.TickResult;

public final class PowerRailElement extends Element {
    public PowerRailElement() {
        super("Powerrail", "Ladder power rail", "",
                new PinDefinition("out", PinDefinition.Direction.OUTPUT, "BOOL"));
    }

    @Override
    public boolean isImplemented() { return true; }

    @Override
    public TickResult tick() { return execute(() -> write("out", true)); }
}
