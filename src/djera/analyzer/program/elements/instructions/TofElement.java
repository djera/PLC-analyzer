package djera.analyzer.program.elements.instructions;

import djera.analyzer.program.elements.Element;
import djera.analyzer.program.elements.PinDefinition;
import djera.analyzer.program.elements.Port;
import djera.analyzer.program.elements.TickResult;

/** Imported from the saved LAD manual: ProgKOP2MenUS/10867183243/10382008587.htm. */
public final class TofElement extends Element {
    public TofElement() {
        super("TOF",
                "TOF: Generate off-delay (S7-1200, S7-1500)",
                "ProgKOP2MenUS/10867183243/10382008587.htm",
                new PinDefinition("IN", PinDefinition.Direction.INPUT, "BOOL", "BOOL", "I, Q, M, D, L or constant", "I, Q, M, D, L, P, or constant", "Start input"),
                new PinDefinition("PT", PinDefinition.Direction.INPUT, "TIME", "TIME, LTIME", "I, Q, M, D, L or constant", "I, Q, M, D, L, P or constant", "Duration of the off delay The value of the PT parameter must be positive."),
                new PinDefinition("Q", PinDefinition.Direction.OUTPUT, "BOOL", "BOOL", "I, Q, M, D, L", "I, Q, M, D, L, P", "Output that is reset when the time PT expires."),
                new PinDefinition("ET", PinDefinition.Direction.OUTPUT, "TIME", "TIME, LTIME", "I, Q, M, D, L", "I, Q, M, D, L, P", "Current time value"));
    }

    @Override
    public boolean isImplemented() { return false; }

    @Override
    public TickResult tick() {
        return unsupported("Instruction definition imported; TOF execution is not implemented");
    }
}
