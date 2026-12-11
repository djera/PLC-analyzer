package djera.session.manager;

import djera.analyzer.models.Device;
import djera.analyzer.models.HardwareConfiguration;
import djera.analyzer.models.IecTimerInspection;
import djera.analyzer.models.DtlValue;
import java.util.ArrayDeque;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;

import djera.control.serialization.WebStatusSnapshotProvider;
import djera.control.serialization.WebStatusSnapshots;

import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.Serializable;
import java.lang.ref.SoftReference;
import java.util.concurrent.Semaphore;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

import com.fasterxml.jackson.annotation.JsonIgnore;

import djera.analyzer.PLCS7PlusConn;
import djera.analyzer.models.ActualValue;
import djera.analyzer.models.AnalyzerUpdateValueRequest;
import djera.analyzer.models.DBValue;
import djera.analyzer.models.DataBlock;
import djera.analyzer.models.ProgramNode;
import djera.analyzer.models.S7CommPlusPacket;
import djera.analyzer.models.S7CommPlusPacket.Attribute;
import djera.analyzer.models.S7CommPlusPacket.BlobValue;
import djera.analyzer.models.S7CommPlusPacket.Cursor;
import djera.analyzer.models.S7CommPlusPacket.ItemAddress;
import djera.analyzer.models.S7CommPlusPacket.MultiVarStructValue;
import djera.analyzer.models.S7CommPlusPacket.NativeArrayValue;
import djera.control.serialization.RealtimeSerializable;

public class Session extends RealtimeSerializable implements Serializable, WebStatusSnapshotProvider {

    public static final int MAX_SIGNAL_REQUESTS = 50;
    // Avoid simultaneous full export allocation for every PLC in a bulk pull.
    private static final Semaphore MACHINE_EXPORT_BUILDS = new Semaphore(2);

	/**
	 * 
	 */
	private static final long serialVersionUID = 9000639191613605052L;
	private static final long TIMEOUT_THRESHOLD = 1000;
	private static final long OPTIMIZED_BLOCK = 0x05;
	public String name = "";
	public String ip = "";
	public short refreshTime = 5;
    public boolean readDeviceData;
    public synchronized boolean hasDeviceData() {
        return (connection != null && connection.deviceData != null && connection.deviceData.rootObject != null
                && connection.deviceData.rootObject.getRelationId() == 2)
            || (rootObject != null && rootObject.getDeviceData() != null && rootObject.getDeviceData().rootObject != null
                && rootObject.getDeviceData().rootObject.getRelationId() == 2);
    }
    public Map<String, Object> getNetworkData() {
        S7CommPlusPacket packet;
        synchronized (this) {
            packet = connection != null && connection.deviceData != null ? connection.deviceData
                : rootObject == null ? null : rootObject.getDeviceData();
        }
        Map<String, Object> result = HardwareConfiguration.network(packet);
        result.put("ip", ip);
        return result;
    }

    /** Debug: dump a device object's raw attributes/subtree, hunting for the PROFINET diagnostic address. */
    public Map<String, Object> dumpDeviceAttributes(int hardwareId) {
        S7CommPlusPacket packet;
        synchronized (this) {
            packet = connection != null && connection.deviceData != null ? connection.deviceData
                : rootObject == null ? null : rootObject.getDeviceData();
        }
        return HardwareConfiguration.dumpDeviceAttributes(packet, hardwareId);
    }
	public volatile boolean running;
	public volatile boolean connected;
	public volatile String connectionState = PLCS7PlusConn.ConnectionState.NO_CONNECTION.name();
	public volatile int lastError;
	public transient volatile String lastException = "";
	public volatile ArrayList<DataBlock> dbList = new ArrayList<DataBlock>();
    public volatile ArrayList<Device> devices = new ArrayList<>();

	public transient volatile ArrayList<ProgramNode> programNodes = new ArrayList<>();
    private transient volatile boolean compiledProgramsDirty = true;
    public boolean isCompiledProgramCacheDirty() { return compiledProgramsDirty; }
    public synchronized void markCompiledProgramsSaved(ArrayList<ProgramNode> saved) {
        if (programNodes == saved) compiledProgramsDirty = false;
    }

    public volatile String schemaHash = SessionSchemaHash.calculate(dbList);
	public volatile ArrayList<DBValue> observingList = new ArrayList<>();
	public ConcurrentMap<String, ActualValue> actualValues = new ConcurrentHashMap<>();
    private transient volatile long actualValuesRevision;

    public long getActualValuesRevision() { return actualValuesRevision; }
	public volatile RecordingSession recordingSession = new RecordingSession();
	private transient volatile HashMap<String, DBValue> flatList = new HashMap<>();
    private transient volatile Map<String, List<SignalExplorer.Reference>> signalWriters = new LinkedHashMap<>();
    private transient ArrayDeque<SignalRead> signalReads = new ArrayDeque<>();
    private transient SignalRead activeSignalRead;

    /** Monotonic per-request phases; never shared between queued reads. */
    public static final class TimedSignalRead extends CompletableFuture<Object> {
        private long phaseAt = System.nanoTime(), queueNanos, plcNanos, decodeNanos;
        private String phase = "queue";
        private int batches;
        private synchronized void phase(String next) {
            long now = System.nanoTime(), elapsed = now - phaseAt;
            if ("queue".equals(phase)) queueNanos += elapsed;
            else if ("plc".equals(phase)) plcNanos += elapsed;
            else if ("decode".equals(phase)) decodeNanos += elapsed;
            phaseAt = now; phase = next;
            if ("plc".equals(next)) batches++;
        }
        public synchronized Map<String, Object> timings() {
            long elapsed = System.nanoTime() - phaseAt;
            Map<String, Object> values = new LinkedHashMap<>();
            values.put("queue_ms", (queueNanos + ("queue".equals(phase) ? elapsed : 0)) / 1e6);
            values.put("plc_read_ms", (plcNanos + ("plc".equals(phase) ? elapsed : 0)) / 1e6);
            values.put("decode_ms", (decodeNanos + ("decode".equals(phase) ? elapsed : 0)) / 1e6);
            values.put("batches", batches);
            values.put("phase", phase);
            return values;
        }
        @Override public boolean complete(Object value) { phase("done"); return super.complete(value); }
        @Override public boolean completeExceptionally(Throwable error) { phase("done"); return super.completeExceptionally(error); }
        @Override public boolean cancel(boolean interrupt) { if (!isDone()) phase("cancelled"); return super.cancel(interrupt); }
    }

    private static final class SignalRead {
        final ArrayList<DBValue> values;
        final boolean snapshot;
        final TimedSignalRead result = new TimedSignalRead();
        final Map<String, Object> readings = new LinkedHashMap<>();
        ArrayList<DBValue> batch;
        int nextOffset;
        SignalRead(ArrayList<DBValue> values, boolean snapshot) { this.values = values; this.snapshot = snapshot; }
    }

