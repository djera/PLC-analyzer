package djera.analyzer.program.elements.instructions;

import java.math.BigInteger;

import djera.analyzer.program.elements.Element;
import djera.analyzer.program.elements.PinDefinition;
import djera.analyzer.program.elements.TickResult;
import djera.analyzer.program.LadderRenderer;
import com.google.gson.JsonObject;

public final class OrElement extends Element {
    private final boolean typed;

    public OrElement() {
        this(false);
    }

    public OrElement(boolean typed) {
        super(typed ? "OR" : "O", typed ? "OR logic operation" : "Ladder parallel branches", "",
            typed ? new PinDefinition[] {
                new PinDefinition("EN", PinDefinition.Direction.INPUT, "BOOL"),
                new PinDefinition("ENO", PinDefinition.Direction.OUTPUT, "BOOL"),
                new PinDefinition("IN1", PinDefinition.Direction.INPUT, "Bit strings"),
                new PinDefinition("IN2", PinDefinition.Direction.INPUT, "Bit strings"),
                new PinDefinition("OUT", PinDefinition.Direction.OUTPUT, "Bit strings")
            } : new PinDefinition[] { new PinDefinition("out", PinDefinition.Direction.OUTPUT, "BOOL") });
        this.typed = typed;
    }

    public void addInput(String name) {
        define(new PinDefinition(name, PinDefinition.Direction.INPUT, "BOOL"));
    }

    public void addIn(int index) {
        if (index < 3 || index > 1024) throw new IllegalArgumentException("Invalid OR input index");
        define(new PinDefinition("IN" + index, PinDefinition.Direction.INPUT, "Bit strings"));
    }

    @Override
    public boolean isImplemented() { return true; }

    @Override
    public TickResult tick() {
        return execute(() -> {
            if (typed) {
                JsonObject values = new JsonObject(); int count = 0;
                for (String name : inputs.keySet()) {
                    if (!name.matches("IN[0-9]+")) continue;
                    count++;
                    Object value = inputs.get(name).value;
                    if (value != null && value != Unknown.VALUE) values.addProperty(name, value.toString());
                }
                JsonObject result = LadderRenderer.calculateOr(values, type("OUT"), count);
                if (!"OK".equals(result.get("status").getAsString())) throw new IllegalArgumentException(result.get("reason").getAsString());
                String selected = result.get("outputType").getAsString(); output("OUT").type = selected;
                write("OUT", "BOOL".equals(selected) ? result.get("value").getAsBoolean() : new BigInteger(result.get("value").getAsString()));
                return;
            }
            if (inputs.isEmpty()) throw new UnsupportedOperationException("No OR branches defined");
            boolean value = false;
            for (String name : inputs.keySet()) value |= bool(name);
            write("out", value);
        });
    }
}
