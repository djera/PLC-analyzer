package djera.analyzer.program.elements.instructions;

import djera.analyzer.program.elements.Element;
import djera.analyzer.program.elements.PinDefinition;
import djera.analyzer.program.elements.Port;
import djera.analyzer.program.elements.TickResult;

/** Imported from the saved LAD manual: ProgKOP2MenUS/10867183243/10152492299.htm. */
public final class ScaleXElement extends Element {
    public ScaleXElement() {
        super("SCALE_X",
                "SCALE_X: Scale (S7-1200, S7-1500)",
                "ProgKOP2MenUS/10867183243/10152492299.htm",
                new PinDefinition("EN", PinDefinition.Direction.INPUT, "BOOL", "I, Q, M, D, L or constant", "Enable input"),
                new PinDefinition("ENO", PinDefinition.Direction.OUTPUT, "BOOL", "I, Q, M, D, L", "Enable output"),
                new PinDefinition("MIN", PinDefinition.Direction.INPUT, "Integers, floating-point numbers", "I, Q, M, D, L or constant", "Low limit of the value range"),
                new PinDefinition("VALUE", PinDefinition.Direction.INPUT, "Floating-point numbers", "I, Q, M, D, L or constant", "Value to be scaled. If you enter a constant, you must declare it."),
                new PinDefinition("MAX", PinDefinition.Direction.INPUT, "Integers, floating-point numbers", "I, Q, M, D, L or constant", "High limit of the value range"),
                new PinDefinition("OUT", PinDefinition.Direction.OUTPUT, "Integers, floating-point numbers", "I, Q, M, D, L", "Result of scaling"));
    }

    @Override
    public boolean isImplemented() { return false; }

    @Override
    public TickResult tick() {
        return unsupported("Instruction definition imported; SCALE_X execution is not implemented");
    }
}
