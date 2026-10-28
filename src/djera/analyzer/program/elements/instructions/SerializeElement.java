package djera.analyzer.program.elements.instructions;

import djera.analyzer.program.elements.Element;
import djera.analyzer.program.elements.PinDefinition;
import djera.analyzer.program.elements.Port;
import djera.analyzer.program.elements.TickResult;

/** Imported from the saved LAD manual: ProgKOP2MenUS/10867183243/59069256331.htm. */
public final class SerializeElement extends Element {
    public SerializeElement() {
        super("Serialize",
                "Serialize: Serialize (S7-1200, S7-1500)",
                "ProgKOP2MenUS/10867183243/59069256331.htm",
                new PinDefinition("EN", PinDefinition.Direction.INPUT, "BOOL", "I, Q, M, D, L or constant", "Enable input"),
                new PinDefinition("ENO", PinDefinition.Direction.OUTPUT, "BOOL", "I, Q, M, D, L", "Enable output"),
                new PinDefinition("SRC_VARIABLE", PinDefinition.Direction.INPUT, "all data types", "I, Q, D, block interface of an FB, No I/O data", "Tag to be serialized. S7-1500: For optimum performance, do not provide the parameter with a VARIANT pointer."),
                new PinDefinition("DEST_ARRAY", PinDefinition.Direction.IN_OUT, "ARRAY of BYTE or ARRAY of CHAR", "I, Q, D, block interface of an FB (the sections Input, Output, Static and Temp are possible). No I/O data", "ARRAY in which the generated data stream is stored. S7-1500: For optimum performance, do not provide the parameter with a VARIANT pointer."),
                new PinDefinition("POS", PinDefinition.Direction.IN_OUT, "DINT", "I, Q, M, D, L", "The operand at the POS parameter stores the index of the first byte based on the total number of bytes that the converted customer data has occupied. The POS parameter is calculated zero-based."),
                new PinDefinition("RET_VAL", PinDefinition.Direction.OUTPUT, "INT", "I, Q, M, D, L", "Error information"));
    }

    @Override
    public boolean isImplemented() { return false; }

    @Override
    public TickResult tick() {
        return unsupported("Instruction definition imported; Serialize execution is not implemented");
    }
}
