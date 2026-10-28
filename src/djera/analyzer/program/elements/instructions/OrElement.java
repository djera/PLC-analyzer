package djera.analyzer.program.elements.instructions;

import djera.analyzer.program.elements.Element;
import djera.analyzer.program.elements.PinDefinition;
import djera.analyzer.program.elements.TickResult;

public final class OrElement extends Element {
    public OrElement() {
        super("O", "Ladder parallel branches", "",
                new PinDefinition("out", PinDefinition.Direction.OUTPUT, "BOOL"));
    }

    public void addInput(String name) {
        define(new PinDefinition(name, PinDefinition.Direction.INPUT, "BOOL"));
    }

    @Override
    public boolean isImplemented() { return true; }

    @Override
    public TickResult tick() {
        return execute(() -> {
            if (inputs.isEmpty()) throw new UnsupportedOperationException("No OR branches defined");
            boolean value = false;
            for (String name : inputs.keySet()) value |= bool(name);
            write("out", value);
        });
    }
}
