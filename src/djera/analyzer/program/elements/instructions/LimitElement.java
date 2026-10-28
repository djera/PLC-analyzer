package djera.analyzer.program.elements.instructions;

import djera.analyzer.program.elements.Element;
import djera.analyzer.program.elements.PinDefinition;
import djera.analyzer.program.elements.Port;
import djera.analyzer.program.elements.TickResult;

/** Imported from the saved LAD manual: ProgKOP2MenUS/10867183243/25917089163.htm. */
public final class LimitElement extends Element {
    public LimitElement() {
        super("LIMIT",
                "LIMIT: Set limit value (S7-1200, S7-1500)",
                "ProgKOP2MenUS/10867183243/25917089163.htm",
                new PinDefinition("EN", PinDefinition.Direction.INPUT, "BOOL", "BOOL", "I, Q, M, D, L or constant", "Enable input"),
                new PinDefinition("ENO", PinDefinition.Direction.OUTPUT, "BOOL", "BOOL", "I, Q, M, D, L", "Enable output"),
                new PinDefinition("MN", PinDefinition.Direction.INPUT, "Integers, floating-point numbers, TIME, TOD, DATE, DTL, DT", "Integers, floating-point numbers, TIME, LTIME, TOD, LTOD, DATE, LDT, DTL, DT", "I, Q, M, D, L, P, or constant", "Low limit"),
                new PinDefinition("IN", PinDefinition.Direction.INPUT, "Integers, floating-point numbers, TIME, TOD, DATE, DTL, DT", "Integers, floating-point numbers, TIME, LTIME, TOD, LTOD, DATE, LDT, DTL, DT", "I, Q, M, D, L, P, or constant", "Input value"),
                new PinDefinition("MX", PinDefinition.Direction.INPUT, "Integers, floating-point numbers, TIME, TOD, DATE, DTL, DT", "Integers, floating-point numbers, TIME, LTIME, TOD, LTOD, DATE, LDT, DTL, DT", "I, Q, M, D, L, P, or constant", "High limit"),
                new PinDefinition("OUT", PinDefinition.Direction.OUTPUT, "Integers, floating-point numbers, TIME, TOD, DATE, DTL, DT", "Integers, floating-point numbers, TIME, LTIME, TOD, LTOD, DATE, LDT, DTL, DT", "I, Q, M, D, L, P", "Result"));
    }

    @Override
    public boolean isImplemented() { return true; }

    @Override
    public TickResult tick() {
        return execute(() -> {
            boolean integers = integerOperation("OUT", "MN", "IN", "MX");
            if (compareNumbers("MN", "MX") > 0) throw new IllegalArgumentException("MN exceeds MX");
            if (integers) writeInteger("OUT", integer("IN").max(integer("MN")).min(integer("MX")));
            else writeFloating("OUT", Math.max(floating("MN"), Math.min(floating("MX"), floating("IN"))));
        });
    }
}
