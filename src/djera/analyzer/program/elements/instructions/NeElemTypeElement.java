package djera.analyzer.program.elements.instructions;

import djera.analyzer.program.elements.Element;
import djera.analyzer.program.elements.PinDefinition;
import djera.analyzer.program.elements.Port;
import djera.analyzer.program.elements.TickResult;

/** Imported from the saved LAD manual: ProgKOP2MenUS/10867183243/58869218187.htm. */
public final class NeElemTypeElement extends Element {
    public NeElemTypeElement() {
        super("NE_ElemType",
                "NE_ElemType: Compare data type of an ARRAY element for UNEQUAL with the data type of a tag (S7-1200, S7-1500)",
                "ProgKOP2MenUS/10867183243/58869218187.htm",
                new PinDefinition("<Operand1>", PinDefinition.Direction.INPUT, "VARIANT", "L (The declaration is possible in the \"Input\", \"InOut\" and \"Temp\" sections of the block interface.)", "First operand"),
                new PinDefinition("<Operand2>", PinDefinition.Direction.INPUT, "Bit strings, integers, floating-point numbers, timers, date and time, character strings, ARRAY, PLC data types", "I, Q, M, D, L", "I, Q, M, D, L, P", "Second operand"));
    }

    @Override
    public boolean isImplemented() { return false; }

    @Override
    public TickResult tick() {
        return unsupported("Instruction definition imported; NE_ElemType execution is not implemented");
    }
}
