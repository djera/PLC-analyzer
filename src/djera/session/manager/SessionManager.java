package djera.session.manager;

import djera.analyzer.models.Device;
import djera.analyzer.models.HardwareConfiguration;
import djera.analyzer.models.IecTimerInspection;

import com.fasterxml.jackson.databind.node.MissingNode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

import java.io.Serializable;
import java.sql.SQLException;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.fasterxml.jackson.databind.JsonNode;

import djera.analyzer.PLCS7PlusConn;
import djera.analyzer.PLCS7PlusConn.Action;
import djera.analyzer.PLCS7PlusConn.ConnectionState;
import djera.analyzer.models.ActualValue;
import djera.analyzer.models.AnalyzerFrontendRequest;
import djera.analyzer.models.AnalyzerUpdateValueRequest;
import djera.analyzer.models.DBValue;
import djera.analyzer.models.DataBlock;
import djera.analyzer.models.PeekItemRequest;
import djera.analyzer.models.S7AddressList;
import djera.analyzer.models.S7CommPlusPacket;
import djera.analyzer.helpers.ProgramNodeParser;
import djera.analyzer.helpers.ProgramRawDump;
import djera.analyzer.models.ProgramNode;
import djera.control.Line;
import djera.control.models.WSMAnnotation;
import djera.control.serialization.RealtimeSerializable;
import djera.control.serialization.WebStatusUpdater;

public class SessionManager extends RealtimeSerializable implements Serializable, WebStatusUpdater {

	/**
	 * 
	 */
	private static final long serialVersionUID = -2898238524390582016L;
	private static final long ACTUAL_VALUE_MAX_AGE_MILLIS = 2_000L;
	public static final long IQMAREA = 100;
	public static int DEFAULT_IBA_THREAD_TICK = 1;
	public transient Line line;
	public long tick = 0;
	/** Identifies this manager instance, including before any PLC sessions exist. */
	public final String instanceUUID = UUID.randomUUID().toString();

	/** XOR the UUID digest and session hashes, then fold into a signed 32-bit integer. */
	public synchronized int getCurrentSchema() {
		return calculateCurrentSchema(snapshotSchemaHashes().values());
	}

	private Map<String, String> snapshotSchemaHashes() {
		Map<String, String> hashes = new TreeMap<>();
		for (Map.Entry<String, Session> entry : sessions.entrySet()) {
			hashes.put(entry.getKey(), entry.getValue().schemaHash);
		}
		return hashes;
	}

	/** Capture the same hash values for both the aggregate and per-session state. */
	public synchronized Map<String, Object> getCurrentState() {
		Map<String, String> hashes = snapshotSchemaHashes();
		Map<String, Object> state = new LinkedHashMap<>();
		state.put("sessionManagerhash", calculateCurrentSchema(hashes.values()));
    Map<String, Object> sessionStates = new TreeMap<>();
    Map<String, Object> observing = new TreeMap<>();
    for (Map.Entry<String, Session> entry : sessions.entrySet()) {
        Session session = entry.getValue();
        Map<String, Object> sessionState = new LinkedHashMap<>();
        sessionState.put("sessionHash", hashes.get(entry.getKey()));
        sessionState.put("connectionState", session.connectionState);
        sessionState.put("connected", session.connected);
        sessionState.put("secure", session.isSecure());
        sessionState.put("lastException", session.lastException);
        sessionState.put("packedInspection", session.lastPackedInspection);
        sessionState.put("hasDeviceData", session.hasDeviceData());
        sessionStates.put(entry.getKey(), sessionState);
        Map<String, Object> recordingState = new LinkedHashMap<>();
        RecordingSession recording = session.recordingSession;
        synchronized (recording) {
            recordingState.put("recordingId", recording.recordingId.toString());
            recordingState.put("recording", recording.recording);
            recordingState.put("startedAt", recording.startedAtNs / 1_000_000L);
        }
        recordingState.put("observingHash", session.observingHash);
        observing.put(entry.getKey(), recordingState);
    }
		state.put("sessions", sessionStates);
		state.put("observing", observing);
		return state;
	}

	private int calculateCurrentSchema(Collection<String> hashes) {
		try {
			byte[] combined = MessageDigest.getInstance("SHA-256").digest(instanceUUID.getBytes(StandardCharsets.UTF_8));
			for (String hash : hashes) {
				if (hash == null || hash.length() != combined.length * 2) {
					throw new IllegalStateException("Invalid session schema hash");
				}
				for (int i = 0; i < combined.length; i++) {
					combined[i] ^= (byte) Integer.parseInt(hash.substring(i * 2, i * 2 + 2), 16);
				}
			}
			int result = 0;
			for (int i = 0; i < combined.length; i++) {
				result ^= (combined[i] & 255) << (24 - (i % 4) * 8);
			}
			return result;
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException("SHA-256 unavailable", e);
		}
	}
	@WSMAnnotation
	public HashMap<String, Session> sessions = new HashMap<>();
	
