package djera.analyzer.program.elements.instructions;

import java.math.BigInteger;
import java.util.List;

import djera.analyzer.program.elements.Element;
import djera.analyzer.program.elements.PinDefinition;
import djera.analyzer.program.elements.Port;
import djera.analyzer.program.elements.TickResult;

/** Imported from the saved LAD manual: ProgKOP2MenUS/10867183243/10570936203.htm. */
public final class MinElement extends Element {
    public MinElement() {
        super("MIN",
                "MIN: Get minimum (S7-1200, S7-1500)",
                "ProgKOP2MenUS/10867183243/10570936203.htm",
                new PinDefinition("EN", PinDefinition.Direction.INPUT, "BOOL", "I, Q, M, D, L or constant", "Enable input"),
                new PinDefinition("ENO", PinDefinition.Direction.OUTPUT, "BOOL", "I, Q, M, D, L", "Enable output"),
                new PinDefinition("IN1", PinDefinition.Direction.INPUT, "Integers, floating-point numbers, DTL, DT", "I, Q, M, D, L, P, or constant", "First input value"),
                new PinDefinition("IN2", PinDefinition.Direction.INPUT, "Integers, floating-point numbers, DTL, DT", "I, Q, M, D, L, P, or constant", "Second input value"),
                new PinDefinition("OUT", PinDefinition.Direction.OUTPUT, "Integers, floating-point numbers, DTL, DT", "I, Q, M, D, L, P", "Result"));
    }

    @Override
    public boolean isImplemented() { return true; }

    @Override
    public TickResult tick() {
        return execute(() -> {
            List<String> names = numberedInputs();
            if (integerOperation("OUT", names.toArray(new String[0]))) {
                BigInteger value = integer(names.get(0));
                for (String name : names.subList(1, names.size())) value = value.min(integer(name));
                writeInteger("OUT", value);
            } else {
                double value = floating(names.get(0));
                for (String name : names.subList(1, names.size())) {
                    value = Math.min(value, floating(name));
                    if ("REAL".equals(type("OUT"))) value = (float) value;
                }
                writeFloating("OUT", value);
            }
        });
    }

    public Port addIn(int number) {
        if (number < 1) throw new IllegalArgumentException("Pin number must be positive");
        return define(new PinDefinition("IN" + number, PinDefinition.Direction.INPUT, "Integers, floating-point numbers, DTL, DT", "I, Q, M, D, L, P, or constant", "Additionally inserted inputs whose values are to be compared"));
    }
}
