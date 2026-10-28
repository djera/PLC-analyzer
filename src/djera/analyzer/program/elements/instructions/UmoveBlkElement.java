package djera.analyzer.program.elements.instructions;

import djera.analyzer.program.elements.Element;
import djera.analyzer.program.elements.PinDefinition;
import djera.analyzer.program.elements.Port;
import djera.analyzer.program.elements.TickResult;

/** Imported from the saved LAD manual: ProgKOP2MenUS/10867183243/10214308491.htm. */
public final class UmoveBlkElement extends Element {
    public UmoveBlkElement() {
        super("UMOVE_BLK",
                "UMOVE_BLK: Move block uninterruptible (S7-1200, S7-1500)",
                "ProgKOP2MenUS/10867183243/10214308491.htm",
                new PinDefinition("EN", PinDefinition.Direction.INPUT, "BOOL", "BOOL", "I, Q, M, D, L or constant", "Enable input"),
                new PinDefinition("ENO", PinDefinition.Direction.OUTPUT, "BOOL", "BOOL", "I, Q, M, D, L", "Enable output"),
                new PinDefinition("IN 1)", PinDefinition.Direction.INPUT, "Binary numbers, integers, floating-point numbers, timers, DATE, CHAR, WCHAR, TOD", "Binary numbers, integers, floating-point numbers, timers, DATE, CHAR, WCHAR, TOD, LTOD", "D, L", "The first element of the source area that is being copied"),
                new PinDefinition("COUNT", PinDefinition.Direction.INPUT, "USINT, UINT, UDINT", "USINT, UINT, UDINT, ULINT", "I, Q, M, D, L, P or constant", "Number of elements to be moved from the source range to the target range."),
                new PinDefinition("OUT 1)", PinDefinition.Direction.OUTPUT, "Binary numbers, integers, floating-point numbers, timers, DATE, CHAR, WCHAR, TOD", "Binary numbers, integers, floating-point numbers, timers, DATE, CHAR, WCHAR, TOD, LTOD", "D, L", "The first element of the target range to which the contents of the source range are being copied"));
    }

    @Override
    public boolean isImplemented() { return false; }

    @Override
    public TickResult tick() {
        return unsupported("Instruction definition imported; UMOVE_BLK execution is not implemented");
    }
}
