package djera.analyzer.program.elements.instructions;

import djera.analyzer.program.elements.Element;
import djera.analyzer.program.elements.PinDefinition;
import djera.analyzer.program.elements.Port;
import djera.analyzer.program.elements.TickResult;

/** Imported from the saved LAD manual: ProgKOP2MenUS/10867183243/95264376715.htm. */
public final class ScatterElement extends Element {
    public ScatterElement() {
        super("SCATTER",
                "SCATTER: Parse the bit sequence into individual bits (S7-1200, S7-1500)",
                "ProgKOP2MenUS/10867183243/95264376715.htm",
                new PinDefinition("EN", PinDefinition.Direction.INPUT, "BOOL", "BOOL", "I, Q, M, D, L or constant", "Enable input"),
                new PinDefinition("ENO", PinDefinition.Direction.OUTPUT, "BOOL", "BOOL", "I, Q, M, D, L", "Enable output"),
                new PinDefinition("IN", PinDefinition.Direction.INPUT, "BYTE, WORD, DWORD", "BYTE, WORD, DWORD, LWORD", "I, Q, M, D, L", "Bit sequence that is parsed. The values must not be located in the I/O area or in the DB of a technology object."),
                new PinDefinition("OUT", PinDefinition.Direction.OUTPUT, "ARRAY[*] of BOOL, STRUCT or PLC data type *: 8, 16, 32 or 64 elements", "ARRAY[*] of BOOL, STRUCT or PLC data type *: 8, 16, 32 or 64 elements", "I, Q, M, D, L", "ARRAY, STRUCT or PLC data type in which the individual bits are stored"),
                new PinDefinition("Enable", PinDefinition.Direction.INPUT, "BOOL"),
                new PinDefinition("EnableOut", PinDefinition.Direction.OUTPUT, "BOOL"));
    }

    @Override
    public boolean isImplemented() { return false; }

    @Override
    public TickResult tick() {
        return unsupported("Instruction definition imported; SCATTER execution is not implemented");
    }
}
