package djera.analyzer.program.elements.instructions;

import djera.analyzer.program.elements.Element;
import djera.analyzer.program.elements.PinDefinition;
import djera.analyzer.program.elements.Port;
import djera.analyzer.program.elements.TickResult;

/** Imported from the saved LAD manual: ProgKOP2MenUS/10867183243/10152322571.htm. */
public final class ExptElement extends Element {
    public ExptElement() {
        super("EXPT",
                "EXPT: Exponentiate (S7-1200, S7-1500)",
                "ProgKOP2MenUS/10867183243/10152322571.htm",
                new PinDefinition("EN", PinDefinition.Direction.INPUT, "BOOL", "I, Q, M, D, L or constant", "Enable input"),
                new PinDefinition("ENO", PinDefinition.Direction.OUTPUT, "BOOL", "I, Q, M, D, L", "Enable output"),
                new PinDefinition("IN1", PinDefinition.Direction.INPUT, "Floating-point numbers", "I, Q, M, D, L, P, or constant", "Base value"),
                new PinDefinition("IN2", PinDefinition.Direction.INPUT, "Integers, floating-point numbers", "I, Q, M, D, L, P, or constant", "Value with which the base value is exponentiated"),
                new PinDefinition("OUT", PinDefinition.Direction.OUTPUT, "Floating-point numbers", "I, Q, M, D, L, P", "Result"));
    }

    @Override
    public boolean isImplemented() { return false; }

    @Override
    public TickResult tick() {
        return unsupported("Instruction definition imported; EXPT execution is not implemented");
    }
}
