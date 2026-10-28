package djera.analyzer.program.elements.instructions;

import djera.analyzer.program.elements.Element;
import djera.analyzer.program.elements.PinDefinition;
import djera.analyzer.program.elements.Port;
import djera.analyzer.program.elements.TickResult;

/** Imported from the saved LAD manual: ProgKOP2MenUS/10867183243/58704357259.htm. */
public final class NeTypeElement extends Element {
    public NeTypeElement() {
        super("NE_Type",
                "NE_Type: Compare data type for UNEQUAL with the data type of a tag (S7-1200, S7-1500)",
                "ProgKOP2MenUS/10867183243/58704357259.htm",
                new PinDefinition("<Operand1>", PinDefinition.Direction.INPUT, "VARIANT", "L (The declaration is possible in the \"Input\", \"InOut\" and \"Temp\" sections of the block interface.)", "First operand"),
                new PinDefinition("<Operand2>", PinDefinition.Direction.INPUT, "Bit sequences, integers, floating-point numbers, timers, date and time, character strings, ARRAY, PLC data types", "I, Q, M, D, L", "I, Q, M, D, L, P", "Second operand"));
    }

    @Override
    public boolean isImplemented() { return false; }

    @Override
    public TickResult tick() {
        return unsupported("Instruction definition imported; NE_Type execution is not implemented");
    }
}
