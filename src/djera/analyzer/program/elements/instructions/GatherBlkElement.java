package djera.analyzer.program.elements.instructions;

import djera.analyzer.program.elements.Element;
import djera.analyzer.program.elements.PinDefinition;
import djera.analyzer.program.elements.Port;
import djera.analyzer.program.elements.TickResult;

/** Imported from the saved LAD manual: ProgKOP2MenUS/10867183243/95416052491.htm. */
public final class GatherBlkElement extends Element {
    public GatherBlkElement() {
        super("GATHER_BLK",
                "GATHER_BLK: Merge individual bits into multiple elements of an ARRAY of bit sequence (S7-1200, S7-1500)",
                "ProgKOP2MenUS/10867183243/95416052491.htm",
                new PinDefinition("EN", PinDefinition.Direction.INPUT, "BOOL", "BOOL", "I, Q, M, D, L or constant", "Enable input"),
                new PinDefinition("ENO", PinDefinition.Direction.OUTPUT, "BOOL", "BOOL", "I, Q, M, D, L", "Enable output"),
                new PinDefinition("IN", PinDefinition.Direction.INPUT, "Element of an ARRAY[*] of - BOOL - STRUCT - PLC data type", "Element of an ARRAY[*] of - BOOL - STRUCT - PLC data type", "I, Q, M, D, L", "ARRAY of BOOL, STRUCT or PLC data type whose bits are merged (source ARRAY) The values must not be located in the I/O area or in the DB of a technology object."),
                new PinDefinition("COUNT_OUT", PinDefinition.Direction.INPUT, "USINT, UINT, UDINT", "USINT, UINT, UDINT, ULINT", "I, Q, M, D, L", "Counter how many elements of the target ARRAY are to be described. The value must not be in the I/O area or in the database of a technology object."),
                new PinDefinition("OUT", PinDefinition.Direction.OUTPUT, "Element of an ARRAY[*] of - BYTE - WORD - DWORD", "Element of an ARRAY[*] of - BYTE - WORD - DWORD - LWORD", "I, Q, M, D, L", "ARRAY of <bit sequence> to which the bits are saved (destination ARRAY)"),
                new PinDefinition("Enable", PinDefinition.Direction.INPUT, "BOOL"),
                new PinDefinition("EnableOut", PinDefinition.Direction.OUTPUT, "BOOL"));
    }

    @Override
    public boolean isImplemented() { return false; }

    @Override
    public TickResult tick() {
        return unsupported("Instruction definition imported; GATHER_BLK execution is not implemented");
    }
}
