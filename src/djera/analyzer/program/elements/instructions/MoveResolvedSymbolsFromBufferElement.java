package djera.analyzer.program.elements.instructions;

import djera.analyzer.program.elements.Element;
import djera.analyzer.program.elements.PinDefinition;
import djera.analyzer.program.elements.Port;
import djera.analyzer.program.elements.TickResult;

/** Imported from the saved LAD manual: ProgKOP2MenUS/10867183243/145643533835.htm. */
public final class MoveResolvedSymbolsFromBufferElement extends Element {
    public MoveResolvedSymbolsFromBufferElement() {
        super("MoveResolvedSymbolsFromBuffer",
                "MoveResolvedSymbolsFromBuffer: Read values from buffer and write them into resolved symbols (S7-1500)",
                "ProgKOP2MenUS/10867183243/145643533835.htm",
                new PinDefinition("firstIndex", PinDefinition.Direction.INPUT, "DINT", "I, Q, M, D, L, C", "Index of the first resolved symbol in the target buffer that is to be written."),
                new PinDefinition("lastIndex", PinDefinition.Direction.INPUT, "DINT", "I, Q, M, D, L, C", "Index of the last resolved symbol in the target buffer that is to be written."),
                new PinDefinition("mode", PinDefinition.Direction.INPUT, "DWORD", "I, Q, M, D, L, C", "Memory format 2#0 = Big-Endian 2#1 = Little-Endian"),
                new PinDefinition("src", PinDefinition.Direction.INPUT, "Array of BYTE", "D, L", "Source buffer from which the values are read"),
                new PinDefinition("srcOffsets", PinDefinition.Direction.INPUT, "Array of DINT", "D, L", "Offsets of the values in the source buffer"),
                new PinDefinition("dst", PinDefinition.Direction.IN_OUT, "Array of ResolvedSymbol", "D, L", "Target buffer that contains the references to the resolved symbols"),
                new PinDefinition("status", PinDefinition.Direction.IN_OUT, "Array of INT", "D, L", "Contains a copy status for each value to be written"));
    }

    @Override
    public boolean isImplemented() { return false; }

    @Override
    public TickResult tick() {
        return unsupported("Instruction definition imported; MoveResolvedSymbolsFromBuffer execution is not implemented");
    }
}
