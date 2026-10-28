package djera.analyzer.program.elements.instructions;

import djera.analyzer.program.elements.Element;
import djera.analyzer.program.elements.PinDefinition;
import djera.analyzer.program.elements.Port;
import djera.analyzer.program.elements.TickResult;

/** Imported from the saved LAD manual: ProgKOP2MenUS/10867183243/10152284427.htm. */
public final class TonrElement extends Element {
    public TonrElement() {
        super("TONR",
                "TONR: Time accumulator (S7-1200, S7-1500)",
                "ProgKOP2MenUS/10867183243/10152284427.htm",
                new PinDefinition("IN", PinDefinition.Direction.INPUT, "BOOL", "BOOL", "I, Q, M, D, L or constant", "I, Q, M, D, L, P, or constant", "Start input"),
                new PinDefinition("R", PinDefinition.Direction.INPUT, "BOOL", "BOOL", "I, Q, M, D, L or constant", "I, Q, M, D, L, P or constant", "Reset input"),
                new PinDefinition("PT", PinDefinition.Direction.INPUT, "TIME", "TIME, LTIME", "I, Q, M, D, L or constant", "I, Q, M, D, L, P or constant", "Maximum duration of time recording The value of the PT parameter must be positive."),
                new PinDefinition("Q", PinDefinition.Direction.OUTPUT, "BOOL", "BOOL", "I, Q, M, D, L", "I, Q, M, D, L, P", "Output that is set when time PT expires."),
                new PinDefinition("ET", PinDefinition.Direction.OUTPUT, "TIME", "TIME, LTIME", "I, Q, M, D, L", "I, Q, M, D, L, P", "Accumulated time"));
    }

    @Override
    public boolean isImplemented() { return false; }

    @Override
    public TickResult tick() {
        return unsupported("Instruction definition imported; TONR execution is not implemented");
    }
}
