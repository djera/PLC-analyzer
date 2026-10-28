package djera.analyzer.program.elements.instructions;

import djera.analyzer.program.elements.Element;
import djera.analyzer.program.elements.PinDefinition;
import djera.analyzer.program.elements.Port;
import djera.analyzer.program.elements.TickResult;

/** Imported from the saved LAD manual: ProgKOP2MenUS/10867183243/19251259531.htm. */
public final class CoilPtElement extends Element {
    public CoilPtElement() {
        super("---( PT )---",
                "---( PT )---: Load time duration (S7-1200, S7-1500)",
                "ProgKOP2MenUS/10867183243/19251259531.htm",
                new PinDefinition("<Time duration>", PinDefinition.Direction.INPUT, "TIME", "TIME, LTIME", "I, Q, M, D, L or constant", "Duration with which the IEC timer runs."),
                new PinDefinition("<IEC timer>", PinDefinition.Direction.OUTPUT, "IEC_TIMER, TP_TIME, TON_TIME, TOF_TIME, TONR_TIME", "IEC_TIMER, IEC_LTIMER, TP_TIME, TP_LTIME, TON_TIME, TON_LTIME, TOF_TIME, TOF_LTIME, TONR_TIME, TONR_LTIME", "D, L", "IEC timer, the duration of which is set."));
    }

    @Override
    public boolean isImplemented() { return false; }

    @Override
    public TickResult tick() {
        return unsupported("Instruction definition imported; ---( PT )--- execution is not implemented");
    }
}
