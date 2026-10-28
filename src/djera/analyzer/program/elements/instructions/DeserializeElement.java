package djera.analyzer.program.elements.instructions;

import djera.analyzer.program.elements.Element;
import djera.analyzer.program.elements.PinDefinition;
import djera.analyzer.program.elements.Port;
import djera.analyzer.program.elements.TickResult;

/** Imported from the saved LAD manual: ProgKOP2MenUS/10867183243/59069253771.htm. */
public final class DeserializeElement extends Element {
    public DeserializeElement() {
        super("Deserialize",
                "Deserialize: Deserialize (S7-1200, S7-1500)",
                "ProgKOP2MenUS/10867183243/59069253771.htm",
                new PinDefinition("EN", PinDefinition.Direction.INPUT, "BOOL", "I, Q, M, D, L or constant", "Enable input"),
                new PinDefinition("ENO", PinDefinition.Direction.OUTPUT, "BOOL", "I, Q, M, D, L", "Enable output"),
                new PinDefinition("SRC_ARRAY", PinDefinition.Direction.INPUT, "ARRAY[*] of BYTE 1) or ARRAY of CHAR", "I, Q, D, block interface of an FB (the sections Input, Output, Static and Temp are possible). No I/O data", "ARRAY of BYTE or ARRAY of CHAR in which the data stream which is to be deserialized is saved. S7-1500: For optimum performance, do not provide the parameter with a VARIANT pointer."),
                new PinDefinition("DEST_VARIABLE", PinDefinition.Direction.IN_OUT, "all data types", "I, Q, D, block interface of an FB, No I/O data", "Tag to which the deserialized data is to be written. S7-1500: For optimum performance, do not provide the parameter with a VARIANT pointer."),
                new PinDefinition("POS", PinDefinition.Direction.IN_OUT, "DINT", "I, Q, M, D, L", "The operand at the POS parameter stores the index of the first byte based on the number of bytes occupied by the converted customer data. The POS parameter is calculated zero-based."),
                new PinDefinition("RET_VAL", PinDefinition.Direction.OUTPUT, "INT", "I, Q, M, D, L", "Error information"));
    }

    @Override
    public boolean isImplemented() { return false; }

    @Override
    public TickResult tick() {
        return unsupported("Instruction definition imported; Deserialize execution is not implemented");
    }
}
