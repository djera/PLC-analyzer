package djera.analyzer.program.elements.instructions;

import java.math.BigInteger;
import java.util.List;

import djera.analyzer.program.elements.Element;
import djera.analyzer.program.elements.PinDefinition;
import djera.analyzer.program.elements.Port;
import djera.analyzer.program.elements.TickResult;

/** Imported from the saved LAD manual: ProgKOP2MenUS/10867183243/10625778443.htm. */
public final class MulElement extends Element {
    public MulElement() {
        super("MUL",
                "MUL: Multiply (S7-1200, S7-1500)",
                "ProgKOP2MenUS/10867183243/10625778443.htm",
                new PinDefinition("EN", PinDefinition.Direction.INPUT, "BOOL", "I, Q, M, D, L or constant", "Enable input"),
                new PinDefinition("ENO", PinDefinition.Direction.OUTPUT, "BOOL", "I, Q, M, D, L", "Enable output"),
                new PinDefinition("IN1", PinDefinition.Direction.INPUT, "Integers, floating-point numbers", "I, Q, M, D, L, P, or constant", "Multiplier"),
                new PinDefinition("IN2", PinDefinition.Direction.INPUT, "Integers, floating-point numbers", "I, Q, M, D, L, P, or constant", "Number being multiplied"),
                new PinDefinition("OUT", PinDefinition.Direction.OUTPUT, "Integers, floating-point numbers", "I, Q, M, D, L, P", "Product"));
    }

    @Override
    public boolean isImplemented() { return true; }

    @Override
    public TickResult tick() {
        return execute(() -> {
            List<String> names = numberedInputs();
            if (integerOperation("OUT", names.toArray(new String[0]))) {
                BigInteger value = integer(names.get(0));
                for (String name : names.subList(1, names.size())) value = value.multiply(integer(name));
                writeInteger("OUT", value);
            } else {
                double value = floating(names.get(0));
                for (String name : names.subList(1, names.size())) {
                    value = value * floating(name);
                    if ("REAL".equals(type("OUT"))) value = (float) value;
                }
                writeFloating("OUT", value);
            }
        });
    }

    public Port addIn(int number) {
        if (number < 1) throw new IllegalArgumentException("Pin number must be positive");
        return define(new PinDefinition("IN" + number, PinDefinition.Direction.INPUT, "Integers, floating-point numbers", "I, Q, M, D, L, P, or constant", "Optional input values that can be multiplied."));
    }
}