    public DBValue findSignal(String address) { return flatList.get(address); }

    public boolean isAddressBookReady() {
        S7CommPlusPacket current = rootObject;
        return current != null && current.addressBookCompiled;
    }

    /** Reclaimable completed exports; in-flight builds stay strongly shared until completion. */
    private transient SoftReference<MachineDefinitions> machineDefinitions;
    private transient MachineDefinitions buildingMachineDefinitions;

    private static final class MachineDefinitions {
        final List<ProgramNode> programs;
        final Map<String, DBValue> values;
        final List<DataBlock> blocks;
        final CompletableFuture<Map<String, Object>> result = new CompletableFuture<>();
        MachineDefinitions(List<ProgramNode> programs, Map<String, DBValue> values, List<DataBlock> blocks) {
            this.programs = programs; this.values = values; this.blocks = blocks;
        }
    }

    public Map<String, Object> getMachineData() {
        MachineDefinitions definitions;
        ArrayList<ProgramNode> programs = null;
        Map<String, DBValue> values = null;
        ArrayList<Device> deviceSnapshot;
        Map<String, List<SignalExplorer.Reference>> writerSnapshot = null;
        Map<String, Object> result = new LinkedHashMap<>();
        boolean build;
        boolean online;
        synchronized (this) {
            result.put("ip", ip);
            result.put("addressBookReady", isAddressBookReady());
            online = connected;
            deviceSnapshot = devices == null ? new ArrayList<>() : new ArrayList<>(devices);
            definitions = buildingMachineDefinitions != null ? buildingMachineDefinitions
                : machineDefinitions == null ? null : machineDefinitions.get();
            build = definitions == null || definitions.programs != programNodes
                || definitions.values != flatList || definitions.blocks != dbList;
            if (build) {
                programs = new ArrayList<>(programNodes);
                values = new LinkedHashMap<>(flatList);
                if (signalWriters == null) signalWriters = SignalExplorer.index(programNodes);
                writerSnapshot = new LinkedHashMap<>(signalWriters);
                definitions = new MachineDefinitions(programNodes, flatList, dbList);
                buildingMachineDefinitions = definitions;
                machineDefinitions = new SoftReference<>(definitions);
            }
        }
        // Concurrent callers share the same build; no evaluation or waiting holds the session monitor.
        if (build) {
            MACHINE_EXPORT_BUILDS.acquireUninterruptibly();
            try {
                Map<String, Object> exported = new LinkedHashMap<>();
                exported.put("programNodes", SignalExplorer.blockDefinitions(programs, values, online));
                Map<String, List<Map<String, Object>>> writers = new LinkedHashMap<>();
                for (Map.Entry<String, List<SignalExplorer.Reference>> entry : writerSnapshot.entrySet()) {
                    List<Map<String, Object>> references = new ArrayList<>();
                    for (SignalExplorer.Reference reference : entry.getValue()) {
                        Map<String, Object> writer = new LinkedHashMap<>();
                        writer.put("programRelationId", reference.program.relationId);
                        writer.put("programName", reference.program.name);
                        writer.put("blockNumber", reference.program.blockNumber);
                        writer.put("networkRefId", reference.network.refId);
                        writer.put("networkPosition", reference.network.position);
                        writer.put("elementId", reference.elementId);
                        writer.put("pin", reference.pin);
                        references.add(writer);
                    }
                    writers.put(entry.getKey(), references);
                }
                exported.put("signalWriters", writers);
                definitions.result.complete(exported);
            } catch (RuntimeException | Error failure) {
                definitions.result.completeExceptionally(failure);
                synchronized (this) {
                    if (machineDefinitions != null && machineDefinitions.get() == definitions) machineDefinitions = null;
                }
                throw failure;
            } finally {
                MACHINE_EXPORT_BUILDS.release();
                synchronized (this) {
                    if (buildingMachineDefinitions == definitions) buildingMachineDefinitions = null;
                }
            }
        }
        result.put("flatList", definitions.values);
        result.putAll(definitions.result.join());
        ArrayList<Map<String, Object>> deviceAddresses = new ArrayList<>();
        for (Device device : deviceSnapshot) deviceAddresses.add(device.addressData());
        result.put("devices", deviceAddresses);
        return result;
    }

    public synchronized CompletableFuture<Object> readSignal(DBValue value) {
        return enqueueSignalRead(new ArrayList<>(Collections.singletonList(value)), false);
    }

    public synchronized CompletableFuture<Object> readSignals(ArrayList<DBValue> values) {
        if (values == null || values.isEmpty())
            throw new IllegalArgumentException("Provide at least one signal");
        return enqueueSignalRead(new ArrayList<>(values), true);
    }

    private CompletableFuture<Object> enqueueSignalRead(ArrayList<DBValue> values, boolean snapshot) {
        if (!connected) throw new IllegalStateException("PLC is disconnected");
        for (DBValue value : values) validateSignalRead(value, snapshot);
        if (signalReads == null) signalReads = new ArrayDeque<>();
        SignalRead read = new SignalRead(values, snapshot);
        signalReads.add(read);
        return read.result;
    }

    public static void validateSignalRead(DBValue value, boolean snapshot) {
        if (value == null) throw new IllegalArgumentException("Signal is missing");
        if (value.definitionStatus != null && !value.childDefinitionIds.isEmpty())
            throw new IllegalArgumentException("Structured I/O definition cannot be read as a complete snapshot: " + value.definitionIssue);
        if (snapshot && IecTimerInspection.isTimer(value)) return;
        if (snapshot && (value.type == DBValue.DBValueType.STRUCT || value.type == DBValue.DBValueType.ARRAY)
                && value.children != null && !value.children.isEmpty() && value.lid != null) return;
        if (!value.readable || value.lid == null || value.lid.length == 0 || value.type == DBValue.DBValueType.STRUCT
                || value.type == DBValue.DBValueType.ARRAY || value.type == DBValue.DBValueType.UNKNOWN)
            throw new IllegalArgumentException("Signal read requires a readable scalar signal: " + value.memAddress);
    }

    public synchronized ArrayList<DBValue> beginSignalRead() {
        if (activeSignalRead != null) return null;
        if (signalReads == null) return null;
        while (!signalReads.isEmpty()) {
            SignalRead read = signalReads.remove();
            if (read.result.isDone()) continue;
            activeSignalRead = read;
            read.result.phase("plc");
            int end = (int)Math.min((long)read.values.size(), (long)read.nextOffset + MAX_SIGNAL_REQUESTS);
            read.batch = new ArrayList<>(read.values.subList(read.nextOffset, end));
            read.nextOffset = end;
            return read.batch;
        }
        return null;
    }

