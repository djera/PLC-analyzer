package djera.analyzer.program.elements.instructions;

import djera.analyzer.program.elements.Element;
import djera.analyzer.program.elements.PinDefinition;
import djera.analyzer.program.elements.Port;
import djera.analyzer.program.elements.TickResult;

/** Imported from the saved LAD manual: ProgKOP2MenUS/10867183243/58954370059.htm. */
public final class VariantGetElement extends Element {
    public VariantGetElement() {
        super("VariantGet",
                "VariantGet: Read out VARIANT tag value (S7-1200, S7-1500)",
                "ProgKOP2MenUS/10867183243/58954370059.htm",
                new PinDefinition("EN", PinDefinition.Direction.INPUT, "BOOL", "I, Q, M, D, L or constant", "I, Q, M, D, L or constant", "Enable input"),
                new PinDefinition("ENO", PinDefinition.Direction.OUTPUT, "BOOL", "I, Q, M, D, L", "I, Q, M, D, L", "Enable output"),
                new PinDefinition("SRC", PinDefinition.Direction.INPUT, "VARIANT", "L (The declaration is possible in the \"Input\", \"InOut\" and \"Temp\" sections of the block interface.)", "Tag to be read"),
                new PinDefinition("DST", PinDefinition.Direction.OUTPUT, "Bit strings, integers, floating-point numbers, timers, date and time, character strings, ARRAY elements, PLC data types", "I, Q, M, D, L", "I, Q, M, D, L, P", "Result of the instruction"));
    }

    @Override
    public boolean isImplemented() { return false; }

    @Override
    public TickResult tick() {
        return unsupported("Instruction definition imported; VariantGet execution is not implemented");
    }
}