	public SessionManager(Line line) {
		this.line = line;
	}
	
	public void updateSessions(boolean firstConnect) {
		for (Session session : snapshotSessions()) {
			try {
				session.refresh(firstConnect);
			} catch (IllegalArgumentException e) {
				session.lastException = e.toString();
				throw e;
			}
		}
	}

	@Override
	public Object readWebStatusField(Field field) throws IllegalAccessException {
		if (field.getName().equals("sessions")) {
			synchronized (this) { return new HashMap<String, Session>(sessions); }
		}
		return WebStatusUpdater.super.readWebStatusField(field);
	}

	public synchronized Session openSession(String name, String ip, short refreshTime) {
        return openSession(name, ip, refreshTime, false);
    }

    public synchronized Session openSession(String name, String ip, short refreshTime, boolean readDeviceData) {
		Session previous = sessions.remove(ip);
        if (previous != null) {
            retainRecording(previous);
            previous.recordingSession.stop();
            previous.close();
        }

		Session replacement = new Session(name, ip, refreshTime);
        replacement.readDeviceData = readDeviceData;
		sessions.put(ip, replacement);
		replacement.start();
		return replacement;
	}

	public synchronized Session startSession(String ip) {
		Session session = requireSession(ip);
		session.start();
		return session;
	}

	public synchronized void closeSession(String ip) {
		Session session = sessions.get(ip);
		if (session != null) session.close();
	}

    public synchronized void toggleRecording(String ip) {
        RecordingSession recording = requireSession(ip).recordingSession;
        if (line != null && line.recordingWriter != null) line.recordingWriter.track(ip, recording);
        synchronized (recording) {
            if (recording.recording) recording.stop();
            else recording.start();
        }
    }

    public void deleteSession(String ip) {
        if (line == null || line.sessionStore == null) {
            removeSession(ip);
            return;
        }
        try {
            line.sessionStore.deleteSession(ip);
        } catch (SQLException e) {
            throw new IllegalStateException("Cannot delete stored session " + ip + ": " + e.getMessage(), e);
        }
    }

	public synchronized void removeSession(String ip) {
        Session session = sessions.remove(ip);
        if (session != null) {
            retainRecording(session);
            session.recordingSession.stop();
            session.close();
        }
	}

    private void retainRecording(Session session) {
        if (line != null && line.recordingWriter != null) line.recordingWriter.track(session.ip, session.recordingSession);
    }

    public List<Map<String, Object>> getSignalList(UUID recordingId) throws SQLException {
        if (line == null || line.recordingWriter == null)
            throw new SQLException("Recording storage is not configured");
        return line.recordingWriter.getSignalList(recordingId);
    }

    public List<Map<String, Object>> getSignalMetadata(UUID recordingId) throws SQLException {
        if (line == null || line.recordingWriter == null) throw new SQLException("Recording storage is not configured");
        return line.recordingWriter.getSignalMetadata(recordingId);
    }

    public Map<String, Object> getSignalData(UUID recordingId, String address, long from, long to, int maxPoints) throws SQLException {
        if (line == null || line.recordingWriter == null) throw new SQLException("Recording storage is not configured");
        return line.recordingWriter.getSignalData(recordingId, address, from, to, maxPoints);
    }

    public List<Map<String, Object>> getRecordedSessions(String ip) {
        return line == null || line.recordingWriter == null
            ? Collections.emptyList() : line.recordingWriter.getRecordedSessions(ip);
    }

	public synchronized void closeAll() {
		for (Session session : sessions.values()) session.close();
	}

	public synchronized Session getSession(String ip) {
		return sessions.get(ip);
	}

	private Session requireSession(String ip) {
		Session session = sessions.get(ip);
		if (session == null) {
			throw new IllegalArgumentException("Unknown PLC session: " + ip);
		}
		return session;
	}

	public synchronized ArrayList<Session> snapshotSessions() {
		return new ArrayList<Session>(sessions.values());
	}

    /** Restore saved definitions without replacing a session opened during startup. */
    public synchronized void restoreSession(Session session) {
        if (session == null || session.ip == null || session.ip.trim().isEmpty()) {
            throw new IllegalArgumentException("Stored session must have an IP address");
        }
        sessions.putIfAbsent(session.ip, session);
    }

	public void cleanupActualValues() {
		long cutoffTime = System.currentTimeMillis() - ACTUAL_VALUE_MAX_AGE_MILLIS;
		for (Session session : snapshotSessions()) {
			session.removeStaleActualValues(cutoffTime);
		}
	}

	public Map<String, Map<String, ActualValue>> getActualValues() {
		Map<String, Map<String, ActualValue>> result = new LinkedHashMap<>();
		for (Session session : snapshotSessions()) {
			if (session.actualValues.size() > 0)
				result.put(session.ip, session.actualValues);
		}
		return result;
	}

