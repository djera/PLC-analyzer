package djera.control.serialization;

/** Implementations capture their owned state and return a detached, immutable JSON-shaped value. */
public interface WebStatusSnapshotProvider {
    Object createWebStatusSnapshot();
}
