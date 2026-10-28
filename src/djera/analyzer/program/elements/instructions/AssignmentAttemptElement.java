package djera.analyzer.program.elements.instructions;

import djera.analyzer.program.elements.Element;
import djera.analyzer.program.elements.PinDefinition;
import djera.analyzer.program.elements.Port;
import djera.analyzer.program.elements.TickResult;

/** Imported from the saved LAD manual: ProgKOP2MenUS/10867183243/99834219019.htm. */
public final class AssignmentAttemptElement extends Element {
    public AssignmentAttemptElement() {
        super("AssignmentAttempt",
                "AssignmentAttempt: Attempt assignment to a reference (S7-1500)",
                "ProgKOP2MenUS/10867183243/99834219019.htm",
                new PinDefinition("EN", PinDefinition.Direction.INPUT, "BOOL", "", "Enable input"),
                new PinDefinition("ENO", PinDefinition.Direction.OUTPUT, "BOOL", "", "Enable output"),
                new PinDefinition("SRC", PinDefinition.Direction.INPUT, "VARIANT DB_ANY", "Block interface of an FC: Input, Output, InOut, Temp Block interface of an FB: Input, InOut, Temp", "Pointer to the source tag whose address will be read out"),
                new PinDefinition("DST", PinDefinition.Direction.OUTPUT, "With SRC = VARIANT, reference to: Bit sequences, except BOOL, Integers, Floating-point numbers, Character strings, PLC data types (UDT), System data types (SDT), ARRAYs of the named data types With SRC = DB_ANY, reference to: Technology object", "Block interface of an FC: Input, Output, Temp, Return Block interface of an FB: Temp", "Reference to which the address of the source tag will be transferred."));
    }

    @Override
    public boolean isImplemented() { return false; }

    @Override
    public TickResult tick() {
        return unsupported("Instruction definition imported; AssignmentAttempt execution is not implemented");
    }
}
