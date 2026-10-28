package djera.analyzer.program.elements.instructions;

import djera.analyzer.program.elements.Element;
import djera.analyzer.program.elements.PinDefinition;
import djera.analyzer.program.elements.Port;
import djera.analyzer.program.elements.TickResult;

/** Imported from the saved LAD manual: ProgKOP2MenUS/10867183243/10152262667.htm. */
public final class ResetBfElement extends Element {
    public ResetBfElement() {
        super("RESET_BF",
                "RESET_BF: Reset bit field (S7-1200, S7-1500)",
                "ProgKOP2MenUS/10867183243/10152262667.htm",
                new PinDefinition("<Operand1>", PinDefinition.Direction.INPUT, "UINT", "Constant", "Number of bits to be reset"),
                new PinDefinition("<Operand2>", PinDefinition.Direction.OUTPUT, "BOOL", "I, Q, M With a DB or an instance DB, an element of an ARRAY[..] of BOOL", "Pointer to the first bit to be reset."));
    }

    @Override
    public boolean isImplemented() { return false; }

    @Override
    public TickResult tick() {
        return unsupported("Instruction definition imported; RESET_BF execution is not implemented");
    }
}