    static void indexBlockRoot(DataBlock block, HashMap<String, DBValue> flatList) {
        DBValue root = new DBValue();
        root.name = block.name;
        root.type = DBValue.DBValueType.STRUCT;
        root.relationId = block.relationId;
        root.lid = new long[0];
        root.memAddress = DBValue.addressKey(block.relationId, root.lid);
        root.children = block.values;
        root.optimized = block.optimized;
        if (!block.values.isEmpty() && block.values.stream().allMatch(value -> value.packedOnly)) root.structName = "IEC_TIMER";
        block.memAddress = root.memAddress;
        flatList.put(root.memAddress, root);
    }

    public void cleanupDBList(boolean firstPass) {
        for (Session session : snapshotSessions()) {
            S7CommPlusPacket root = session.rootObject;
            if (root == null || root.addressBookList == null || !root.addressBookFinished) continue;
            if (!firstPass && root.addressBookCompiled) continue;
            try { compileDiscovery(session); }
            catch (RuntimeException failure) { session.lastException = failure.toString(); throw failure; }
        }
    }

    /** Restore already-bound programs and DB indexes without reparsing discovery or resolving calls. */
    public static void restoreCompiledDiscovery(Session session, ArrayList<ProgramNode> programs) {
        S7CommPlusPacket root = session.rootObject;
        if (root == null || !root.addressBookFinished || root.addressBookList == null)
            throw new IllegalStateException("Discovery is incomplete");
        Set<Long> expected = new HashSet<>();
        for (S7AddressList item : root.addressBookList) if (item.isProgramBlock()) expected.add(item.relationId);
        Set<Long> cached = new HashSet<>();
        for (ProgramNode program : programs) cached.add(program.relationId);
        if (cached.size() != programs.size() || !cached.equals(expected))
            throw new IllegalArgumentException("Compiled program cache does not match discovery blocks");
        HashMap<String, DBValue> flat = new HashMap<>();
        for (DataBlock block : session.dbList) {
            indexCompiledValues(block.values, flat);
            indexBlockRoot(block, flat);
            session.restorePackedInspections(block, flat);
        }
        synchronized (session) {
            session.updateProgramNodes(programs);
            session.updateHashMap(flat);
            session.markCompiledProgramsSaved(session.programNodes);
            root.addressBookCompiled = true;
        }
    }

    private static void indexCompiledValues(List<DBValue> values, Map<String, DBValue> flat) {
        for (DBValue value : values) {
            if (value.readable && value.memAddress != null && !value.memAddress.isEmpty()) flat.put(value.memAddress, value);
            if (value.definitionId != null) flat.put(value.definitionId, value);
            indexCompiledValues(value.children, flat);
        }
    }

    /** Rebuild derived data from a complete saved or freshly read discovery packet. No PLC requests. */
    public static void compileDiscovery(Session s) {
        S7CommPlusPacket root = s.rootObject;
        if (root == null || root.addressBookList == null || !root.addressBookFinished)
            throw new IllegalStateException("Discovery is incomplete for " + s.ip);
        root.addressBookCompiled = false;
        ArrayList<S7AddressList> addressBook = root.addressBookList;
        HashMap<String, DBValue> flatList = new HashMap<>();
        ArrayList<DataBlock> entireList = new ArrayList<>();
        ArrayList<ProgramNode> programNodes = new ArrayList<>();
        LinkedHashMap<Integer, Device> devices = new LinkedHashMap<>();
        try (ProgramRawDump rawDump = new ProgramRawDump(s.ip)) {
            rawDump.writeDeviceData(root.getDeviceData(), root.getRawDeviceData());
            for (S7AddressList item : addressBook) {
                Device.collect(item.getJsonValues(), devices);
                int dbNumber = item.fetchDBNum();
                long relationId = item.relationId;
                if (item.isDataBlock() || relationId < IQMAREA) {
                    ArrayList<DBValue> dbValues = parseFromJson(item.getJsonValues(), dbNumber, relationId, flatList);
                    if (!dbValues.isEmpty()) {
                        DataBlock dataBlock = new DataBlock(dbNumber, item.fetchName(), dbValues, relationId);
                        dataBlock.optimized = item.fetchOptimizedLayout();
                        entireList.add(dataBlock);
                        indexBlockRoot(dataBlock, flatList);
                        s.restorePackedInspections(dataBlock, flatList);
                    }
                }
                if (item.isProgramBlock()) {
                    ArrayList<JsonNode> jsonObjects = item.getJsonValues();
                    rawDump.writeProgram(jsonObjects, item.fetchName(), dbNumber, relationId);
                    programNodes.add(ProgramNodeParser.parse(jsonObjects, item.fetchName(), dbNumber, relationId));
                }
            }
        }
        ProgramNodeParser.resolveCalls(programNodes);
        djera.analyzer.helpers.StructuredIoMetadata.export(programNodes, flatList);
        for (ProgramNode program : programNodes) ProgramNodeParser.bindAddresses(program, flatList.values(), entireList);
        ArrayList<Device> deviceList = root.isDeviceDataRead()
            ? root.getDeviceData() == null ? new ArrayList<>() : HardwareConfiguration.devices(root.getDeviceData())
            : new ArrayList<>(devices.values());
        synchronized (s) {
            if (s.rootObject != root) return; // A newer discovery must not receive this generation's data.
            s.updateProgramNodes(programNodes);
            s.devices = deviceList;
            s.updateDbList(entireList);
            s.updateHashMap(flatList);
            root.addressBookCompiled = true;
        }
    }

