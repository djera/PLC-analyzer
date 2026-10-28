package djera.analyzer.program.elements.instructions;

import djera.analyzer.program.elements.Element;
import djera.analyzer.program.elements.PinDefinition;
import djera.analyzer.program.elements.Port;
import djera.analyzer.program.elements.TickResult;

/** Imported from the saved LAD manual: ProgKOP2MenUS/10867183243/38316274059.htm. */
public final class CoilCdElement extends Element {
    public CoilCdElement() {
        super("---( CD )",
                "---( CD ): Count down (S7-1500)",
                "ProgKOP2MenUS/10867183243/38316274059.htm",
                new PinDefinition("<Counter>", PinDefinition.Direction.IN_OUT, "COUNTER", "C", "Counter whose value is decremented.", "Declaration: InOut/Input"));
    }

    @Override
    public boolean isImplemented() { return false; }

    @Override
    public TickResult tick() {
        return unsupported("Instruction definition imported; ---( CD ) execution is not implemented");
    }
}
