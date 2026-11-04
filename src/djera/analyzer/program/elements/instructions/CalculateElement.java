package djera.analyzer.program.elements.instructions;

import djera.analyzer.program.elements.Element;
import djera.analyzer.program.elements.PinDefinition;
import djera.analyzer.program.elements.Port;
import djera.analyzer.program.elements.TickResult;
import com.google.gson.JsonObject;
import djera.analyzer.program.LadderRenderer;

/** Imported from the saved LAD manual: ProgKOP2MenUS/10867183243/19253821835.htm. */
public final class CalculateElement extends Element {
    private String equation = "";

    public void setEquation(String equation) { this.equation = equation; }
    public CalculateElement() {
        super("CALCULATE",
                "CALCULATE: Calculate (S7-1200, S7-1500)",
                "ProgKOP2MenUS/10867183243/19253821835.htm",
                new PinDefinition("EN", PinDefinition.Direction.INPUT, "BOOL", "I, Q, M, D, L or constant", "Enable input"),
                new PinDefinition("ENO", PinDefinition.Direction.OUTPUT, "BOOL", "I, Q, M, D, L", "Enable output"),
                new PinDefinition("IN1", PinDefinition.Direction.INPUT, "Bit strings, integers, floating-point numbers", "I, Q, M, D, L, P, or constant", "First available input"),
                new PinDefinition("IN2", PinDefinition.Direction.INPUT, "Bit strings, integers, floating-point numbers", "I, Q, M, D, L, P, or constant", "Second available input"),
                new PinDefinition("OUT", PinDefinition.Direction.OUTPUT, "Bit strings, integers, floating-point numbers", "I, Q, M, D, L, P", "Output to which the end result is to be transferred."));
    }

    @Override
    public boolean isImplemented() { return true; }

    @Override
    public TickResult tick() {
        return execute(() -> {
            JsonObject values = new JsonObject();
            for (String name : inputs.keySet()) {
                if (!name.matches("IN[0-9]+")) continue;
                Object value = inputs.get(name).value;
                if (value != null && value != Unknown.VALUE) values.addProperty(name, value.toString());
            }
            JsonObject result = LadderRenderer.calculateEquation(equation, values, type("OUT"));
            if (!"OK".equals(result.get("status").getAsString())) throw new IllegalArgumentException(result.get("reason").getAsString());
            writeFloating("OUT", result.get("value").getAsDouble());
        });
    }

    public Port addIn(int number) {
        if (number < 1) throw new IllegalArgumentException("Pin number must be positive");
        return define(new PinDefinition("IN" + number, PinDefinition.Direction.INPUT, "Bit strings, integers, floating-point numbers", "I, Q, M, D, L, P, or constant", "Additionally inserted inputs"));
    }
}