	public static ArrayList<DBValue> parseFromJson(ArrayList<JsonNode> nodes, int dbNumber, long relationId, HashMap<String, DBValue> flatList) {
		ArrayList<DBValue> ret = new ArrayList<>();
		if (nodes == null) return ret;
		JsonNode match = nodes.stream().filter(node -> node != null && node.has("BlockInterface")).findFirst().orElse(null);
		if (match == null) {
			for (JsonNode node : nodes) {
				if (node == null || !node.has("IdentContainer")) continue;
				JsonNode identifiers = node.path("IdentContainer").path("Ident");
				if (identifiers.isArray()) {
					for (JsonNode ident : identifiers) ret.add(parseIdent(ident, relationId, flatList));
				} else if (identifiers.isObject()) {
					ret.add(parseIdent(identifiers, relationId, flatList));
				}
			}
			// StdO is ByteNumber * 8 + BitNumber; unknown offsets sort last.
			ret.sort(Comparator.comparingLong(value ->
					value.stdO.isEmpty() ? Long.MAX_VALUE : Long.parseLong(value.stdO)));
			return ret;
		}
		JsonNode part = match.path("BlockInterface").path("Part");
		Map<String, Map<String, String>> interfaceComments = parseInterfaceComments(nodes);
		ret = parsePartMembers(part, new HashSet<JsonNode>(), relationId, new long[0], true, flatList, null, "", interfaceComments);
		DBValue.assignOffsets(ret, dbNumber);
        if (ret.isEmpty() && IecTimerInspection.isTimerReference(part))
            ret = IecTimerInspection.members();
        else IecTimerInspection.addDisplayMembers(ret);
        applyRemanence(ret, false);
		return ret;
	}

    private static void applyRemanence(List<DBValue> values, boolean parentRetained) {
        for (DBValue value : values) {
            if (value.retained == null) value.retained = parentRetained;
            applyRemanence(value.children, value.retained);
        }
    }

    private static ArrayList<DBValue> parsePartMembers(JsonNode part, Set<JsonNode> activeParts, long relationId, long[] parentLid, boolean dbReadable, HashMap<String, DBValue> flatList, JsonNode enclosingSubParts, String parentMemberPath, Map<String, Map<String, String>> interfaceComments) {
		ArrayList<DBValue> ret = new ArrayList<>();
		// Only guard the active path: sibling members may reuse the same subpart.
		if (!part.isObject() || !activeParts.add(part)) return ret;
        JsonNode subParts = part.path("SubParts");
        // Inline structures reference the enclosing table unless they declare their own.
        String partKind = memberAttribute(part, "Kind");
        if (subParts.isMissingNode() && ("Structure".equals(partKind) || partKind.endsWith("Section"))
                && enclosingSubParts != null) subParts = enclosingSubParts;
        JsonNode payload = part.path("Payload");
        JsonNode layout = payload.path("Root");
        JsonNode members = layout.path("Member");
        if (members.isMissingNode()) {
            // Inline Structure parts wrap their fields in Member ParentId="...",
            // whereas DBSource and referenced type parts use Root.
            layout = payload.path("Member");
            members = layout.path("Member");
        }
        if (members.isMissingNode() && "Values".equals(memberAttribute(part, "Kind"))) {
            // Instance DB metadata may wrap its BlockSource in a Values part.
            JsonNode parts = part.path("SubParts").path("Part");
            if (parts.isArray()) {
                for (JsonNode child : parts) {
                    String kind = memberAttribute(child, "Kind");
                    if ("BlockSource".equals(kind) || "DBSource".equals(kind) || "Values".equals(kind))
                        ret.addAll(parsePartMembers(child, activeParts, relationId, parentLid, dbReadable, flatList, null, parentMemberPath, interfaceComments));
                }
            } else if (parts.isObject()) {
                ret.addAll(parsePartMembers(parts, activeParts, relationId, parentLid, dbReadable, flatList, null, parentMemberPath, interfaceComments));
            }
        }
		if (members.isArray()) {
			for (JsonNode member : members) ret.add(parseMember(member, subParts, activeParts, relationId, parentLid, dbReadable, flatList, parentMemberPath, interfaceComments));
		} else if (members.isObject()) {
			// The XML decoder only creates an array for repeated elements.
			ret.add(parseMember(members, subParts, activeParts, relationId, parentLid, dbReadable, flatList, parentMemberPath, interfaceComments));
		}
        applyReportedOffsets(ret, layout);
		activeParts.remove(part);
		return ret;
	}

