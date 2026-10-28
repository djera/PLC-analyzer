package djera.analyzer.program.elements.instructions;

import djera.analyzer.program.elements.Element;
import djera.analyzer.program.elements.PinDefinition;
import djera.analyzer.program.elements.Port;
import djera.analyzer.program.elements.TickResult;

/** Imported from the saved LAD manual: ProgKOP2MenUS/10867183243/38045647115.htm. */
public final class CoilSfElement extends Element {
    public CoilSfElement() {
        super("---( SF )",
                "---( SF ): Start off-delay timer (S7-1500)",
                "ProgKOP2MenUS/10867183243/38045647115.htm",
                new PinDefinition("<Operand1>", PinDefinition.Direction.INPUT, "S5TIME, WORD", "I, Q, M, D, L or constant", "Duration with which the timer expires."),
                new PinDefinition("<Operand2>", PinDefinition.Direction.INPUT, "TIMER", "T", "Timer which is started. The number of timers depends on the CPU."));
    }

    @Override
    public boolean isImplemented() { return false; }

    @Override
    public TickResult tick() {
        return unsupported("Instruction definition imported; ---( SF ) execution is not implemented");
    }
}
