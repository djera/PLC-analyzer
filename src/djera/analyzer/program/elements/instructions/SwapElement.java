package djera.analyzer.program.elements.instructions;

import djera.analyzer.program.elements.Element;
import djera.analyzer.program.elements.PinDefinition;
import djera.analyzer.program.elements.Port;
import djera.analyzer.program.elements.TickResult;

/** Imported from the saved LAD manual: ProgKOP2MenUS/10867183243/10152346635.htm. */
public final class SwapElement extends Element {
    public SwapElement() {
        super("SWAP",
                "SWAP: Swap (S7-1200, S7-1500)",
                "ProgKOP2MenUS/10867183243/10152346635.htm",
                new PinDefinition("EN", PinDefinition.Direction.INPUT, "BOOL", "BOOL", "I, Q, M, D, L or constant", "Enable input"),
                new PinDefinition("ENO", PinDefinition.Direction.OUTPUT, "BOOL", "BOOL", "I, Q, M, D, L", "Enable output"),
                new PinDefinition("IN", PinDefinition.Direction.INPUT, "WORD, DWORD", "WORD, DWORD, LWORD", "I, Q, M, D, L or, P constant", "Operand whose bytes are swapped."),
                new PinDefinition("OUT", PinDefinition.Direction.OUTPUT, "WORD, DWORD", "WORD, DWORD, LWORD", "I, Q, M, D, L, P", "Result"));
    }

    @Override
    public boolean isImplemented() { return false; }

    @Override
    public TickResult tick() {
        return unsupported("Instruction definition imported; SWAP execution is not implemented");
    }
}