    private static final Pattern ARRAY_TYPE = Pattern.compile("^\\s*Array\\s*\\[\\s*(-?\\d+)\\s*\\.\\.\\s*(-?\\d+)\\s*\\]\\s+of\\s+(.+?)\\s*$", Pattern.CASE_INSENSITIVE);

    private static final Pattern STRING_TYPE = Pattern.compile("^\\s*String\\s*(?:\\[\\s*(\\d+)\\s*\\])?\\s*$", Pattern.CASE_INSENSITIVE);

    private static void applyStringType(DBValue value, String declaration) {
        Matcher string = STRING_TYPE.matcher(declaration);
        if (string.matches()) {
            int capacity = string.group(1) == null ? 254 : Integer.parseInt(string.group(1));
            if (capacity > 254) throw new IllegalArgumentException("Invalid STRING capacity for " + value.name);
            value.type = DBValue.DBValueType.STRING;
            value.stringMaxLength = capacity;
        } else if (value.type == DBValue.DBValueType.STRING) {
            value.stringMaxLength = 254;
        }
    }

    private static Map<String, Map<String, String>> parseInterfaceComments(List<JsonNode> documents) {
        Map<String, Map<String, String>> result = new HashMap<>();
        for (JsonNode document : documents) {
            if (document == null) continue;
            JsonNode parts = document.path("InterfaceLineComments").path("Part");
            for (JsonNode part : parts.isArray() ? parts : Collections.singletonList(parts)) {
                if (!"Comments".equals(memberAttribute(part, "Kind"))) continue;
                JsonNode comments = part.path("Comment");
                for (JsonNode comment : comments.isArray() ? comments : Collections.singletonList(comments)) {
                    String path = memberAttribute(comment, "Path").trim();
                    if (path.isEmpty()) continue;
                    Map<String, String> translations = result.computeIfAbsent(path, key -> new LinkedHashMap<>());
                    JsonNode entries = comment.path("DictEntry");
                    for (JsonNode entry : entries.isArray() ? entries : Collections.singletonList(entries)) {
                        if (entry.isMissingNode() || entry.isNull()) continue;
                        String text = entry.isObject() ? entry.path("#text").asText("") : entry.asText("");
                        translations.put(memberAttribute(entry, "Language"), text);
                    }
                }
            }
        }
        return result;
    }

    private static void applyReportedOffsets(List<DBValue> values, JsonNode layout) {
        JsonNode offsets = layout.path("Offsets").path("o");
        for (int i = 0; i < values.size(); i++) {
            JsonNode offset = offsets.isArray() ? offsets.path(i)
                    : i == 0 ? offsets : MissingNode.getInstance();
            String reported = memberAttribute(offset, "o");
            if (!reported.isEmpty()) values.get(i).reportedOffset = reported;
        }
    }

