package djera.analyzer.program.elements.instructions;

import djera.analyzer.program.elements.Element;
import djera.analyzer.program.elements.PinDefinition;
import djera.analyzer.program.elements.Port;
import djera.analyzer.program.elements.TickResult;

/** Imported from the saved LAD manual: ProgKOP2MenUS/10867183243/38331120779.htm. */
public final class BlkmovElement extends Element {
    public BlkmovElement() {
        super("BLKMOV",
                "BLKMOV: Move block (S7-1500)",
                "ProgKOP2MenUS/10867183243/38331120779.htm",
                new PinDefinition("EN", PinDefinition.Direction.INPUT, "BOOL", "I, Q, M, D, L, T, C or constant", "Enable input"),
                new PinDefinition("ENO", PinDefinition.Direction.OUTPUT, "BOOL", "I, Q, M, D, L", "Enable output"),
                new PinDefinition("SRCBLK", PinDefinition.Direction.INPUT, "VARIANT", "I, Q, M, D, L, P", "Specifies the memory area to be moved (source area)."),
                new PinDefinition("RET_VAL", PinDefinition.Direction.OUTPUT, "INT", "I, Q, M, D, L, P", "Error information: If an error occurs during execution of the instruction, an error code is output at the RET_VAL parameter."),
                new PinDefinition("DSTBLK", PinDefinition.Direction.OUTPUT, "VARIANT", "I, Q, M, D, L, P", "Specifies the memory area to which the block is to be moved (destination area).", "Declaration: Output 1)"));
    }

    @Override
    public boolean isImplemented() { return false; }

    @Override
    public TickResult tick() {
        return unsupported("Instruction definition imported; BLKMOV execution is not implemented");
    }
}
