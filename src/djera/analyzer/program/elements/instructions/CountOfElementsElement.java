package djera.analyzer.program.elements.instructions;

import djera.analyzer.program.elements.Element;
import djera.analyzer.program.elements.PinDefinition;
import djera.analyzer.program.elements.Port;
import djera.analyzer.program.elements.TickResult;

/** Imported from the saved LAD manual: ProgKOP2MenUS/10867183243/58924986251.htm. */
public final class CountOfElementsElement extends Element {
    public CountOfElementsElement() {
        super("CountOfElements",
                "CountOfElements: Get number of ARRAY elements (S7-1200, S7-1500)",
                "ProgKOP2MenUS/10867183243/58924986251.htm",
                new PinDefinition("EN", PinDefinition.Direction.INPUT, "BOOL", "I, Q, M, D, L or constant", "Enable input"),
                new PinDefinition("ENO", PinDefinition.Direction.OUTPUT, "BOOL", "I, Q, M, D, L", "Enable output"),
                new PinDefinition("IN", PinDefinition.Direction.INPUT, "VARIANT, ResolvedSymbol", "L (The declaration is possible in the \"Input\", \"InOut\" and \"Temp\" sections of the block interface.)", "Tag to be queried"),
                new PinDefinition("RET_VAL", PinDefinition.Direction.OUTPUT, "UDINT", "I, Q, M, D, L", "Result of the instruction"));
    }

    @Override
    public boolean isImplemented() { return false; }

    @Override
    public TickResult tick() {
        return unsupported("Instruction definition imported; CountOfElements execution is not implemented");
    }
}
