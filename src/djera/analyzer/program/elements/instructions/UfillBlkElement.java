package djera.analyzer.program.elements.instructions;

import djera.analyzer.program.elements.Element;
import djera.analyzer.program.elements.PinDefinition;
import djera.analyzer.program.elements.Port;
import djera.analyzer.program.elements.TickResult;

/** Imported from the saved LAD manual: ProgKOP2MenUS/10867183243/10152345867.htm. */
public final class UfillBlkElement extends Element {
    public UfillBlkElement() {
        super("UFILL_BLK",
                "UFILL_BLK: Fill block uninterruptible (S7-1200, S7-1500)",
                "ProgKOP2MenUS/10867183243/10152345867.htm",
                new PinDefinition("EN", PinDefinition.Direction.INPUT, "BOOL", "BOOL", "I, Q, M, D, L or constant", "Enable input"),
                new PinDefinition("ENO", PinDefinition.Direction.OUTPUT, "BOOL", "BOOL", "I, Q, M, D, L", "Enable output"),
                new PinDefinition("IN", PinDefinition.Direction.INPUT, "Binary numbers, integers, floating-point numbers, timers, DATE, CHAR, WCHAR, TOD", "Binary numbers, integers, floating-point numbers, timers, DATE, CHAR, WCHAR, TOD, LTOD", "I, Q, M, D, L, P, or constant", "Element used to fill the target range."),
                new PinDefinition("COUNT", PinDefinition.Direction.INPUT, "USINT, UINT, UDINT", "USINT, UINT, UDINT, ULINT", "I, Q, M, D, L, P, or constant", "Number of repeated move operations"),
                new PinDefinition("OUT", PinDefinition.Direction.OUTPUT, "Binary numbers, integers, floating-point numbers, timers, DATE, CHAR, WCHAR, TOD", "Binary numbers, integers, floating-point numbers, timers, DATE, CHAR, WCHAR, TOD, LTOD", "D, L", "Address in target range from which filling begins."));
    }

    @Override
    public boolean isImplemented() { return false; }

    @Override
    public TickResult tick() {
        return unsupported("Instruction definition imported; UFILL_BLK execution is not implemented");
    }
}