    private static DBValue parseMember(JsonNode member, JsonNode subParts, Set<JsonNode> activeParts, long relationId, long[] parentLid, boolean dbReadable, HashMap<String, DBValue> flatList, String parentMemberPath, Map<String, Map<String, String>> interfaceComments) {
        DBValue value = new DBValue();
        value.name = memberAttribute(member, "Name");
        // Comment paths use declaration IDs, independently of the LIDs used to read values.
        String memberId = memberAttribute(member, "ID").trim();
        String memberPath = memberId.isEmpty() ? parentMemberPath
                : parentMemberPath.isEmpty() ? memberId : parentMemberPath + ":" + memberId;
        Map<String, String> comments = interfaceComments.get(memberPath);
        if (!memberId.isEmpty() && comments != null) value.comments.putAll(comments);
        String localLid = memberAttribute(member, "LID").trim();
        if (parentLid != null && !localLid.isEmpty()) {
            long id = localLid.startsWith("0x") || localLid.startsWith("0X")
                    ? Long.parseLong(localLid.substring(2), 16) : Long.parseLong(localLid);
            if (id <= 0 || id > 0xffffffffL) throw new IllegalArgumentException("Invalid member LID: " + localLid);
            value.lid = appendLid(parentLid, id);
        }
        value.rid = memberAttribute(member, "RID");
        String remanence = memberAttribute(member, "Remanence");
        if ("Retain".equalsIgnoreCase(remanence)) value.retained = true;
        else if ("NonRetain".equalsIgnoreCase(remanence)) value.retained = false;
        value.stdO = memberAttribute(member, "StdO");
        value.type = DBValue.DBValueType.fromRid(value.rid);
        if ("IEC_TIMER".equalsIgnoreCase(memberAttribute(member, "Type"))
                || (value.type == DBValue.DBValueType.STRUCT && !value.rid.isEmpty())) {
            value.type = DBValue.DBValueType.STRUCT;
            value.structName = "IEC_TIMER";
        }
        applyStringType(value, memberAttribute(member, "Type"));
        if (value.type == DBValue.DBValueType.UNKNOWN) {
            value.type = arrayElementType(memberAttribute(member, "Type"));
        }
        value.relationId = relationId;
        
        boolean hasSubPart = member.has("@SubPartIndex") || member.has("SubPartIndex");
        Matcher array = ARRAY_TYPE.matcher(memberAttribute(member, "Type"));
        boolean isArray = array.matches();
        boolean section = localLid.isEmpty() && value.rid.isEmpty()
                && ("Input".equals(value.name) || "Output".equals(value.name)
                    || "InOut".equals(value.name) || "Static".equals(value.name) || "Temp".equals(value.name)
                    || "Return".equals(value.name) || "Constant".equals(value.name));
        // These declarations do not provide ordinary instance DB storage.
        // Preserve their symbolic paths for display, but propagate ineligibility.
        if (section && ("Temp".equals(value.name) || "Return".equals(value.name) || "Constant".equals(value.name)))
            dbReadable = false;
        if (section || member.has("Member")) {
            value.type = DBValue.DBValueType.STRUCT;
            JsonNode inlineMembers = member.path("Member");
            // Sections organize declarations but do not add an address component.
            long[] childPath = section ? parentLid : (value.lid.length > 0 ? value.lid : null);
            if (inlineMembers.isArray()) {
                for (JsonNode child : inlineMembers)
                    value.children.add(parseMember(child, subParts, activeParts, relationId, childPath, dbReadable, flatList, memberPath, interfaceComments));
            } else if (inlineMembers.isObject()) {
                value.children.add(parseMember(inlineMembers, subParts, activeParts, relationId, childPath, dbReadable, flatList, memberPath, interfaceComments));
            } else if (hasSubPart) {
                JsonNode subPart = findSubPart(subParts, memberAttribute(member, "SubPartIndex"));
                if (subPart != null)
                    value.children = parsePartMembers(subPart, activeParts, relationId, childPath, dbReadable, flatList, subParts, memberPath, interfaceComments);
            }
            if (inlineMembers.isArray() || inlineMembers.isObject()) applyReportedOffsets(value.children, member);
        } else if ((hasSubPart || isArray) && value.type != DBValue.DBValueType.DTL) {
            JsonNode subPart = findSubPart(subParts, memberAttribute(member, "SubPartIndex"));
            // @RID is a member/storage type ID. The explicit subpart link gives
            // the UDT definition used by instruction references (often a different ID).
            if (subPart != null && "DataTypeSource".equals(memberAttribute(subPart, "Kind")))
                value.typeDefinitionRid = DBValue.udtDefinitionRid(memberAttribute(subPart, "BlockRID"));
            if (isArray) {
                int lower = Integer.parseInt(array.group(1));
                int upper = Integer.parseInt(array.group(2));
                long count = (long) upper - lower + 1;
                if (count <= 0 || count > Integer.MAX_VALUE) {
                    throw new IllegalArgumentException("Invalid array bounds for " + value.name);
                }
                value.type = DBValue.DBValueType.ARRAY;
                value.structName = subPart != null ? memberAttribute(subPart, "Block") : array.group(3).replace("\"", "");
                Long standardStride = partSizeBits(subPart, "StdSize", "stdSize");
                Long reportedStride = partSizeBits(subPart, "OptSize", "optSize");
                if (standardStride != null) standardStride = alignBits(standardStride, 16);
                for (long index = lower; index <= upper; index++) {
                    DBValue element = new DBValue();
                    element.name = "[" + index + "]";
                    boolean dtl = "DTL".equalsIgnoreCase(value.structName) || "DTL".equalsIgnoreCase(array.group(3));
                    element.type = dtl ? DBValue.DBValueType.DTL : hasSubPart ? DBValue.DBValueType.STRUCT : arrayElementType(array.group(3));
                    if (!hasSubPart) applyStringType(element, array.group(3));
                    element.structName = value.structName;
                    element.typeDefinitionRid = value.typeDefinitionRid;
                    element.relationId = relationId;
                    if (value.lid.length > 0) {
                        element.lid = appendLid(value.lid, index - lower);
                        if (hasSubPart) element.lid = appendLid(element.lid, 1);
                    }
                    element.missingLid = element.lid.length == 0;
                    element.readable = dbReadable && !element.missingLid;
                    if (!element.missingLid) {
                        element.memAddress = DBValue.addressKey(relationId, element.lid);
                        if (element.readable) flatList.put(element.memAddress, element);
                    }
                    // Reparse each element to avoid shared children and overwritten offsets.
                    if (subPart != null && !dtl) element.children = parsePartMembers(subPart, activeParts, relationId, element.lid.length > 0 ? element.lid : null, dbReadable, flatList, subParts, memberPath, interfaceComments);
                    if (index == lower && reportedStride != null && element.type == DBValue.DBValueType.STRUCT) {
                        long alignment = optimizedAlignmentBits(element);
                        reportedStride = alignment == 0 ? null : alignBits(reportedStride, alignment);
                    }
                    // Array elements have no individual offset declarations. Derive their
                    // relative origins from the CPU's standard and optimized element sizes.
                    long fixedBits = element.type == DBValue.DBValueType.BOOL ? 1L
                        : Math.multiplyExact((long)element.storageSizeInBytes(), 8L);
                    Long standardBits = standardStride != null ? standardStride : fixedBits > 0 ? fixedBits : null;
                    Long reportedBits = reportedStride != null ? reportedStride : fixedBits > 0 ? fixedBits : null;
                    long ordinal = index - lower;
                    if (ordinal == 0 || standardBits != null)
                        element.stdO = Long.toString(ordinal == 0 ? 0 : Math.multiplyExact(ordinal, standardBits));
                    if (ordinal == 0 || reportedBits != null)
                        element.reportedOffset = Long.toString(ordinal == 0 ? 0 : Math.multiplyExact(ordinal, reportedBits));
                    value.children.add(element);
                }
            } else {
                value.type = DBValue.DBValueType.STRUCT;
                if (subPart != null) {
                    value.structName = memberAttribute(subPart, "Block");
                    value.children = parsePartMembers(subPart, activeParts, relationId, value.lid.length > 0 ? value.lid : null, dbReadable, flatList, subParts, memberPath, interfaceComments);
                }
            }
        }
        
        value.missingLid = value.lid.length == 0;
        value.readable = dbReadable && !value.missingLid
                && value.type != DBValue.DBValueType.UNKNOWN
                && (value.type != DBValue.DBValueType.STRUCT || !value.children.isEmpty()
                    || IecTimerInspection.isTimer(value));
        if (!value.missingLid) {
            value.memAddress = DBValue.addressKey(relationId, value.lid);
            if (value.readable) flatList.put(value.memAddress, value);
        }
        
        return value;
    }

