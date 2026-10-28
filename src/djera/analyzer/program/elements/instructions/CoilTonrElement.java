package djera.analyzer.program.elements.instructions;

import djera.analyzer.program.elements.Element;
import djera.analyzer.program.elements.PinDefinition;
import djera.analyzer.program.elements.Port;
import djera.analyzer.program.elements.TickResult;

/** Imported from the saved LAD manual: ProgKOP2MenUS/10867183243/19251258763.htm. */
public final class CoilTonrElement extends Element {
    public CoilTonrElement() {
        super("---( TONR )---",
                "---( TONR )---: Time accumulator (S7-1200, S7-1500)",
                "ProgKOP2MenUS/10867183243/19251258763.htm",
                new PinDefinition("<Time duration>", PinDefinition.Direction.INPUT, "TIME", "TIME, LTIME", "I, Q, M, D, L or constant", "Duration with which the IEC timer runs."),
                new PinDefinition("<IEC timer>", PinDefinition.Direction.IN_OUT, "IEC_TIMER, TONR_TIME", "IEC_TIMER, IEC_LTIMER, TONR_TIME, TONR_LTIME", "D, L", "IEC timer that is started."));
    }

    @Override
    public boolean isImplemented() { return false; }

    @Override
    public TickResult tick() {
        return unsupported("Instruction definition imported; ---( TONR )--- execution is not implemented");
    }
}
