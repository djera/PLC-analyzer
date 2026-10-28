package djera.analyzer.program.elements.instructions;

import djera.analyzer.program.elements.Element;
import djera.analyzer.program.elements.PinDefinition;
import djera.analyzer.program.elements.Port;
import djera.analyzer.program.elements.TickResult;

/** Imported from the saved LAD manual: ProgKOP2MenUS/10867183243/52196817931.htm. */
public final class ReadFromArrayDBElement extends Element {
    public ReadFromArrayDBElement() {
        super("ReadFromArrayDB",
                "ReadFromArrayDB: Read from ARRAYdata block (S7-1500)",
                "ProgKOP2MenUS/10867183243/52196817931.htm",
                new PinDefinition("EN", PinDefinition.Direction.INPUT, "BOOL", "I, Q, M, D, L or constant", "Enable input"),
                new PinDefinition("ENO", PinDefinition.Direction.OUTPUT, "BOOL", "I, Q, M, D, L", "Enable output"),
                new PinDefinition("DB", PinDefinition.Direction.INPUT, "DB_ANY", "I, Q, M, D, L", "Data block that is read"),
                new PinDefinition("INDEX", PinDefinition.Direction.INPUT, "DINT", "I, Q, M, D, L, P or constant", "Element in the DB that is read. The specification can be a constant, a global tag or an indexed value."),
                new PinDefinition("VALUE", PinDefinition.Direction.OUTPUT, "VARIANT", "L (The declaration is possible in the \"Input\", \"InOut\" and \"Temp\" sections of the block interface.)", "Value that is read and output", "Declaration: Output 1)"),
                new PinDefinition("RET_VAL", PinDefinition.Direction.OUTPUT, "INT", "I, Q, M, D, L, P", "Error information: If an error occurs during execution of the instruction, an error code is output at the RET_VAL parameter."));
    }

    @Override
    public boolean isImplemented() { return false; }

    @Override
    public TickResult tick() {
        return unsupported("Instruction definition imported; ReadFromArrayDB execution is not implemented");
    }
}