    /** Flat global tags carry explicit controller-area byte/bit addresses. */
    private static DBValue parseIdent(JsonNode ident, long relationId, HashMap<String, DBValue> flatList) {
        DBValue value = new DBValue();
        value.controllerArea = true;
        value.name = memberAttribute(ident, "Name");
        JsonNode simpleType = ident.path("SimpleType");
        String typeName = simpleType.isObject() ? simpleType.path("#text").asText("") : simpleType.asText("");
        value.type = arrayElementType(typeName);
        applyStringType(value, typeName);
        String lid = memberAttribute(ident, "LID");
        if (!lid.isEmpty()) {
            long id = lid.startsWith("0x") || lid.startsWith("0X") ? Long.parseLong(lid.substring(2), 16) : Long.parseLong(lid);
            if (id <= 0 || id > 0xffffffffL) throw new IllegalArgumentException("Invalid Ident LID: " + lid);
            value.lid = new long[] {id};
        }
        value.missingLid = value.lid.length == 0;
        JsonNode access = ident.path("Access").path("SimpleAccess");
        String range = memberAttribute(access, "Range");
        String prefix = "";
        value.relationId = relationId;
        if ("Memory".equals(range)) { prefix = "M"; value.relationId = 82; }
        else if ("Input".equals(range)) { prefix = "I"; value.relationId = 80; }
        else if ("Output".equals(range)) { prefix = "Q"; value.relationId = 81; }
        String byteText = memberAttribute(access, "ByteNumber");
        String width = memberAttribute(access, "Width");
        if (!prefix.isEmpty() && !byteText.isEmpty()) {
            long byteNumber = Long.parseLong(byteText);
            String bitText = memberAttribute(access, "BitNumber");
            int bitNumber = bitText.isEmpty() ? 0 : Integer.parseInt(bitText);
            if (byteNumber < 0 || bitNumber < 0 || bitNumber > 7) throw new IllegalArgumentException("Invalid Ident offset");
            value.stdO = Long.toString(Math.addExact(Math.multiplyExact(byteNumber, 8), bitNumber));
            String size = "Bit".equals(width) ? "" : "Byte".equals(width) ? "B"
                    : "Word".equals(width) ? "W" : "DWord".equals(width) ? "D" : null;
            if (size != null) {
                value.offset = byteNumber + "." + bitNumber;
                value.readable = !value.missingLid;
            }
        }
        if (!value.missingLid) {
            value.memAddress = DBValue.addressKey(value.relationId, value.lid);
            if (value.readable && flatList != null) flatList.put(value.memAddress, value);
        }
        return value;
    }

    private static long[] appendLid(long[] parent, long id) {
        long[] path = Arrays.copyOf(parent, parent.length + 1);
        path[parent.length] = id;
        return path;
    }

