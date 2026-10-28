package djera.analyzer.program.elements.instructions;

import djera.analyzer.program.elements.Element;
import djera.analyzer.program.elements.PinDefinition;
import djera.analyzer.program.elements.Port;
import djera.analyzer.program.elements.TickResult;

/** Imported from the saved LAD manual: ProgKOP2MenUS/10867183243/23684909067.htm. */
public final class SrElement extends Element {
    public SrElement() {
        super("SR",
                "SR: Set/reset flip-flop (S7-1200, S7-1500)",
                "ProgKOP2MenUS/10867183243/23684909067.htm",
                new PinDefinition("S", PinDefinition.Direction.INPUT, "BOOL", "I, Q, M, D, L or constant", "I, Q, M, D, L or constant", "Enable setting"),
                new PinDefinition("R1", PinDefinition.Direction.INPUT, "BOOL", "I, Q, M, D, L or constant", "I, Q, M, D, L, T, C or constant", "Enable resetting"),
                new PinDefinition("<Operand>", PinDefinition.Direction.IN_OUT, "BOOL", "I, Q, M, D, L", "I, Q, M, D, L", "Operand that is set or reset."),
                new PinDefinition("Q", PinDefinition.Direction.OUTPUT, "BOOL", "I, Q, M, D, L", "I, Q, M, D, L", "Signal state of the operand"));
    }

    @Override
    public boolean isImplemented() { return true; }

    @Override
    public TickResult tick() {
        return execute(() -> {
            boolean set = bool("S"), reset = bool("R1");
            boolean value = reset ? false : set ? true : bool("<Operand>");
            write("<Operand>", value);
            write("Q", value);
        });
    }
}
