package djera.analyzer.program.elements.instructions;

import djera.analyzer.program.elements.Element;
import djera.analyzer.program.elements.PinDefinition;
import djera.analyzer.program.elements.Port;
import djera.analyzer.program.elements.TickResult;

/** Imported from the saved LAD manual: ProgKOP2MenUS/10867183243/23910881803.htm. */
public final class AtanElement extends Element {
    public AtanElement() {
        super("ATAN",
                "ATAN: Form arctangent value (S7-1200, S7-1500)",
                "ProgKOP2MenUS/10867183243/23910881803.htm",
                new PinDefinition("EN", PinDefinition.Direction.INPUT, "BOOL", "I, Q, M, D, L or constant", "Enable input"),
                new PinDefinition("ENO", PinDefinition.Direction.OUTPUT, "BOOL", "I, Q, M, D, L", "Enable output"),
                new PinDefinition("IN", PinDefinition.Direction.INPUT, "Floating-point numbers", "I, Q, M, D, L, P, or constant", "Tangent value"),
                new PinDefinition("OUT", PinDefinition.Direction.OUTPUT, "Floating-point numbers", "I, Q, M, D, L, P", "Size of angle in radians"));
    }

    @Override
    public boolean isImplemented() { return true; }

    @Override
    public TickResult tick() {
        return execute(() -> {
            if (integerOperation("OUT", "IN")) throw new UnsupportedOperationException("Floating-point type required");
            writeFloating("OUT", Math.atan(floating("IN")));
        });
    }
}
