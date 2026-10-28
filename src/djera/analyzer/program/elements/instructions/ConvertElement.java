package djera.analyzer.program.elements.instructions;

import djera.analyzer.program.elements.Element;
import djera.analyzer.program.elements.PinDefinition;
import djera.analyzer.program.elements.Port;
import djera.analyzer.program.elements.TickResult;

/** Imported from the saved LAD manual: ProgKOP2MenUS/10867183243/11262686347.htm. */
public final class ConvertElement extends Element {
    public ConvertElement() {
        super("CONVERT",
                "CONVERT: Convert value (S7-1200, S7-1500)",
                "ProgKOP2MenUS/10867183243/11262686347.htm",
                new PinDefinition("EN", PinDefinition.Direction.INPUT, "BOOL", "I, Q, M, D, L or constant", "Enable input"),
                new PinDefinition("ENO", PinDefinition.Direction.OUTPUT, "BOOL", "I, Q, M, D, L", "Enable output"),
                new PinDefinition("IN", PinDefinition.Direction.INPUT, "Bit strings, integers, floating-point numbers, CHAR, WCHAR, BCD16, BCD32", "I, Q, M, D, L, P or constant", "Value to be converted."),
                new PinDefinition("OUT", PinDefinition.Direction.OUTPUT, "Bit strings, integers, floating-point numbers, CHAR, WCHAR, BCD16, BCD32", "I, Q, M, D, L, P", "Result of the conversion"));
    }

    @Override
    public boolean isImplemented() { return false; }

    @Override
    public TickResult tick() {
        return unsupported("Instruction definition imported; CONVERT execution is not implemented");
    }
}
