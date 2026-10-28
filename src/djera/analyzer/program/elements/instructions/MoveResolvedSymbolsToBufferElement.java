package djera.analyzer.program.elements.instructions;

import djera.analyzer.program.elements.Element;
import djera.analyzer.program.elements.PinDefinition;
import djera.analyzer.program.elements.Port;
import djera.analyzer.program.elements.TickResult;

/** Imported from the saved LAD manual: ProgKOP2MenUS/10867183243/145642469387.htm. */
public final class MoveResolvedSymbolsToBufferElement extends Element {
    public MoveResolvedSymbolsToBufferElement() {
        super("MoveResolvedSymbolsToBuffer",
                "MoveResolvedSymbolsToBuffer: Read values from resolved symbols and write them into buffer (S7-1500)",
                "ProgKOP2MenUS/10867183243/145642469387.htm",
                new PinDefinition("firstIndex", PinDefinition.Direction.INPUT, "DINT", "I, Q, M, D, L, C", "Index of the first resolved symbol to be copied."),
                new PinDefinition("lastIndex", PinDefinition.Direction.INPUT, "DINT", "I, Q, M, D, L, C", "Index of the last resolved symbol to be copied."),
                new PinDefinition("src", PinDefinition.Direction.INPUT, "Array of ResolvedSymbol", "D, L", "List of resolved symbols"),
                new PinDefinition("dstOffsets", PinDefinition.Direction.INPUT, "Array of DINT", "I, Q, M, D, L", "Contains a bit offset for each element in the destination buffer"),
                new PinDefinition("mode", PinDefinition.Direction.INPUT, "DWORD", "I, Q, M, D, L, C", "Memory format 2#0 = Big-Endian 2#1 = Little-Endian"),
                new PinDefinition("dst", PinDefinition.Direction.IN_OUT, "Array of BYTE", "D, L", "Target buffer to which the values of the resolved symbols are copied"),
                new PinDefinition("status", PinDefinition.Direction.IN_OUT, "Array of INT", "D, L", "Contains a copy status for each resolved symbol"));
    }

    @Override
    public boolean isImplemented() { return false; }

    @Override
    public TickResult tick() {
        return unsupported("Instruction definition imported; MoveResolvedSymbolsToBuffer execution is not implemented");
    }
}