    private static Long partSizeBits(JsonNode part, String attribute, String offsetAttribute) {
        if (part == null) return null;
        String size = memberAttribute(part, attribute);
        if (size.isEmpty()) {
            JsonNode payload = part.path("Payload");
            JsonNode layout = payload.has("Root") ? payload.path("Root") : payload.path("Member");
            size = memberAttribute(layout.path("Offsets"), offsetAttribute);
        }
        if (size.isEmpty()) return null;
        long bits = size.startsWith("0x") || size.startsWith("0X") ? Long.parseLong(size.substring(2), 16) : Long.parseLong(size);
        if (bits < 0) throw new IllegalArgumentException("Negative array element size");
        return bits == 0 ? null : bits;
    }

    private static long alignBits(long bits, long alignment) {
        return Math.multiplyExact(Math.floorDiv(Math.addExact(bits, alignment - 1), alignment), alignment);
    }

    private static long optimizedAlignmentBits(DBValue value) {
        switch (value.type) {
            case STRUCT: case ARRAY:
                long alignment = 0;
                for (DBValue child : value.children) {
                    long childAlignment = optimizedAlignmentBits(child);
                    if (childAlignment == 0) return 0;
                    alignment = Math.max(alignment, childAlignment);
                }
                return alignment;
            case DTL: return 32; // UINT year, byte fields, UDINT nanoseconds.
            case BOOL: case STRING: return 8;
            default: return Math.multiplyExact((long)value.type.getSizeInBytes(), 8L);
        }
    }

    private static DBValue.DBValueType arrayElementType(String name) {
        if ("HW_SUBMODULE".equalsIgnoreCase(name.trim())) return DBValue.DBValueType.WORD;
        try {
            return DBValue.DBValueType.valueOf(name.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ignored) {
            return DBValue.DBValueType.UNKNOWN;
        }
    }
	private static JsonNode findSubPart(JsonNode subParts, String index) {
		// Accept an index-keyed object as well as XML SubPart elements with @Index.
		if (index.isEmpty()) return null;
		if (subParts.isObject() && subParts.has(index)) return subParts.get(index);
		JsonNode parts = subParts.has("Part") ? subParts.path("Part")
				: subParts.has("SubPart") ? subParts.path("SubPart") : subParts;
		if (parts.isObject() && index.equals(memberAttribute(parts, "Index"))) return parts;
		if (parts.isObject() && parts.has("Payload") && !parts.has("@Index") && !parts.has("Index") && "0".equals(index)) return parts;
		for (JsonNode part : parts) {
			if (part.isObject() && index.equals(memberAttribute(part, "Index"))) return part;
		}
		// Some JSON producers represent SubParts as a positional array.
		if (parts.isArray()) {
			boolean indexed = false;
			for (JsonNode part : parts) indexed |= part.has("@Index") || part.has("Index");
			if (!indexed) {
				try { return parts.get(Integer.parseInt(index)); }
				catch (NumberFormatException ignored) { return null; }
			}
		}
		return null;
	}

	private static String memberAttribute(JsonNode member, String name) {
		JsonNode attribute = member.get("@" + name);
		if (attribute == null) attribute = member.path(name);
		return attribute.asText("");
	}

	public void readAdressBook(AnalyzerFrontendRequest ifr) {
		this.openSession(ifr.ip, ifr.ip, (short) DEFAULT_IBA_THREAD_TICK, ifr.readDeviceData);
	}

//    public synchronized void handleTraceSignals(TraceSignalsRequest request) {
//        if (request == null || request.ip == null || request.ip.trim().isEmpty() || request.memAddresses == null)
//            throw new IllegalArgumentException("traceSignals requires data.ip and data.memAddresses");
//        requireSession(request.ip.trim()).enqueueTraceSignals(request.memAddresses);
//    }

    public synchronized void handlePeekItem(PeekItemRequest request) {
        if (request == null) throw new IllegalArgumentException("peek-item requires data");
        request.validate();
        requireSession(request.ip).peekItem = request.DBValue;
    }
	

	public void refreshSession(AnalyzerFrontendRequest ifr) {
		Session s = this.sessions.get(ifr.ip);
		if (s == null) return;
		if (s.connection == null || !s.isRunning()) {
			s.start();
			return;
		}
		s.connection.connectionState = ConnectionState.NO_CONNECTION;
		s.connection.actionState = Action.READ_ADDRESS_BOOK;
		s.connection.rootObject = null;
	}

	public void uploadObservingValues(String ip, ArrayList<DBValue> values) {
		Session s = this.sessions.get(ip);
		if (s != null) {
			s.updateObservingValues(values);
		}
	}

	public void handleIbaUpdateValue(AnalyzerUpdateValueRequest request) {
		Session s = this.sessions.get(request.ip);
		if (s != null) {
			s.updateSetValues(request);
		}
	}
}
