package djera.analyzer.program.elements.instructions;

import djera.analyzer.program.elements.Element;
import djera.analyzer.program.elements.PinDefinition;
import djera.analyzer.program.elements.Port;
import djera.analyzer.program.elements.TickResult;

/** Imported from the saved LAD manual: ProgKOP2MenUS/10867183243/95306383499.htm. */
public final class GatherElement extends Element {
    public GatherElement() {
        super("GATHER",
                "GATHER: Merge individual bits into a bit sequence (S7-1200, S7-1500)",
                "ProgKOP2MenUS/10867183243/95306383499.htm",
                new PinDefinition("EN", PinDefinition.Direction.INPUT, "BOOL", "BOOL", "I, Q, M, D, L or constant", "Enable input"),
                new PinDefinition("ENO", PinDefinition.Direction.OUTPUT, "BOOL", "BOOL", "I, Q, M, D, L", "Enable output"),
                new PinDefinition("IN", PinDefinition.Direction.INPUT, "ARRAY[*] of BOOL, STRUCT or PLC data type *: 8, 16, 32 or 64 elements", "ARRAY[*] of BOOL, STRUCT or PLC data type *: 8, 16, 32 or 64 elements", "I, Q, M, D, L", "ARRAY, STRUCT or PLC data type, the bits of which are merged into a bit sequence. The values must not be located in the I/O area or in the DB of a technology object."),
                new PinDefinition("OUT", PinDefinition.Direction.OUTPUT, "BYTE, WORD, DWORD", "BYTE, WORD, DWORD, LWORD", "I, Q, M, D, L", "Merged bit sequence, saved in a tag"),
                new PinDefinition("Enable", PinDefinition.Direction.INPUT, "BOOL"),
                new PinDefinition("EnableOut", PinDefinition.Direction.OUTPUT, "BOOL", "Alternative declaration: Output", "BOOL It consists of 16 elements and is therefore just as large as the WORD in which the bits are to be merged."));
    }

    @Override
    public boolean isImplemented() { return false; }

    @Override
    public TickResult tick() {
        return unsupported("Instruction definition imported; GATHER execution is not implemented");
    }
}
