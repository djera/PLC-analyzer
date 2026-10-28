package djera.analyzer.program.elements.instructions;

import djera.analyzer.program.elements.Element;
import djera.analyzer.program.elements.PinDefinition;
import djera.analyzer.program.elements.Port;
import djera.analyzer.program.elements.TickResult;

/** Imported from the saved LAD manual: ProgKOP2MenUS/10867183243/37965832331.htm. */
public final class SOdtsElement extends Element {
    public SOdtsElement() {
        super("S_ODTS",
                "S_ODTS: Assign retentive on-delay timer parameters and start (S7-1500)",
                "ProgKOP2MenUS/10867183243/37965832331.htm",
                new PinDefinition("<Timer>", PinDefinition.Direction.INPUT, "TIMER", "T", "Time of the instruction The number of timers depends on the CPU."),
                new PinDefinition("S", PinDefinition.Direction.INPUT, "BOOL", "I, Q, M, D, L or constant", "Start input"),
                new PinDefinition("TV", PinDefinition.Direction.INPUT, "S5TIME, WORD", "I, Q, M, D, L or constant", "Preset time value"),
                new PinDefinition("R", PinDefinition.Direction.INPUT, "BOOL", "I, Q, M, T, C, D, L, P or constant", "Reset input"),
                new PinDefinition("BI", PinDefinition.Direction.OUTPUT, "WORD", "I, Q, M, D, L, P", "Current time value (binary-coded)"),
                new PinDefinition("BCD", PinDefinition.Direction.OUTPUT, "WORD", "I, Q, M, D, L, P", "Current time value (BCD format)"),
                new PinDefinition("Q", PinDefinition.Direction.OUTPUT, "BOOL", "I, Q, M, D, L", "Status of the timer"));
    }

    @Override
    public boolean isImplemented() { return false; }

    @Override
    public TickResult tick() {
        return unsupported("Instruction definition imported; S_ODTS execution is not implemented");
    }
}
