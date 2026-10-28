package djera.analyzer.program.elements.instructions;

import djera.analyzer.program.elements.Element;
import djera.analyzer.program.elements.PinDefinition;
import djera.analyzer.program.elements.Port;
import djera.analyzer.program.elements.TickResult;

/** Imported from the saved LAD manual: ProgKOP2MenUS/10867183243/10152262027.htm. */
public final class SetBfElement extends Element {
    public SetBfElement() {
        super("SET_BF",
                "SET_BF: Set bit field (S7-1200, S7-1500)",
                "ProgKOP2MenUS/10867183243/10152262027.htm",
                new PinDefinition("<Operand1>", PinDefinition.Direction.INPUT, "UINT", "Constant", "Number of bits to be set"),
                new PinDefinition("<Operand2>", PinDefinition.Direction.OUTPUT, "BOOL", "I, Q, M In the case of a DB or an IDB, an element of an ARRAY[..] of BOOL", "Pointer to the first bit to be set."));
    }

    @Override
    public boolean isImplemented() { return false; }

    @Override
    public TickResult tick() {
        return unsupported("Instruction definition imported; SET_BF execution is not implemented");
    }
}
