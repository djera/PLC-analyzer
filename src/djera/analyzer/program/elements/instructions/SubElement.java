package djera.analyzer.program.elements.instructions;

import djera.analyzer.program.elements.Element;
import djera.analyzer.program.elements.PinDefinition;
import djera.analyzer.program.elements.Port;
import djera.analyzer.program.elements.TickResult;

/** Imported from the saved LAD manual: ProgKOP2MenUS/10867183243/10625777675.htm. */
public final class SubElement extends Element {
    public SubElement() {
        super("SUB",
                "SUB: Subtract (S7-1200, S7-1500)",
                "ProgKOP2MenUS/10867183243/10625777675.htm",
                new PinDefinition("EN", PinDefinition.Direction.INPUT, "BOOL", "I, Q, M, D, L or constant", "Enable input"),
                new PinDefinition("ENO", PinDefinition.Direction.OUTPUT, "BOOL", "I, Q, M, D, L", "Enable output"),
                new PinDefinition("IN1", PinDefinition.Direction.INPUT, "Integers, floating-point numbers", "I, Q, M, D, L, P, or constant", "Minuend"),
                new PinDefinition("IN2", PinDefinition.Direction.INPUT, "Integers, floating-point numbers", "I, Q, M, D, L, P, or constant", "Subtracting"),
                new PinDefinition("OUT", PinDefinition.Direction.OUTPUT, "Integers, floating-point numbers", "I, Q, M, D, L, P", "Difference"));
    }

    @Override
    public boolean isImplemented() { return true; }

    @Override
    public TickResult tick() {
        return execute(() -> {
            if (integerOperation("OUT", "IN1", "IN2")) writeInteger("OUT", integer("IN1").subtract(integer("IN2")));
            else writeFloating("OUT", floating("IN1") - floating("IN2"));
        });
    }
}
