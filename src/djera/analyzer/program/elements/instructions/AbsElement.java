package djera.analyzer.program.elements.instructions;

import djera.analyzer.program.elements.Element;
import djera.analyzer.program.elements.PinDefinition;
import djera.analyzer.program.elements.Port;
import djera.analyzer.program.elements.TickResult;

/** Imported from the saved LAD manual: ProgKOP2MenUS/10867183243/10867223435.htm. */
public final class AbsElement extends Element {
    public AbsElement() {
        super("ABS",
                "ABS: Form absolute value (S7-1200, S7-1500)",
                "ProgKOP2MenUS/10867183243/10867223435.htm",
                new PinDefinition("EN", PinDefinition.Direction.INPUT, "BOOL", "BOOL", "I, Q, M, D, L or constant", "Enable input"),
                new PinDefinition("ENO", PinDefinition.Direction.OUTPUT, "BOOL", "BOOL", "I, Q, M, D, L", "Enable output"),
                new PinDefinition("IN", PinDefinition.Direction.INPUT, "SINT, INT, DINT, floating-point numbers", "SINT, INT, DINT, LINT, floating-point numbers", "I, Q, M, D, L, P, or constant", "Input value"),
                new PinDefinition("OUT", PinDefinition.Direction.OUTPUT, "SINT, INT, DINT, floating-point numbers", "SINT, INT, DINT, LINT, floating-point numbers", "I, Q, M, D, L, P", "Absolute value of the input value"));
    }

    @Override
    public boolean isImplemented() { return true; }

    @Override
    public TickResult tick() {
        return execute(() -> {
            if (integerOperation("OUT", "IN")) writeInteger("OUT", integer("IN").abs());
            else writeFloating("OUT", Math.abs(floating("IN")));
        });
    }
}