    private static String scalarValue(DBValue value, Attribute attribute) {
        if (value != null && value.type == DBValue.DBValueType.STRING && attribute.value instanceof NativeArrayValue)
            return ((NativeArrayValue) attribute.value).getPlcString();
        return value != null && value.type == DBValue.DBValueType.DTL
            ? DtlValue.decode(attribute.value) : attribute.getString();
    }

    public synchronized void failSignalReads(String reason) {
        IllegalStateException failure = new IllegalStateException(reason);
        if (activeSignalRead != null) activeSignalRead.result.completeExceptionally(failure);
        activeSignalRead = null;
        if (signalReads != null) {
            for (SignalRead read : signalReads) read.result.completeExceptionally(failure);
            signalReads.clear();
        }
    }

    public synchronized void rejectSignalRead(String reason) {
        if (activeSignalRead != null && activeSignalRead.batch != null && activeSignalRead.batch.size() == 1) {
            DBValue value = activeSignalRead.batch.get(0);
            if (value.lid != null) removeRejectedObservation(new ItemAddress(value.relationId, value.getAccessSubArea(), value.lid));
        }
        finishSignalRead(null, new IllegalStateException(reason));
    }

    public synchronized void finishSignalRead(S7CommPlusPacket response, Exception failure) {
        SignalRead read = activeSignalRead;
        activeSignalRead = null;
        if (read == null || read.result.isDone()) return;
        read.result.phase("decode");
        if (failure != null) { read.result.completeExceptionally(failure); return; }
        try {
            if (response == null || response.rootObject == null || response.rootObject.attributes.size() != read.batch.size())
                throw new IllegalArgumentException("Incomplete signal snapshot response");
            ArrayList<String> decoded = new ArrayList<>();
            for (int i = 0; i < read.batch.size(); i++) {
                DBValue value = read.batch.get(i);
                decoded.add(value.type == DBValue.DBValueType.STRUCT || value.type == DBValue.DBValueType.ARRAY
                    || IecTimerInspection.isTimer(value) ? null : scalarValue(value, response.rootObject.attributes.get(i)));
            }
            long capturedAt = System.currentTimeMillis();
            Map<String, Object> readings = new LinkedHashMap<>();
            for (int i = 0; i < read.batch.size(); i++) {
                DBValue value = read.batch.get(i);
                if (IecTimerInspection.isTimer(value)) {
                    Map<String, Object> sample = new LinkedHashMap<>();
                    S7CommPlusPacket.S7Value packed = response.rootObject.attributes.get(i).value;
                    Map<String, Object> timer = IecTimerInspection.decode(packed);
                    sample.put("rawResponse", packed.inspection());
                    sample.put("timerValues", timer.get("values"));
                    sample.put("timerDecoding", timer);
                    sample.put("lastUpdateTime", capturedAt);
                    readings.put(value.memAddress, sample);
                    continue;
                }
                if (value.type == DBValue.DBValueType.STRUCT || value.type == DBValue.DBValueType.ARRAY) {
                    S7CommPlusPacket.S7Value packed = response.rootObject.attributes.get(i).value;
                    BlobValue blob = packed instanceof BlobValue ? (BlobValue) packed
                        : packed instanceof MultiVarStructValue ? ((MultiVarStructValue) packed).getLargestBlob() : null;
                    if (blob == null && !(packed instanceof NativeArrayValue)) throw new IllegalArgumentException("Packed response - no byte payload provided: " + value.memAddress);
                    byte[] bytes = packed instanceof NativeArrayValue ? ((NativeArrayValue) packed).getElementPayload() : blob.getValue();
                    char[] hex = new char[bytes.length * 2];
                    String digits = "0123456789ABCDEF";
                    for (int offset = 0; offset < bytes.length; offset++) {
                        int unsigned = bytes[offset] & 0xff;
                        hex[offset * 2] = digits.charAt(unsigned >>> 4);
                        hex[offset * 2 + 1] = digits.charAt(unsigned & 15);
                    }
                    Map<String, Object> sample = new LinkedHashMap<>();
                    sample.put("payloadHex", new String(hex)); sample.put("byteLength", bytes.length);
                    sample.put("lastUpdateTime", capturedAt);
                    ArrayList<DBValue> fields = DBValue.flattenChildren(value);
                    ArrayList<DBValue> decodable = new ArrayList<>(fields);
                    decodable.removeIf(field -> field.packedOnly);
                    ArrayList<String> memberValues = null;
                    String decodeError = null;
                    try {
                        if (decodable.size() != fields.size() && decodable.stream().anyMatch(field -> field.stdO == null || field.stdO.trim().isEmpty()))
                            throw new IllegalArgumentException("Cannot safely skip packed-only fields without offsets");
                        memberValues = decodePackedResponse(packed, decodable);
                    } catch (RuntimeException error) {
                        decodeError = error.getMessage() == null ? "Packed member decoding unavailable" : error.getMessage();
                        sample.put("decodingError", decodeError);
                    }
                    ArrayList<Map<String, Object>> members = new ArrayList<>();
                    int memberIndex = 0;
                    for (DBValue field : fields) {
                        Map<String, Object> member = new LinkedHashMap<>();
                        member.put("name", field.name); member.put("memAddress", field.memAddress); member.put("type", field.type);
                        String actual = field.packedOnly || memberValues == null ? null : memberValues.get(memberIndex);
                        if (!field.packedOnly) memberIndex++;
                        member.put("actualValue", actual); member.put("lastUpdateTime", actual == null ? null : capturedAt);
                        if (field.packedOnly) member.put("status", "Packed-only member skipped");
                        else if (actual == null) member.put("status", decodeError == null ? "Member decoding unavailable" : decodeError);
                        members.add(member);
                    }
                    sample.put("members", members);
                    readings.put(value.memAddress, sample);
                    continue;
                }
                value.actualValue = decoded.get(i); value.lastUpdateTime = capturedAt;
                updateObservingValue(value);
                Map<String, Object> sample = new LinkedHashMap<>();
                sample.put("actualValue", decoded.get(i)); sample.put("lastUpdateTime", capturedAt);
                if (value.type == DBValue.DBValueType.DTL && "UNKNOWN".equals(decoded.get(i)))
                    sample.put("error", "Invalid or unsupported DTL value");
                readings.put(value.memAddress, sample);
            }
            if (read.snapshot) {
                read.readings.putAll(readings);
                if (read.nextOffset < read.values.size()) {
                    if (!read.result.isDone()) { read.result.phase("queue"); signalReads.addFirst(read); }
                } else read.result.complete(read.readings);
            }
            else {
                DBValue value = read.values.get(0);
                Map<String, Object> result = new LinkedHashMap<>();
                result.put("ip", ip); result.put("memAddress", value.memAddress);
                result.put("value", decoded.get(0)); result.put("lastUpdateTime", capturedAt);
                if (value.type == DBValue.DBValueType.DTL && "UNKNOWN".equals(decoded.get(0)))
                    result.put("error", "Invalid or unsupported DTL value");
                read.result.complete(result);
            }
        } catch (Exception e) { read.result.completeExceptionally(e); }
    }

