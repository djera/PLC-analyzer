package djera.session.manager;

import com.google.gson.Gson;

import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.Serializable;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonIgnore;

import djera.analyzer.models.DBValue;
import djera.analyzer.models.S7CommPlusPacket.ItemAddress;

/** Metadata and current address selection for one PLC recording. */
public final class RecordingSession implements Serializable {
    private static final long serialVersionUID = 1L;
    private static final int MAX_BUFFERED_SAMPLES = 100_000;
    private transient ArrayDeque<Sample> sampleBuffer = new ArrayDeque<>();

    private transient UUID producerId = UUID.randomUUID();
    private transient long sampleSequence;
    private transient Map<String, String> signalDefinitions = new HashMap<>();
    private transient ArrayDeque<Boundary> boundaries = new ArrayDeque<>();
    private transient Runnable batchReady;
    private transient Map<String, SignalDefinition> pendingSignals = new LinkedHashMap<>();

    public static final class SignalDefinition {
        public final UUID recordingId;
        public final long startedAtNs;
        public final String memAddress;
        public final String definitionJson;

        private SignalDefinition(RecordingSession source, String address, String json) {
            recordingId = source.recordingId;
            startedAtNs = source.startedAtNs;
            memAddress = address;
            definitionJson = json;
        }
    }

    public synchronized void updateObservedSignals(ArrayList<DBValue> signals) {
        recordedSignals = new ArrayList<>(signals);
        signalDefinitions.clear();
        for (DBValue signal : signals) {
            String json = definitionJson(signal);
            signalDefinitions.put(signal.memAddress, json);
            if (startedAtNs > 0) {
                pendingSignals.put(recordingId + "-" + signal.memAddress,
                    new SignalDefinition(this, signal.memAddress, json));
            }
        }
        if (batchReady != null) batchReady.run();
    }

    public synchronized ArrayList<SignalDefinition> peekSignalDefinitions() {
        return new ArrayList<>(pendingSignals.values());
    }

    public synchronized void acknowledgeSignalDefinitions(List<SignalDefinition> batch) {
        for (SignalDefinition signal : batch)
            pendingSignals.remove(signal.recordingId + "-" + signal.memAddress, signal);
    }

    private static String definitionJson(DBValue signal) {
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("name", signal.name);
        metadata.put("type", signal.type);
        metadata.put("memAddress", signal.memAddress);
        metadata.put("offset", signal.offset);
        metadata.put("relationId", signal.relationId);
        metadata.put("lid", signal.lid);
        metadata.put("rid", signal.rid);
        metadata.put("stdO", signal.stdO);
        metadata.put("controllerArea", signal.controllerArea);
        return new Gson().toJson(metadata);
    }

    public static final class Boundary {
        public final UUID recordingId;
        public final long startedAtNs;
        public final Long stoppedAtNs;
        public final boolean recording;
        private Boundary(RecordingSession source) {
            recordingId = source.recordingId;
            startedAtNs = source.startedAtNs;
            recording = source.recording;
            stoppedAtNs = recording ? null : System.currentTimeMillis() * 1_000_000L;
        }
    }

    public synchronized void setBatchReady(Runnable callback) {
        batchReady = callback;
        updateObservedSignals(recordedSignals);
        if (recording && startedAtNs > 0 && boundaries.isEmpty()) boundaries.add(new Boundary(this));
    }

    public synchronized ArrayList<Boundary> peekBoundaries() { return new ArrayList<>(boundaries); }

    public synchronized void acknowledgeBoundaries(List<Boundary> batch) {
        Iterator<Boundary> pending = boundaries.iterator();
        for (Boundary item : batch) {
            if (!pending.hasNext() || pending.next() != item) throw new IllegalArgumentException("Boundary batch mismatch");
        }
        for (int i = 0; i < batch.size(); i++) boundaries.removeFirst();
    }

    public static final class Sample {
        public final UUID producerId;
        public final long sequence;
        public final String definitionJson;
        public final String sessionIp;
        public final UUID recordingId;
        public final long startedAtNs;
        public final long timestampNs;
        public final String memAddress;
        public final DBValue.DBValueType type;
        public final String value;

