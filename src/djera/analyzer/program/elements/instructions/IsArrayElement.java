package djera.analyzer.program.elements.instructions;

import djera.analyzer.program.elements.Element;
import djera.analyzer.program.elements.PinDefinition;
import djera.analyzer.program.elements.Port;
import djera.analyzer.program.elements.TickResult;

/** Imported from the saved LAD manual: ProgKOP2MenUS/10867183243/58839798795.htm. */
public final class IsArrayElement extends Element {
    public IsArrayElement() {
        super("IS_ARRAY",
                "IS_ARRAY: Check for ARRAY (S7-1200, S7-1500)",
                "ProgKOP2MenUS/10867183243/58839798795.htm",
                new PinDefinition("<Operand>", PinDefinition.Direction.INPUT, "VARIANT, ResolvedSymbol", "L (The declaration is possible in the \"Input\", \"InOut\" and \"Temp\" sections of the block interface.)", "Operand that is queried for ARRAY"));
    }

    @Override
    public boolean isImplemented() { return false; }

    @Override
    public TickResult tick() {
        return unsupported("Instruction definition imported; IS_ARRAY execution is not implemented");
    }
}
