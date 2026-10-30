package djera.analyzer.program.elements.instructions;

import java.math.BigInteger;

import djera.analyzer.program.elements.Element;
import djera.analyzer.program.elements.PinDefinition;
import djera.analyzer.program.elements.Port;
import djera.analyzer.program.elements.TickResult;

/** Imported from the saved LAD manual: ProgKOP2MenUS/10867183243/67427860875.htm. */
public final class ModElement extends Element {
    public ModElement() {
        super("MOD",
                "MOD: Return remainder of division (S7-1200, S7-1500)",
                "ProgKOP2MenUS/10867183243/67427860875.htm",
                new PinDefinition("EN", PinDefinition.Direction.INPUT, "BOOL", "I, Q, M, D, L or constant", "Enable input"),
                new PinDefinition("ENO", PinDefinition.Direction.OUTPUT, "BOOL", "I, Q, M, D, L", "Enable output"),
                new PinDefinition("IN1", PinDefinition.Direction.INPUT, "Integers", "I, Q, M, D, L, P, or constant", "Dividend"),
                new PinDefinition("IN2", PinDefinition.Direction.INPUT, "Integers", "I, Q, M, D, L, P, or constant", "Divisor"),
                new PinDefinition("OUT", PinDefinition.Direction.OUTPUT, "Integers", "I, Q, M, D, L, P", "Remainder of division"));
    }

    @Override
    public boolean isImplemented() { return true; }

    @Override
    public TickResult tick() {
        return execute(() -> {
            if (!integerOperation("OUT", "IN1", "IN2")) throw new UnsupportedOperationException("MOD requires integers");
            BigInteger divisor = integer("IN2");
            if (divisor.signum() == 0) throw new UnsupportedOperationException("MOD by zero needs CPU/type-specific semantics");
            writeInteger("OUT", integer("IN1").remainder(divisor));
        });
    }
}
