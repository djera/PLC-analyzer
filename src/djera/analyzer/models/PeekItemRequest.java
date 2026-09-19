package djera.analyzer.models;

/** Payload of peek-item: the PLC session IP and selected DBValue. */
public final class PeekItemRequest {
    public String ip;
    public DBValue DBValue;

    public void validate() {
        if (ip == null || ip.trim().isEmpty())
            throw new IllegalArgumentException("peek-item requires ip");
        if (DBValue == null)
            throw new IllegalArgumentException("peek-item requires DBValue");
    }
}
