package djera.analyzer.program.elements.instructions;

import java.math.BigInteger;
import com.google.gson.JsonObject;
import djera.analyzer.program.LadderRenderer;
import djera.analyzer.program.elements.Element;
import djera.analyzer.program.elements.PinDefinition;
import djera.analyzer.program.elements.TickResult;

public final class ShrElement extends Element {
    public ShrElement() {
        super("SHR", "SHR: Shift right", "",
            new PinDefinition("EN", PinDefinition.Direction.INPUT, "BOOL"),
            new PinDefinition("ENO", PinDefinition.Direction.OUTPUT, "BOOL"),
            new PinDefinition("IN", PinDefinition.Direction.INPUT, "Bit strings, integers"),
            new PinDefinition("N", PinDefinition.Direction.INPUT, "Unsigned integers"),
            new PinDefinition("OUT", PinDefinition.Direction.OUTPUT, "Bit strings, integers"));
    }
    @Override public boolean isImplemented() { return true; }
    @Override public TickResult tick() {
        return execute(() -> {
            JsonObject values = new JsonObject(); values.addProperty("in", read("IN").toString()); values.addProperty("n", read("N").toString());
            JsonObject result = LadderRenderer.calculateAssignment("SHR", values, type("OUT"));
            if (!result.get("status").getAsString().equals("OK")) throw new IllegalArgumentException(result.get("reason").getAsString());
            write("OUT", new BigInteger(result.get("value").getAsString()));
        });
    }
}
