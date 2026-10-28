package djera.analyzer.program.elements.instructions;

import djera.analyzer.program.elements.Element;
import djera.analyzer.program.elements.PinDefinition;
import djera.analyzer.program.elements.Port;
import djera.analyzer.program.elements.TickResult;

/** Imported from the saved LAD manual: ProgKOP2MenUS/10867183243/38316247819.htm. */
public final class SCdElement extends Element {
    public SCdElement() {
        super("S_CD",
                "S_CD: Assign parameters and count down (S7-1500)",
                "ProgKOP2MenUS/10867183243/38316247819.htm",
                new PinDefinition("<Counter>", PinDefinition.Direction.IN_OUT, "COUNTER", "C", "Counter of the instruction The number of counters depends on the CPU.", "Declaration: InOut/Input"),
                new PinDefinition("CD", PinDefinition.Direction.INPUT, "BOOL", "I, Q, M, D, L or constant", "Count down input"),
                new PinDefinition("S", PinDefinition.Direction.INPUT, "BOOL", "I, Q, M, D, L, T, C or constant", "Input for presetting counter"),
                new PinDefinition("PV", PinDefinition.Direction.INPUT, "WORD", "I, Q, M, D, L or constant", "Preset counter value (C#0 to C#999)"),
                new PinDefinition("R", PinDefinition.Direction.INPUT, "BOOL", "I, Q, M, D, L, T, C or constant", "Reset input"),
                new PinDefinition("BI", PinDefinition.Direction.OUTPUT, "WORD, S5TIME, DATE", "I, Q, M, D, L", "Current counter value (hexadecimal)"),
                new PinDefinition("BCD", PinDefinition.Direction.OUTPUT, "WORD, S5TIME, DATE", "I, Q, M, D, L", "Current counter value (BCD format)"),
                new PinDefinition("Q", PinDefinition.Direction.OUTPUT, "BOOL", "I, Q, M, D, L", "Status of the counter"));
    }

    @Override
    public boolean isImplemented() { return false; }

    @Override
    public TickResult tick() {
        return unsupported("Instruction definition imported; S_CD execution is not implemented");
    }
}
