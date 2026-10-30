package djera.analyzer.program.elements.instructions;

import java.math.BigInteger;

import djera.analyzer.program.elements.Element;
import djera.analyzer.program.elements.PinDefinition;
import djera.analyzer.program.elements.Port;
import djera.analyzer.program.elements.TickResult;

/** Imported from the saved LAD manual: ProgKOP2MenUS/10867183243/10152320267.htm. */
public final class IncElement extends Element {
    public IncElement() {
        super("INC",
                "INC: Increment (S7-1200, S7-1500)",
                "ProgKOP2MenUS/10867183243/10152320267.htm",
                new PinDefinition("EN", PinDefinition.Direction.INPUT, "BOOL", "I, Q, M, D, L or constant", "Enable input"),
                new PinDefinition("ENO", PinDefinition.Direction.OUTPUT, "BOOL", "I, Q, M, D, L", "Enable output"),
                new PinDefinition("IN/OUT", PinDefinition.Direction.IN_OUT, "Integers", "I, Q, M, D, L", "Value to be incremented."));
    }

    @Override
    public boolean isImplemented() { return true; }

    @Override
    public TickResult tick() {
        return execute(() -> {
            writeInteger("IN/OUT", integer("IN/OUT").add(BigInteger.ONE));
        });
    }
}
