package djera.analyzer.program.elements.instructions;

import djera.analyzer.program.elements.Element;
import djera.analyzer.program.elements.PinDefinition;
import djera.analyzer.program.elements.Port;
import djera.analyzer.program.elements.TickResult;

/** Imported from the saved LAD manual: ProgKOP2MenUS/10867183243/52196825611.htm. */
public final class WriteToArrayDBLElement extends Element {
    public WriteToArrayDBLElement() {
        super("WriteToArrayDBL",
                "WriteToArrayDBL: Write to ARRAY data block in load memory (S7-1500)",
                "ProgKOP2MenUS/10867183243/52196825611.htm",
                new PinDefinition("EN", PinDefinition.Direction.INPUT, "BOOL", "I, Q, M, D, L or constant", "Enable input"),
                new PinDefinition("ENO", PinDefinition.Direction.OUTPUT, "BOOL", "I, Q, M, D, L", "Enable output"),
                new PinDefinition("REQ", PinDefinition.Direction.INPUT, "BOOL", "I, Q, M, D, L or constant", "REQ = \"1\": Start writing to the array DB"),
                new PinDefinition("DB 1)", PinDefinition.Direction.INPUT, "DB_ANY", "I, Q, M, D, L", "ARRAY data block to which data is written"),
                new PinDefinition("INDEX", PinDefinition.Direction.INPUT, "DINT", "I, Q, M, D, L, P or constant", "Element in the DB to which data is written. The specification can be a constant, a global tag or an indexed value."),
                new PinDefinition("VALUE 1)", PinDefinition.Direction.INPUT, "VARIANT", "D (element of a global data block) L (The declaration is possible in the \"Input\", \"InOut\" and \"Temp\" sections of the block interface.)", "Pointer to the DB in the work memory that is to be read and the value of which is to be written. No local constants or tags from the TEMP section must be used."),
                new PinDefinition("BUSY", PinDefinition.Direction.OUTPUT, "BOOL", "I, Q, M, D, L", "BUSY = \"1\": The array DB is still being written"),
                new PinDefinition("DONE", PinDefinition.Direction.OUTPUT, "BOOL", "I, Q, M, D, L", "DONE = \"1\": The instruction was executed successfully"),
                new PinDefinition("ERROR", PinDefinition.Direction.OUTPUT, "INT", "I, Q, M, D, L, P", "Error information: If an error occurs during execution of the instruction, an error code is output at the ERROR parameter."));
    }

    @Override
    public boolean isImplemented() { return false; }

    @Override
    public TickResult tick() {
        return unsupported("Instruction definition imported; WriteToArrayDBL execution is not implemented");
    }
}
