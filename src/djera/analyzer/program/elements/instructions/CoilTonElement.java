package djera.analyzer.program.elements.instructions;

import djera.analyzer.program.elements.Element;
import djera.analyzer.program.elements.PinDefinition;
import djera.analyzer.program.elements.Port;
import djera.analyzer.program.elements.TickResult;

/** Imported from the saved LAD manual: ProgKOP2MenUS/10867183243/19251154827.htm. */
public final class CoilTonElement extends Element {
    public CoilTonElement() {
        super("---( TON )---",
                "---( TON )---: Start on-delay timer (S7-1200, S7-1500)",
                "ProgKOP2MenUS/10867183243/19251154827.htm",
                new PinDefinition("<Time duration>", PinDefinition.Direction.INPUT, "TIME", "TIME, LTIME", "I, Q, M, D, L or constant", "Duration with which the IEC timer runs."),
                new PinDefinition("<IEC timer>", PinDefinition.Direction.IN_OUT, "IEC_TIMER, TON_TIME", "IEC_TIMER, IEC_LTIMER, TON_TIME, TON_LTIME", "D, L", "IEC timer that is started."));
    }

    @Override
    public boolean isImplemented() { return false; }

    @Override
    public TickResult tick() {
        return unsupported("Instruction definition imported; ---( TON )--- execution is not implemented");
    }
}