        private Sample(String sessionIp, UUID recordingId, long startedAtNs, DBValue signal, UUID producerId, long sequence, String definitionJson) {
            this.producerId = producerId;
            this.sequence = sequence;
            this.definitionJson = definitionJson;
            this.sessionIp = sessionIp;
            this.recordingId = recordingId;
            this.startedAtNs = startedAtNs;
            this.timestampNs = signal.lastUpdateTime * 1_000_000L;
            this.memAddress = signal.memAddress;
            this.type = signal.type;
            this.value = signal.actualValue;
        }
    }

    public synchronized void bufferSample(String sessionIp, DBValue signal) {
        if (!recording) return;
        if (sampleBuffer.size() >= MAX_BUFFERED_SAMPLES) {
            stop();
            System.err.println("Recording stopped for " + sessionIp + ": sample buffer is full ("
                + MAX_BUFFERED_SAMPLES + "); pending samples must be written before recording resumes");
            return;
        }
        String definition = signalDefinitions.get(signal.memAddress);
        if (definition == null) {
            definition = definitionJson(signal);
            signalDefinitions.put(signal.memAddress, definition);
        }
        sampleBuffer.addLast(new Sample(sessionIp, recordingId, startedAtNs, signal, producerId, ++sampleSequence, definition));
        if (sampleBuffer.size() % 1000 == 0 && batchReady != null) batchReady.run();
    }

    @JsonIgnore
    public synchronized int getBufferedSampleCount() { return sampleBuffer.size(); }

    /** Single bulk writer: acknowledge this batch only after the database commit succeeds. */
    public synchronized ArrayList<Sample> peekBufferedSamples(int limit) {
        if (limit <= 0) throw new IllegalArgumentException("Batch limit must be positive");
        ArrayList<Sample> batch = new ArrayList<>(Math.min(limit, sampleBuffer.size()));
        for (Sample sample : sampleBuffer) {
            if (batch.size() == limit) break;
            batch.add(sample);
        }
        return batch;
    }

    public synchronized void acknowledgeBufferedSamples(List<Sample> batch) {
        Iterator<Sample> pending = sampleBuffer.iterator();
        for (Sample sample : batch) {
            if (!pending.hasNext() || pending.next() != sample)
                throw new IllegalArgumentException("Batch does not match the pending buffer head");
        }
        for (int i = 0; i < batch.size(); i++) sampleBuffer.removeFirst();
    }

    public UUID recordingId;
    public volatile boolean recording;
    public volatile long startedAtNs;
    public volatile ArrayList<DBValue> recordedSignals = new ArrayList<DBValue>();

    private transient volatile ItemAddress[] currentVarReadObject = new ItemAddress[0];

    public RecordingSession() {
        this(UUID.randomUUID());
    }

    public RecordingSession(UUID recordingId) {
        this.recordingId = recordingId;
    }

    public synchronized String persistenceHash() {
        return recordingId + ":" + recording + ":" + startedAtNs + ":"
            + SessionSchemaHash.calculateObserving(recordedSignals);
    }

    public synchronized void rebuildReadAddresses() {
        ItemAddress[] addresses = new ItemAddress[recordedSignals.size()];
        for (int i = 0; i < addresses.length; i++) {
            DBValue value = recordedSignals.get(i);
            addresses[i] = new ItemAddress(value.relationId, value.getAccessSubArea(), value.lid);
        }
        currentVarReadObject = addresses;
    }

    public synchronized void start() {
        if (recording) return;
        recording = true;
        startedAtNs = System.currentTimeMillis() * 1_000_000L;
        recordingId = UUID.randomUUID();
        updateObservedSignals(recordedSignals);
        boundaries.addLast(new Boundary(this));
        if (batchReady != null) batchReady.run();
    }

    public synchronized void stop() {
        if (!recording) return;
        recording = false;
        boundaries.addLast(new Boundary(this));
        if (batchReady != null) batchReady.run();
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
        sampleBuffer = new ArrayDeque<>();
        boundaries = new ArrayDeque<>();
        pendingSignals = new LinkedHashMap<>();
        signalDefinitions = new HashMap<>();
        producerId = UUID.randomUUID();
        sampleSequence = 0;
        rebuildReadAddresses();
    }
}
