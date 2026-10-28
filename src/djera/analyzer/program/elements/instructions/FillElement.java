package djera.analyzer.program.elements.instructions;

import djera.analyzer.program.elements.Element;
import djera.analyzer.program.elements.PinDefinition;
import djera.analyzer.program.elements.Port;
import djera.analyzer.program.elements.TickResult;

/** Imported from the saved LAD manual: ProgKOP2MenUS/10867183243/38331125899.htm. */
public final class FillElement extends Element {
    public FillElement() {
        super("FILL",
                "FILL: Fill block (S7-1500)",
                "ProgKOP2MenUS/10867183243/38331125899.htm",
                new PinDefinition("EN", PinDefinition.Direction.INPUT, "BOOL", "I, Q, M, D, L, T, C or constant", "Enable input"),
                new PinDefinition("ENO", PinDefinition.Direction.OUTPUT, "BOOL", "I, Q, M, D, L", "Enable output"),
                new PinDefinition("BVAL", PinDefinition.Direction.INPUT, "VARIANT", "I, Q, M, D, L, P", "Specification of the memory area (source area), the content of which is used to fill the destination area at the BLK parameter."),
                new PinDefinition("RET_VAL", PinDefinition.Direction.OUTPUT, "INT", "I, Q, M, D, L, P", "Error information: If an error occurs during execution of the instruction, an error code is output at the RET_VAL parameter."),
                new PinDefinition("BLK", PinDefinition.Direction.OUTPUT, "VARIANT", "I, Q, M, D, L, P", "Specification of the memory area that will be filled with the content of the source area.", "Declaration: Output 1)"));
    }

    @Override
    public boolean isImplemented() { return false; }

    @Override
    public TickResult tick() {
        return unsupported("Instruction definition imported; FILL execution is not implemented");
    }
}