    public synchronized CompletableFuture<Object> exploreSignal(DBValue value) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("ip", ip); result.put("memAddress", value.memAddress);
        if (signalWriters == null) signalWriters = SignalExplorer.index(programNodes);
        List<SignalExplorer.Reference> writers = signalWriters.get(value.memAddress);
        List<SignalExplorer.Reference> capturedWriters = writers == null ? Collections.emptyList()
                : SignalExplorer.withTimerWriters(new ArrayList<>(writers), signalWriters);
        result.put("writers", capturedWriters);
        Set<String> addresses = SignalExplorer.dependencies(capturedWriters);
        addresses.add(value.memAddress);
        ArrayList<DBValue> values = new ArrayList<>();
        for (String address : addresses) {
            DBValue member = flatList.get(address);
            if (member != null) values.add(member);
        }
        CompletableFuture<Object> read = enqueueSignalRead(values, true);
        CompletableFuture<Object> snapshot = read.thenApply(readings -> {
            result.put("connected", true); result.put("capturedAt", System.currentTimeMillis());
            result.put("readings", readings);
            return result;
        });
        snapshot.whenComplete((ignored, failure) -> { if (snapshot.isCancelled()) read.cancel(false); });
        return snapshot;
    }
	public volatile String observingHash = SessionSchemaHash.calculateObserving(observingList);
	public transient volatile S7CommPlusPacket rootObject;
    public transient volatile DBValue peekItem;
    public transient volatile DBValue activePeekItem;
    public transient volatile Map<String, Object> lastPackedInspection;
    private transient ConcurrentMap<String, Map<String, Object>> packedInspections = new ConcurrentHashMap<>();

    private synchronized ConcurrentMap<String, Map<String, Object>> packedInspections() {
        if (packedInspections == null) packedInspections = new ConcurrentHashMap<>();
        return packedInspections;
    }

    public void captureTimerInspection(DBValue timer, S7CommPlusPacket response) {
        capturePackedInspection(timer, response, true);
    }

    public void capturePeekError(DBValue value, String message) {
        lastException = message;
        if (value == null) return;
        Map<String, Object> inspection = new LinkedHashMap<>();
        inspection.put("ip", ip); inspection.put("memAddress", value.memAddress);
        inspection.put("capturedAt", System.currentTimeMillis());
        inspection.put("status", "Peek failed"); inspection.put("error", message);
        Map<String, Object> captured = Collections.unmodifiableMap(inspection);
        packedInspections().put(value.memAddress, captured);
        value.packedInspection = captured;
        for (DataBlock block : dbList) if (Objects.equals(block.memAddress, value.memAddress)) block.packedInspection = captured;
        lastPackedInspection = captured;
    }

    public static Boolean packedLayout(DBValue value, S7CommPlusPacket.S7Value response) {
        if (value.lid == null || value.lid.length != 0) return null;
        return DataBlock.detectOptimizedLayout(response);
    }

    public void capturePackedInspection(DBValue timer, S7CommPlusPacket response, boolean timerDecode) {
        if (response == null || response.rootObject == null || response.rootObject.attributes.isEmpty())
            throw new IllegalArgumentException("Empty packed inspection response");
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("ip", ip); result.put("memAddress", timer.memAddress);
        result.put("relationId", timer.relationId); result.put("lid", timer.lid.clone());
        result.put("capturedAt", System.currentTimeMillis());
        result.put("optimized", packedLayout(timer, response.rootObject.attributes.get(0).value));
        if (!timerDecode && Boolean.TRUE.equals(result.get("optimized"))) {
            result.put("packedDataOffset", optimizedDataOffset(response.rootObject.attributes.get(0).value, DBValue.flattenChildren(timer)));
        }
        result.put("status", timerDecode ? "IEC_TIMER decoding; raw CPU response retained" : "Raw packed DB response retained");
        if (timerDecode) result.put("decoding", IecTimerInspection.decode(response.rootObject.attributes.get(0).value));
        List<Map<String, Object>> attributes = new ArrayList<>();
        for (S7CommPlusPacket.Attribute attribute : response.rootObject.attributes) {
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("attributeId", attribute.getId()); entry.put("value", attribute.value.inspection());
            attributes.add(entry);
        }
        result.put("attributes", attributes);
        Map<String, Object> captured = Collections.unmodifiableMap(result);
        packedInspections().put(timer.memAddress, captured);
        timer.packedInspection = captured;
        lastPackedInspection = captured;
        // Discovery owns the layout and program bindings. A changed DB requires
        // an address-book reread; Peek only attaches captures and decoded values.
        for (DataBlock block : dbList) restorePackedInspections(block, flatList);
    }

    public void restorePackedInspections(DataBlock block, Map<String, DBValue> indexed) {
        block.packedInspection = packedInspections().get(block.memAddress);
        if (block.optimized == null && block.packedInspection != null)
            block.optimized = (Boolean)block.packedInspection.get("optimized");
        DBValue root = indexed.get(block.memAddress);
        if (root != null) { root.packedInspection = block.packedInspection; root.optimized = block.optimized; }
        for (DBValue value : block.values) value.applyOptimizedLayout(block.optimized, block.dbNumber);
        IecTimerInspection.applyValues(block.values, block.packedInspection);
        restorePackedChildren(block.values);
    }

    private void restorePackedChildren(List<DBValue> values) {
        for (DBValue value : values) {
            value.packedInspection = packedInspections().get(value.memAddress);
            IecTimerInspection.applyValues(value.children, value.packedInspection);
            restorePackedChildren(value.children);
        }
    }
    private transient LinkedHashMap<String, DBValue> tracePeekQueue;

    public synchronized void enqueueTraceSignals(List<String> addresses) {
        LinkedHashMap<String, DBValue> resolved = new LinkedHashMap<>();
        for (String address : addresses) {
            DBValue value = flatList.get(address);
            if (value == null || !value.readable || value.lid == null || value.lid.length == 0)
                throw new IllegalArgumentException("Unknown or unreadable trace signal: " + address);
            resolved.put(address, value);
        }
        if (tracePeekQueue == null) tracePeekQueue = new LinkedHashMap<>();
        tracePeekQueue.putAll(resolved);
    }

    public synchronized void prepareTracePeek() {
        if (peekItem != null || tracePeekQueue == null || tracePeekQueue.isEmpty()) return;
        String address = tracePeekQueue.keySet().iterator().next();
        peekItem = tracePeekQueue.remove(address);
    }

    public void updateScalarPeek(S7CommPlusPacket response, DBValue value) {
        if (response.rootObject == null || response.rootObject.attributes.isEmpty())
            throw new IllegalArgumentException("Empty trace signal response");
        value.actualValue = scalarValue(value, response.rootObject.attributes.get(0));
        value.lastUpdateTime = System.currentTimeMillis();
        updateObservingValue(value);
    }

	transient PLCS7PlusConn connection;
	private transient Thread workerThread;

	public Session() {
	}

	public Session(String name, String ip, short refreshTime) {
		configure(name, ip, refreshTime);
	}

	private void readObject(ObjectInputStream input) throws IOException, ClassNotFoundException {
		input.defaultReadObject();
		if (recordingSession == null) recordingSession = new RecordingSession();
		connection = null;
		workerThread = null;
		running = false;
		connected = false;
		connectionState = PLCS7PlusConn.ConnectionState.NO_CONNECTION.name();
		lastError = 0;
		lastException = "";
		rootObject = null;
		flatList = new HashMap<>();
		programNodes = new ArrayList<>();
        compiledProgramsDirty = true;
		if (dbList == null) dbList = new ArrayList<>();
        if (devices == null) devices = new ArrayList<>();
		if (observingList == null) observingList = new ArrayList<>();
		for (DataBlock block : dbList) indexRestoredValues(block.values);
		actualValues = new ConcurrentHashMap<>();
	}

    private void indexRestoredValues(ArrayList<DBValue> values) {
        if (values == null) return;
        for (DBValue value : values) {
            if (value.readable && value.memAddress != null && !value.memAddress.isEmpty()) {
                flatList.put(value.memAddress, value);
            }
            if (value.definitionId != null) flatList.put(value.definitionId, value);
            indexRestoredValues(value.children);
        }
    }

	public synchronized void configure(String name, String ip, short refreshTime) {
		if (isRunning()) {
			throw new IllegalStateException("Cannot reconfigure a running PLC session");
		}
		if (ip == null || ip.trim().isEmpty()) {
			throw new IllegalArgumentException("PLC IP address cannot be empty");
		}
		this.name = name == null || name.trim().isEmpty() ? ip : name;
		this.ip = ip;
		this.refreshTime = refreshTime;
		this.connection = null;
		this.workerThread = null;
		this.running = false;
		this.connected = false;
		this.connectionState = PLCS7PlusConn.ConnectionState.NO_CONNECTION.name();
		this.lastException = "";
	}

	public synchronized void start() {
		if (isRunning()) return;

		connection = new PLCS7PlusConn(this, name, ip, refreshTime);
		workerThread = new Thread(connection, "plc-" + name + "-" + ip);
		workerThread.setDaemon(true);
		running = true;
		workerThread.start();
	}

	public synchronized void close() {
        failSignalReads("PLC session closed");
		PLCS7PlusConn currentConnection = connection;
		Thread currentThread = workerThread;

		if (currentConnection != null) currentConnection.close();
		if (currentThread != null) currentThread.interrupt();

		if (currentThread != null && currentThread != Thread.currentThread()) {
			try {
				currentThread.join(2000);
			} catch (InterruptedException interrupted) {
				Thread.currentThread().interrupt();
			}
		}

		refresh(false);
		connection = null;
		workerThread = null;
		running = false;
		connected = false;
		connectionState = PLCS7PlusConn.ConnectionState.NO_CONNECTION.name();
	}

	public synchronized void refresh(boolean firstConnect) {
		if (connection != null) {
			connected = connection.connected;
			lastError = connection.lastError;
			connectionState = connection.connectionState.name();
			if (connection.rootObject != null) {
				rootObject = connection.rootObject;
				connection.setObservingItems(this.observingList);
			}
		}
		running = workerThread != null && workerThread.isAlive();
		if (!running) {
			connected = false;
			if (firstConnect) start();
		}
	}

	@JsonIgnore
	public synchronized boolean isSecure() {
		return connected && connection != null && connection.connected && connection.secure;
	}

	public synchronized boolean isRunning() {
		running = workerThread != null && workerThread.isAlive();
		if (!running) connected = false;
		return running;
	}

	@JsonIgnore
	public synchronized PLCS7PlusConn getConnection() {
		return connection;
	}

	public void updateObservingValues(ArrayList<DBValue> values) {
		if (values == null) throw new IllegalArgumentException("Observing list cannot be null");
		ArrayList<DBValue> published = new ArrayList<>(values);
		String hash = SessionSchemaHash.calculateObserving(published);
		synchronized (this) {
			this.observingList = published;
			this.observingHash = hash;
            recordingSession.updateObservedSignals(published);
		}
	}
	
    public synchronized boolean removeRejectedObservation(ItemAddress rejected) {
        ArrayList<DBValue> remaining = new ArrayList<>(observingList);
        boolean removed = remaining.removeIf(value -> value.relationId == rejected.accessArea
            && value.getAccessSubArea().code() == rejected.accessSubArea && Arrays.equals(value.lid, rejected.lids));
        if (!removed) return false;
        updateObservingValues(remaining);
        recordingSession.rebuildReadAddresses();
        if (actualValues.remove(DBValue.addressKey(rejected.accessArea, rejected.lids)) != null) actualValuesRevision++;
        return true;
    }

	public synchronized void updateObservingValue(DBValue value) {
		ActualValue existing = this.findObservingValue(value);
		long now = new Date().getTime();
		if (existing != null) {
			existing.value = value.actualValue;
			existing.type = value.type;
			existing.lastUpdateTime = now;
		} else {
			ActualValue v = new ActualValue(value);
			actualValues.put(value.memAddress, v);
		}
        actualValuesRevision++;
	}

	public synchronized void removeStaleActualValues(long cutoffTime) {
		actualValues.entrySet().removeIf(entry -> entry.getValue().lastUpdateTime < cutoffTime);
	}

	private ActualValue findObservingValue(DBValue target) {
		try {
			ActualValue v = actualValues.get(target.memAddress);
			return v;
		} catch (Exception e) {
			lastException = e.toString();
			e.printStackTrace();
		}
		return null;
	}
	
	public void updateSetValues(AnalyzerUpdateValueRequest request) {
		if (this.connection != null) {
			this.connection.currentVarSetObject = request.getRequestObject();
		}
	}

    /** Publish a rebuilt DB list and matching hash together for WebSocket snapshots. */
    public void updateDbList(ArrayList<DataBlock> values) {
        if (values == null) throw new IllegalArgumentException("DB list cannot be null");
        ArrayList<DataBlock> published = new ArrayList<DataBlock>(values);
        String hash = SessionSchemaHash.calculate(published);
        synchronized (this) {
            dbList = published;
            machineDefinitions = null;
            buildingMachineDefinitions = null;
            schemaHash = hash;
        }
    }

	public synchronized void updateProgramNodes(ArrayList<ProgramNode> values) {
		programNodes = new ArrayList<>(values);
        compiledProgramsDirty = true;
        signalWriters = SignalExplorer.index(values);
        machineDefinitions = null;
        buildingMachineDefinitions = null;
	}

	@Override
	public Object createWebStatusSnapshot() {
		Map<String, Object> captured = new LinkedHashMap<>();
		// Capture metadata and published list references only; copy trees outside the lock.
		synchronized (this) {
			captured.put("name", name);
			captured.put("ip", ip);
			captured.put("refreshTime", refreshTime);
			captured.put("running", running);
			captured.put("connected", connected);
			captured.put("secure", isSecure());
			captured.put("connectionState", connectionState);
			captured.put("lastError", lastError);
			captured.put("lastException", lastException);
			captured.put("dbList", dbList);
            captured.put("devices", devices == null ? Collections.emptyList() : devices);
            captured.put("hasDeviceData", hasDeviceData());
            captured.put("schemaHash", schemaHash);
			captured.put("observingList", observingList);
			captured.put("observingHash", observingHash);
			captured.put("recordingSession", recordingSession);
		}
		// Both lists are built before publication and replaced, never edited in place.
		return WebStatusSnapshots.snapshot(captured);
	}

	public synchronized void updateHashMap(HashMap<String, DBValue> flatList) {
		this.flatList = flatList;
        machineDefinitions = null;
        buildingMachineDefinitions = null;
	}

	public void updateActualValues(S7CommPlusPacket rootObject, S7CommPlusPacket values, RecordingSession recording) {
        updateActualValues(values, recording, recording.getCurrentVarReadObject());
    }

    public void updateActualValues(S7CommPlusPacket values, RecordingSession recording, ItemAddress[] addresses) {
		for (int i=0; i<addresses.length; i++) {
			ItemAddress item = addresses[i]; 
			if (values.rootObject != null && values.rootObject.attributes.size() > i && item.lids.length > 0) {
				String mLid = DBValue.addressKey(item.accessArea, item.lids);
				Attribute a = values.rootObject.attributes.get(i);
				DBValue memArea = this.flatList.get(mLid);
				String value = scalarValue(memArea, a);
				if (memArea != null) {
					memArea.actualValue = value;
					memArea.lastUpdateTime = new Date().getTime();
					updateObservingValue(memArea);
                    recording.bufferSample(ip, memArea);
				}
			}
		}
	}

    private static ArrayList<String> decodePackedResponse(S7CommPlusPacket.S7Value response, ArrayList<DBValue> flat) {
			if (response instanceof NativeArrayValue) {
                NativeArrayValue array = (NativeArrayValue) response;
                List<String> values = array.getValues();
                if (values.size() != flat.size()) throw new IllegalArgumentException("Native array count does not match discovered members: " + values.size() + " received, " + flat.size() + " expected; reread the address book");
                DBValue.DBValueType type = DBValue.DBValueType.fromS7DataType(array.getDataType());
                for (DBValue field : flat) {
                    boolean compatible = field.type == type && type != DBValue.DBValueType.UNKNOWN
                        || type == DBValue.DBValueType.DINT && field.type == DBValue.DBValueType.TIME
                        || type == DBValue.DBValueType.USINT && (field.type == DBValue.DBValueType.CHAR || field.type == DBValue.DBValueType.BYTE);
                    if (!compatible) throw new IllegalArgumentException("Native array datatype does not match discovered member " + field.name);
                }
                return new ArrayList<>(values);
            }
			BlobValue b = null;
			DBType dbType = DBType.STANDARD;

			if (response instanceof BlobValue) {
				// inner parts of DB
				b = (BlobValue) response;
                if (b.isTypedStructure()) {
                    if (!b.hasSupportedPackedFlags())
                        throw new IllegalArgumentException(String.format("Unsupported typed-structure packed flags 0x%04X", b.getFlags()));
                    dbType = (b.getFlags() & BlobValue.PACKED_CLASSIC_OFFSETS) != 0 ? DBType.STANDARD
                        : b.isNativeOptimizedStructure() ? DBType.OPTIMIZED : DBType.REPORTED_BIG_ENDIAN;
                }
			}

			if (response instanceof MultiVarStructValue) {
				// entire DB
				MultiVarStructValue s = (MultiVarStructValue) response;
				b = DataBlock.packedData(s);
                Boolean layout = DataBlock.detectOptimizedLayout(s);
				if (Boolean.TRUE.equals(layout) || (layout == null && b != null && b.idNumber == OPTIMIZED_BLOCK)) dbType = DBType.OPTIMIZED;
                if (dbType == DBType.OPTIMIZED && flat.stream().anyMatch(field -> field.retained != null))
                    return decodeOptimizedSections(s, flat);
			}

			if (b == null)  throw new IllegalArgumentException("Packed response - no data provided");

            byte[] packed = b.getValue();
            int dataOffset = dbType == DBType.OPTIMIZED && response instanceof MultiVarStructValue
                ? optimizedDataOffset(response, flat) : 0;
            return decodePackedValues(new Cursor(Arrays.copyOfRange(packed, dataOffset, packed.length)), flat, dbType);
    }

    private static ArrayList<String> decodeOptimizedSections(MultiVarStructValue response, ArrayList<DBValue> flat) {
        BlobValue retained = null, volatileData = null;
        for (S7CommPlusPacket.S7Value part : response.getChildren()) if (part instanceof BlobValue) {
            BlobValue blob = (BlobValue) part;
            if (part.idNumber == 4) retained = blob;
            if (part.idNumber == 5) volatileData = blob;
        }
        ArrayList<DBValue> retainedFields = new ArrayList<>(), volatileFields = new ArrayList<>();
        for (DBValue field : flat) (Boolean.TRUE.equals(field.retained) ? retainedFields : volatileFields).add(field);
        ArrayList<String> retainedValues = new ArrayList<>(), volatileValues = new ArrayList<>();
        if (!retainedFields.isEmpty()) {
            if (retained == null || retained.getValue().length == 0)
                throw new IllegalArgumentException("Retained DB data section is missing");
            retainedValues = decodePackedValues(new Cursor(retained.getValue()), retainedFields, DBType.OPTIMIZED);
        }
        if (!volatileFields.isEmpty()) {
            if (volatileData == null || volatileData.getValue().length == 0)
                throw new IllegalArgumentException("Volatile DB data section is missing");
            byte[] bytes = volatileData.getValue();
            int origin = optimizedDataOffset(response, volatileFields);
            volatileValues = decodePackedValues(new Cursor(Arrays.copyOfRange(bytes, origin, bytes.length)), volatileFields, DBType.OPTIMIZED);
        }
        ArrayList<String> result = new ArrayList<>(flat.size());
        int retainedIndex = 0, volatileIndex = 0;
        for (DBValue field : flat) result.add(Boolean.TRUE.equals(field.retained)
            ? retainedValues.get(retainedIndex++) : volatileValues.get(volatileIndex++));
        return result;
    }

    public void updatePackedVariables(S7CommPlusPacket root, S7CommPlusPacket ret, ArrayList<DBValue> flat) {
		try {
            // Timer placeholders have no independently readable layout. Decode
            // other fields only when their offsets make skipping timers safe.
            if (flat.stream().anyMatch(value -> value.packedOnly)) {
                flat = new ArrayList<>(flat);
                flat.removeIf(value -> value.packedOnly);
                if (flat.isEmpty()) return;
                if (flat.stream().anyMatch(value -> value.stdO == null || value.stdO.trim().isEmpty())) return;
            }
			if (ret == null || ret.rootObject == null || ret.rootObject.attributes.isEmpty())
                throw new IllegalArgumentException("Packed response requires a non empty response");

            ArrayList<String> decoded = decodePackedResponse(ret.rootObject.attributes.get(0).value, flat);
            long timestamp = System.currentTimeMillis();
			
			for (int i=0; i<flat.size(); i++) {
				DBValue v = flat.get(i);
				String mLid = DBValue.addressKey(v.relationId, v.lid);
				DBValue memArea = this.flatList.get(mLid);
				if (memArea != null && v.readable && decoded.get(i) != null) {
					memArea.actualValue = decoded.get(i);
					memArea.lastUpdateTime = timestamp;
					updateObservingValue(memArea);
				}
			}	
		} catch (Exception e) {
			lastException = e.toString();
			System.out.println("Exception at update packed variables");
			e.printStackTrace();
		}
	
	}

    public enum DBType { STANDARD, OPTIMIZED, REPORTED_BIG_ENDIAN }

    /** Optimized instance DBs carry a four-byte little-endian type word.
     * Verify it against the envelope's FB type RID before adjusting a zero-origin
     * offset table. Packed-only timer placeholders do not describe byte ranges.
     * Other whole-DB formats retain the existing extent-based prefix detection.
     */
    public static int optimizedDataOffset(S7CommPlusPacket.S7Value response, List<DBValue> fields) {
        fields = fields.stream().filter(field -> !Boolean.TRUE.equals(field.retained)).collect(java.util.stream.Collectors.toUnmodifiableList());
        List<S7CommPlusPacket.S7Value> parts = response instanceof MultiVarStructValue ? ((MultiVarStructValue) response).getChildren()
            : response instanceof S7CommPlusPacket.Struct ? ((S7CommPlusPacket.Struct) response).getValues() : Collections.emptyList();
        BlobValue blob = DataBlock.packedData(response);
        if (blob == null || !Boolean.TRUE.equals(DataBlock.detectOptimizedLayout(response))) return 0;
        byte[] payload = blob.getValue();
        long typeRid = -1;
        for (S7CommPlusPacket.S7Value part : parts)
            if (part.idNumber == 1 && part instanceof S7CommPlusPacket.RidValue) typeRid = ((S7CommPlusPacket.RidValue) part).getValue();
        if ((typeRid & 0xff000000L) == 0x93000000L && payload.length >= 4) {
            long typeWord = (payload[0] & 255L) | (payload[1] & 255L) << 8
                | (payload[2] & 255L) << 16 | (payload[3] & 255L) << 24;
            if (typeWord == (typeRid & 0x0fffffffL)) {
                long first = Long.MAX_VALUE;
                boolean valid = true;
                for (DBValue field : fields) {
                    if (field.packedOnly) continue;
                    if (field.type == null || field.reportedOffset == null || field.reportedOffset.isEmpty()) { valid = false; break; }
                    long bits = Long.parseLong(field.reportedOffset);
                    int size = field.type == DBValue.DBValueType.BOOL ? 1 : field.storageSizeInBytes();
                    if (bits < 0 || size <= 0 || bits / 8 > (long)payload.length - 4 - size) { valid = false; break; }
                    first = Math.min(first, bits);
                }
                if (valid && first == 0) return 4;
            }
        }
        return optimizedDataOffset(payload, fields);
    }

    /** Some CPU offset tables are relative to the data following an 8-byte prefix.
     * Older tables already account for the prefix. Only adjust a zero-origin,
     * complete fixed-width layout, including up to three bytes of trailing
     * alignment padding, whose extent identifies the extra bytes.
     */
    public static int optimizedDataOffset(byte[] payload, List<DBValue> fields) {
        long first = Long.MAX_VALUE, end = 0;
        for (DBValue field : fields) {
            if (field.packedOnly || field.type == null || field.type == DBValue.DBValueType.STRING
                    || field.reportedOffset == null || field.reportedOffset.isEmpty()) return 0;
            int size = field.type == DBValue.DBValueType.BOOL ? 1 : field.storageSizeInBytes();
            if (size == 0) return 0;
            long bits = Long.parseLong(field.reportedOffset);
            if (bits < 0) return 0;
            first = Math.min(first, bits / 8);
            end = Math.max(end, bits / 8 + size);
        }
        long alignedEnd = (end + 3) / 4 * 4;
        return first == 0 && (end == (long)payload.length - 8 || alignedEnd == (long)payload.length - 8) ? 8 : 0;
    }

    /** Existing callers retain standard decoding until they explicitly select a layout. */
    public static ArrayList<String> decodePackedValues(Cursor in, List<DBValue> flat) {
        return decodePackedValues(in, flat, DBType.STANDARD);
    }

    /**
     * STANDARD: big-endian fields at StdO offsets, falling back to declaration
     * order with two-byte BOOL blocks when offsets are absent.
     * OPTIMIZED: little-endian numeric fields at reported offsets; strings retain
     * byte order. flattenChildren resolves nested offsets to the payload origin.
     * REPORTED_BIG_ENDIAN: direct typed-structure format 2 uses reported offsets
     * relative to the selected structure, big-endian numbers, and no DB prefix.
     */
    public static ArrayList<String> decodePackedValues(Cursor in, List<DBValue> flat, DBType dbType) {
        if (in == null || flat == null) throw new IllegalArgumentException("Cursor and fields are required");
        if (dbType == null) throw new IllegalArgumentException("DBType is required");
        if (dbType == DBType.OPTIMIZED) return decodeOffsetValues(in, flat, true, true);
        if (dbType == DBType.REPORTED_BIG_ENDIAN) return decodeOffsetValues(in, flat, true, false);
        boolean hasStandardOffsets = !flat.isEmpty();
        for (DBValue field : flat) {
            if (field == null || field.type == null) throw new IllegalArgumentException("Missing packed field type");
            if (field.type != DBValue.DBValueType.UNKNOWN && (field.stdO == null || field.stdO.trim().isEmpty()))
                hasStandardOffsets = false;
        }
        return hasStandardOffsets ? decodeOffsetValues(in, flat, false, false) : decodeSequentialValues(in, flat);
    }

    private static ArrayList<String> decodeSequentialValues(Cursor in, List<DBValue> flat) {
        ArrayList<String> values = new ArrayList<>();
        int boolCount = 0;
        DBValue previousBool = null;
        for (DBValue field : flat) {
            if (field == null || field.type == null) throw new IllegalArgumentException("Missing packed field type");
            if (field.type == DBValue.DBValueType.BOOL) {
                // Flattening removes containers, but the parent LID path still
                // separates independently padded BOOL runs in nested layouts.
                if (boolCount > 0 && !samePackedParent(previousBool, field)) {
                    in.readBytes(((boolCount + 15) / 16) * 2);
                    boolCount = 0;
                }
                int bits = in.peekU8N(boolCount / 8);
                values.add(Boolean.toString((bits & (1 << (boolCount % 8))) != 0));
                boolCount++;
                previousBool = field;
                continue;
            }
            if (boolCount > 0) {
                in.readBytes(((boolCount + 15) / 16) * 2);
                boolCount = 0;
            }
            
            switch (field.type) {
                case DTL:
                    values.add(DtlValue.format(in.readBytes(12), false)); break;
                case BYTE: case USINT:
                    values.add(Integer.toString(in.readU8())); break;
                case CHAR:
                    values.add(Character.toString((char) in.readU8())); break;
                case WORD: case UINT:
                    values.add(Integer.toString(in.readU16())); break;
                case INT:
                    values.add(Short.toString((short) in.readU16())); break;
                case DWORD: case UDINT: case RID:
                    values.add(Long.toString(in.readU32())); break;
                case DINT: case TIME:
                    values.add(Integer.toString((int) in.readU32())); break;
                case REAL:
                    values.add(Float.toString(Float.intBitsToFloat((int) in.readU32()))); break;
                case LREAL:
                    long doubleBits = (in.readU32() << 32) | in.readU32();
                    values.add(Double.toString(Double.longBitsToDouble(doubleBits))); break;
                case ULINT: case TIMESTAMP:
                    values.add(new BigInteger(1, in.readBytes(8)).toString()); break;
                case LINT: case TIMESPAN:
                    values.add(new BigInteger(in.readBytes(8)).toString()); break;
                case UNKNOWN:
                    values.add(null); break;
                case STRING: {
                    int maximumLength = in.peekU8();
                    int currentLength = in.peekU8N(1);
                    if (maximumLength > 254 || currentLength > maximumLength
                            || (field.stringMaxLength != null && maximumLength != field.stringMaxLength)) {
                        throw new IllegalArgumentException("Invalid STRING header for " + field.name);
                    }
                    byte[] bytes = in.readBytes(maximumLength + 2);
                    StringBuilder text = new StringBuilder(currentLength);
                    for (int i = 2; i < currentLength + 2; i++) {
                        int character = bytes[i] & 0xff;
                        if (character != 0) text.append((char) character);
                    }
                    values.add(text.toString());
                    break;
                }
                default:
                    throw new IllegalArgumentException("Unsupported packed type " + field.type + " for " + field.name);
            }
        }
        if (boolCount > 0) in.readBytes(((boolCount + 15) / 16) * 2);
        return values;
    }

    private static boolean samePackedParent(DBValue a, DBValue b) {
        // Without symbolic paths, retain the original contiguous-run behavior.
        if (a.lid == null || a.lid.length == 0 || b.lid == null || b.lid.length == 0) return true;
        if (a.relationId != b.relationId || a.lid.length != b.lid.length) return false;
        for (int i = 0; i < a.lid.length - 1; i++) {
            if (a.lid[i] != b.lid[i]) return false;
        }
        return true;
    }

    private static ArrayList<String> decodeOffsetValues(Cursor in, List<DBValue> flat, boolean reported, boolean littleEndian) {
        ArrayList<String> values = new ArrayList<>();
        int consumed = 0;
        for (DBValue field : flat) {
            if (field == null || field.type == null) throw new IllegalArgumentException("Missing packed field type");
            if (field.type == DBValue.DBValueType.UNKNOWN) {
                values.add(null);
                continue;
            }
            String offsetText = reported ? field.reportedOffset : field.stdO;
            String offsetName = reported ? "reportedOffset" : "StdO";
            if (offsetText == null || offsetText.trim().isEmpty())
                throw new IllegalArgumentException("Missing " + offsetName + " for " + field.name);
            long bitOffset;
            try { bitOffset = Long.parseLong(offsetText.trim()); }
            catch (NumberFormatException e) { throw new IllegalArgumentException("Invalid " + offsetName + " for " + field.name, e); }
            int size = field.type == DBValue.DBValueType.BOOL ? 1
                    : field.type == DBValue.DBValueType.STRING ? 2 : field.storageSizeInBytes();
            if (size == 0) throw new IllegalArgumentException("Unsupported packed type " + field.type + " for " + field.name);
            if (bitOffset < 0 || bitOffset / 8 > (long) in.remaining() - size)
                throw new IllegalArgumentException("Reported field exceeds payload: " + field.name);
            int offset = (int) (bitOffset / 8);
            if (field.type == DBValue.DBValueType.STRING) {
                size = in.peekU8N(offset) + 2;
                if (offset > in.remaining() - size)
                    throw new IllegalArgumentException("Reported STRING exceeds payload: " + field.name);
            }
            if (field.type == DBValue.DBValueType.BOOL) {
                values.add(Boolean.toString((in.peekU8N(offset) & (1 << (int) (bitOffset % 8))) != 0));
            } else {
                if (bitOffset % 8 != 0) throw new IllegalArgumentException("Non-byte-aligned scalar: " + field.name);
                // Only optimized numeric fields need byte reversal.
                byte[] fieldBytes = new byte[size];
                for (int i = 0; i < size; i++) {
                    int index = littleEndian && field.type != DBValue.DBValueType.STRING
                        && field.type != DBValue.DBValueType.DTL ? size - 1 - i : i;
                    fieldBytes[index] = (byte) in.peekU8N(offset + i);
                }
                values.add(field.type == DBValue.DBValueType.DTL ? DtlValue.format(fieldBytes, littleEndian)
                    : decodeSequentialValues(new Cursor(fieldBytes), Collections.singletonList(field)).get(0));
            }
            consumed = Math.max(consumed, offset + size);
        }
        in.readBytes(consumed);
        return values;
    }

	public DBValue getFromFlatList(DBValue peekItem) {
		return this.flatList.get(peekItem.memAddress);
	}

}
