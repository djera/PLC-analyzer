package djera.analyzer.program.elements.instructions;

import djera.analyzer.program.elements.Element;
import djera.analyzer.program.elements.PinDefinition;
import djera.analyzer.program.elements.Port;
import djera.analyzer.program.elements.TickResult;

/** Imported from the saved LAD manual: ProgKOP2MenUS/10867183243/38045644555.htm. */
public final class CoilSsElement extends Element {
    public CoilSsElement() {
        super("---( SS )",
                "---( SS ): Start retentive on-delay timer (S7-1500)",
                "ProgKOP2MenUS/10867183243/38045644555.htm",
                new PinDefinition("<Operand1>", PinDefinition.Direction.INPUT, "S5TIME, WORD", "I, Q, M, D, L or constant", "Duration with which the timer expires."),
                new PinDefinition("<Operand2>", PinDefinition.Direction.INPUT, "TIMER", "T", "Timer which is started. The number of timers depends on the CPU."));
    }

    @Override
    public boolean isImplemented() { return false; }

    @Override
    public TickResult tick() {
        return unsupported("Instruction definition imported; ---( SS ) execution is not implemented");
    }
}
