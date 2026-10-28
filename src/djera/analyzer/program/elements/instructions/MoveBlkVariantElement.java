package djera.analyzer.program.elements.instructions;

import djera.analyzer.program.elements.Element;
import djera.analyzer.program.elements.PinDefinition;
import djera.analyzer.program.elements.Port;
import djera.analyzer.program.elements.TickResult;

/** Imported from the saved LAD manual: ProgKOP2MenUS/10867183243/51935807371.htm. */
public final class MoveBlkVariantElement extends Element {
    public MoveBlkVariantElement() {
        super("MOVE_BLK_VARIANT",
                "MOVE_BLK_VARIANT: Move block (S7-1200, S7-1500)",
                "ProgKOP2MenUS/10867183243/51935807371.htm",
                new PinDefinition("EN", PinDefinition.Direction.INPUT, "BOOL", "I, Q, M, D, L or constant", "Enable input"),
                new PinDefinition("ENO", PinDefinition.Direction.OUTPUT, "BOOL", "I, Q, M, D, L", "Enable output"),
                new PinDefinition("SRC", PinDefinition.Direction.INPUT, "VARIANT (which points to an ARRAY or an individual ARRAY element), ARRAY of <Data_type>", "L (The declaration is possible in the \"Input\", \"InOut\" and \"Temp\" sections of the block interface.)", "Source block from which to copy", "Declaration: Input 2)", "Alternative declaration: Input", "#SrcField", "The local operand #SrcField uses a PLC data type that was still unknown at the time when the block was programmed. (ARRAY[0..10] of \"MOVE_UDT\")"),
                new PinDefinition("COUNT", PinDefinition.Direction.INPUT, "UDINT", "I, Q, M, D, L or constant", "Number of elements which are copied Assign the value \"1\" to the parameter COUNT, if no ARRAY is specified at parameter SRC or at parameter DEST.", "Alternative declaration: Input", "Tag_Count", "2"),
                new PinDefinition("SRC_INDEX", PinDefinition.Direction.INPUT, "DINT", "I, Q, M, D, L or constant", "Defines the first element to be copied: The SRC_INDEX parameter is calculated zero-based. If an ARRAY is specified at parameter SRC, the integer at parameter SRC_INDEX specifies the first element within the source area from which it is to be copied. Independent of the declared ARRAY limits. If no ARRAY is specified at parameter SRC or only one single element of an ARRAY is specified, then assign the value \"0\" at parameter SRC_INDEX.", "Alternative declaration: Input", "Tag_Src_Index", "3"),
                new PinDefinition("DEST_INDEX", PinDefinition.Direction.INPUT, "DINT", "I, Q, M, D, L or constant", "Defines the start of the destination memory area: The DEST_INDEX parameter is calculated zero-based. If an ARRAY is specified at parameter DEST, the integer at parameter DEST_INDEX specifies the first element within the target range that is to be copied into. Independent of the declared ARRAY limits. If no ARRAY is specified at parameter DEST, then assign the value \"0\" at parameter DEST_INDEX.", "Alternative declaration: Input", "Tag_Dest_Index", "3"),
                new PinDefinition("DEST", PinDefinition.Direction.OUTPUT, "VARIANT", "L (The declaration is possible in the \"Input\", \"InOut\" and \"Temp\" sections of the block interface.)", "Destination area into which the contents of the source block are copied.", "Declaration: Output 1)", "Alternative declaration: InOut", "#DestField", "The local operand #DestField uses a PLC data type that was still unknown at the time when the block was programmed. (ARRAY[10..20] of \"MOVE_UDT\")"),
                new PinDefinition("RET_VAL", PinDefinition.Direction.OUTPUT, "INT", "I, Q, M, D, L", "Error information: If an error occurs during execution of the instruction, an error code is output at the RET_VAL parameter."));
    }

    @Override
    public boolean isImplemented() { return false; }

    @Override
    public TickResult tick() {
        return unsupported("Instruction definition imported; MOVE_BLK_VARIANT execution is not implemented");
    }
}
