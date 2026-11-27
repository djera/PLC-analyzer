package djera.analyzer.program.elements.instructions;

import java.util.function.LongSupplier;
import djera.analyzer.program.elements.Element;
import djera.analyzer.program.elements.PinDefinition;
import djera.analyzer.program.elements.TickResult;

/** Stateful simulation only; no PLC writes are performed. Duration is an encoded S5TIME word. */
abstract class S5TimerElement extends Element {
    private final boolean offDelay;
    private final boolean pulse;
    private final LongSupplier clock;

    S5TimerElement(String name, boolean offDelay, LongSupplier clock) {
        super(name, name + (name.equals("SP") ? ": Pulse timer" : offDelay ? ": Off-delay timer" : ": On-delay timer"), "",
            new PinDefinition("<Operand1>", PinDefinition.Direction.INPUT, "S5TIME"),
            new PinDefinition("<Operand2>", PinDefinition.Direction.IN_OUT, "TIMER"),
            new PinDefinition("in", PinDefinition.Direction.INPUT, "BOOL"),
            new PinDefinition("out", PinDefinition.Direction.OUTPUT, "BOOL"),
            new PinDefinition("Q", PinDefinition.Direction.OUTPUT, "BOOL"),
            new PinDefinition("R", PinDefinition.Direction.INPUT, "BOOL"),
            new PinDefinition("BI", PinDefinition.Direction.OUTPUT, "WORD"),
            new PinDefinition("BCD", PinDefinition.Direction.OUTPUT, "WORD"));
        this.offDelay = offDelay;
        this.pulse = name.equals("SP");
        this.clock = clock;
    }

    @Override public boolean isImplemented() { return true; }

    @Override public TickResult tick() {
        return execute(() -> {
            boolean input = bool("in");
            boolean reset = inputs.get("R").value != Unknown.VALUE && inputs.get("R").value != null && bool("R");
            Object raw = read("<Operand1>");
            if (!(raw instanceof Number)) throw new IllegalArgumentException("S5TIME requires an encoded word");
            long word = ((Number) raw).longValue();
            int ones = (int) word & 15, tens = (int) (word >>> 4) & 15, hundreds = (int) (word >>> 8) & 15;
            if (((Number) raw).doubleValue() != word || word < 0 || word > 0x3fff || ones > 9 || tens > 9 || hundreds > 9)
                throw new IllegalArgumentException("Invalid S5TIME word");
            long duration = (hundreds * 100L + tens * 10L + ones) * new long[]{10, 100, 1000, 10000}[(int) (word >>> 12)];
            long now = clock.getAsLong();
            boolean previous = Boolean.TRUE.equals(state.get("input"));
            if (!reset && (offDelay ? previous && !input : !previous && input)) {
                state.put("started", now); state.put("duration", duration); state.put("base", (int)(word >>> 12));
            }
            if (reset || (offDelay ? input : !input)) state.remove("started");
            boolean running = state.containsKey("started");
            boolean elapsed = running && now - (Long) state.get("started") >= (Long) state.get("duration");
            boolean q = offDelay ? input || running && !elapsed : pulse ? input && running && !elapsed : input && elapsed;
            if (reset) q = false;
            int base = state.containsKey("base") ? (Integer)state.get("base") : (int)(word >>> 12);
            long unit = new long[]{10, 100, 1000, 10000}[base];
            long remaining = running ? Math.max(0, (Long)state.get("duration") - (now - (Long)state.get("started"))) : 0;
            int ticks = (int)((remaining + unit - 1) / unit);
            state.put("input", input);
            write("<Operand2>", q); write("Q", q);
            write("BI", ticks); write("BCD", (base << 12) | ((ticks / 100) << 8) | (((ticks / 10) % 10) << 4) | (ticks % 10));
            // Timer-start instructions preserve incoming RLO; Q is the timer's separate status.
            write("out", input);
        });
    }
}
