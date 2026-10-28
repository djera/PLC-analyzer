package djera.analyzer.program.elements.instructions;

import djera.analyzer.program.elements.Element;
import djera.analyzer.program.elements.PinDefinition;
import djera.analyzer.program.elements.Port;
import djera.analyzer.program.elements.TickResult;

/** Imported from the saved LAD manual: ProgKOP2MenUS/10867183243/19251154059.htm. */
public final class CoilTpElement extends Element {
    public CoilTpElement() {
        super("---( TP )---",
                "---( TP )---: Start pulse timer (S7-1200, S7-1500)",
                "ProgKOP2MenUS/10867183243/19251154059.htm",
                new PinDefinition("<Time duration>", PinDefinition.Direction.INPUT, "TIME", "TIME, LTIME", "I, Q, M, D, L or constant", "Duration with which the IEC timer runs."),
                new PinDefinition("<IEC timer>", PinDefinition.Direction.IN_OUT, "IEC_TIMER, TP_TIME", "IEC_TIMER, IEC_LTIMER, TP_TIME, TP_LTIME", "D, L", "IEC timer that is started."));
    }

    @Override
    public boolean isImplemented() { return false; }

    @Override
    public TickResult tick() {
        return unsupported("Instruction definition imported; ---( TP )--- execution is not implemented");
    }
}
