package djera.analyzer.program.elements.instructions;

import djera.analyzer.program.elements.Element;
import djera.analyzer.program.elements.PinDefinition;
import djera.analyzer.program.elements.Port;
import djera.analyzer.program.elements.TickResult;

/** Imported from the saved LAD manual: ProgKOP2MenUS/10867183243/58830387851.htm. */
public final class NotNullElement extends Element {
    public NotNullElement() {
        super("NOT_NULL",
                "NOT_NULL: Check for UNEQUALS NULL pointer (S7-1200, S7-1500)",
                "ProgKOP2MenUS/10867183243/58830387851.htm",
                new PinDefinition("<Operand>", PinDefinition.Direction.INPUT, "VARIANT or REF_TO <data type>", "L (The declaration is possible in the \"Input\", \"InOut\" and \"Temp\" sections of the block interface.)", "Operand that is compared for UNEQUALS NULL"));
    }

    @Override
    public boolean isImplemented() { return false; }

    @Override
    public TickResult tick() {
        return unsupported("Instruction definition imported; NOT_NULL execution is not implemented");
    }
}
