package djera.session.manager;

import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.Serializable;
import java.util.ArrayList;
import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonIgnore;

import djera.analyzer.models.DBValue;
import djera.analyzer.models.S7CommPlusPacket.ItemAddress;

/** Metadata and current address selection for one PLC recording. */
public final class RecordingSession implements Serializable {
    private static final long serialVersionUID = 1L;

    public final UUID recordingId;
    public volatile boolean recording;
    public volatile long startedAtNs;
    public volatile ArrayList<DBValue> recordedSignals = new ArrayList<DBValue>();

    private transient volatile ItemAddress[] currentVarReadObject = new ItemAddress[0];

    public RecordingSession() {
        recordingId = UUID.randomUUID();
    }

    public synchronized void start() {
        if (recording) return;
        recording = true;
        startedAtNs = System.currentTimeMillis() * 1_000_000L;
    }

    public synchronized void stop() {
        recording = false;
    }

    public synchronized void updateSignals(ArrayList<DBValue> signals, ItemAddress[] addresses) {
        recordedSignals = new ArrayList<DBValue>(signals);
        currentVarReadObject = addresses.clone();
    }

    @JsonIgnore
    public ItemAddress[] getCurrentVarReadObject() {
        return currentVarReadObject.clone();
    }

    private void readObject(ObjectInputStream input) throws IOException, ClassNotFoundException {
        input.defaultReadObject();
        currentVarReadObject = new ItemAddress[0];
    }
}
