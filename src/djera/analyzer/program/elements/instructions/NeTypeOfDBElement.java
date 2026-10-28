package djera.analyzer.program.elements.instructions;

import djera.analyzer.program.elements.Element;
import djera.analyzer.program.elements.PinDefinition;
import djera.analyzer.program.elements.Port;
import djera.analyzer.program.elements.TickResult;

/** Imported from the saved LAD manual: ProgKOP2MenUS/10867183243/99620156427.htm. */
public final class NeTypeOfDBElement extends Element {
    public NeTypeOfDBElement() {
        super("NE_TypeOfDB",
                "NE_TypeOfDB: Compare data type of an indirectly addressed DB for UNEQUAL with a data type (S7-1200, S7-1500)",
                "ProgKOP2MenUS/10867183243/99620156427.htm",
                new PinDefinition("<Operand1>", PinDefinition.Direction.INPUT, "DB_ANY", "L (The declaration is possible in the \"Input\", \"InOut\" and \"Temp\" sections of the block interface.)", "First operand"),
                new PinDefinition("<Operand2>", PinDefinition.Direction.INPUT, "TYPE_ID", "I, Q, M, D, L", "I, Q, M, D, L, P", "Second operand"));
    }

    @Override
    public boolean isImplemented() { return false; }

    @Override
    public TickResult tick() {
        return unsupported("Instruction definition imported; NE_TypeOfDB execution is not implemented");
    }
}
