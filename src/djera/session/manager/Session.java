package djera.session.manager;

import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.Serializable;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

import com.fasterxml.jackson.annotation.JsonIgnore;

import djera.analyzer.PLCS7PlusConn;
import djera.analyzer.models.ActualValue;
import djera.analyzer.models.AnalyzerUpdateValueRequest;
import djera.analyzer.models.DBValue;
import djera.analyzer.models.DataBlock;
import djera.analyzer.models.S7CommPlusPacket;
import djera.analyzer.models.S7CommPlusPacket.Attribute;
import djera.analyzer.models.S7CommPlusPacket.BlobValue;
import djera.analyzer.models.S7CommPlusPacket.Cursor;
import djera.analyzer.models.S7CommPlusPacket.ItemAddress;
import djera.analyzer.models.S7CommPlusPacket.MultiVarStructValue;
import djera.control.serialization.RealtimeSerializable;

public class Session extends RealtimeSerializable implements Serializable, djera.control.serialization.WebStatusSnapshotProvider {

	/**
	 * 
	 */
	private static final long serialVersionUID = 9000639191613605052L;
	private static final long TIMEOUT_THRESHOLD = 1000;
	private static final int MULTI_VAR_BLOB_INDEX = 4;
	public String name = "";
	public String ip = "";
	public short refreshTime = 5;
	public volatile boolean running;
	public volatile boolean connected;
	public volatile String connectionState = PLCS7PlusConn.ConnectionState.NO_CONNECTION.name();
	public volatile int lastError;
	public volatile ArrayList<DataBlock> dbList = new ArrayList<DataBlock>();
    public volatile String schemaHash = SessionSchemaHash.calculate(dbList);
	public volatile ArrayList<DBValue> observingList = new ArrayList<>();
	public ConcurrentMap<String, ActualValue> actualValues = new ConcurrentHashMap<>();
	public volatile RecordingSession recordingSession = new RecordingSession();
	private transient volatile HashMap<String, DBValue> flatList = new HashMap<>();
	public volatile String observingHash = SessionSchemaHash.calculateObserving(observingList);
	public transient volatile S7CommPlusPacket rootObject;
    public transient volatile DBValue peekItem;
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
		rootObject = null;
		flatList = new HashMap<>();
		if (dbList == null) dbList = new ArrayList<>();
		if (observingList == null) observingList = new ArrayList<>();
		for (DataBlock block : dbList) indexRestoredValues(block.values);
		actualValues = new ConcurrentHashMap<>();
		recordingSession.stop();
	}

    private void indexRestoredValues(ArrayList<DBValue> values) {
        if (values == null) return;
        for (DBValue value : values) {
            if (value.readable && value.memAddress != null && !value.memAddress.isEmpty()) {
                flatList.put(value.memAddress, value);
            }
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
		}
	}
	
	public synchronized void updateObservingValue(DBValue value) {
		ActualValue existing = this.findObservingValue(value);
		long now = new Date().getTime();
		if (existing != null) {
			existing.value = value.actualValue;
			existing.lastUpdateTime = now;
		} else {
			ActualValue v = new ActualValue(value);
			actualValues.put(value.memAddress, v);
		}
	}

	private ActualValue findObservingValue(DBValue target) {
		try {
			ActualValue v = actualValues.get(target.memAddress);
			return v;
		} catch (Exception e) {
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
            schemaHash = hash;
        }
    }

	@Override
	public Object createWebStatusSnapshot() {
		java.util.Map<String, Object> captured = new java.util.LinkedHashMap<>();
		// Capture metadata and published list references only; copy trees outside the lock.
		synchronized (this) {
			captured.put("name", name);
			captured.put("ip", ip);
			captured.put("refreshTime", refreshTime);
			captured.put("running", running);
			captured.put("connected", connected);
			captured.put("connectionState", connectionState);
			captured.put("lastError", lastError);
			captured.put("dbList", dbList);
            captured.put("schemaHash", schemaHash);
			captured.put("observingList", observingList);
			captured.put("observingHash", observingHash);
			captured.put("recordingSession", recordingSession);
		}
		// Both lists are built before publication and replaced, never edited in place.
		return djera.control.serialization.WebStatusSnapshots.snapshot(captured);
	}

	public void updateHashMap(HashMap<String, DBValue> flatList) {
		this.flatList = flatList;
	}

	public void updateActualValues(S7CommPlusPacket rootObject, S7CommPlusPacket values, RecordingSession recording) {
		ItemAddress[] addresses = recording.getCurrentVarReadObject();
		for (int i=0; i<addresses.length; i++) {
			ItemAddress item = addresses[i]; 
			if (values.rootObject.attributes.size() > i && item.lids.length > 0) {
				String mLid = DBValue.addressKey(item.accessArea, item.lids);
				Attribute a = values.rootObject.attributes.get(i);
				String value = a.getString();
				DBValue memArea = this.flatList.get(mLid);
				if (memArea != null) {
					memArea.actualValue = value;
					memArea.lastUpdateTime = new Date().getTime();
					updateObservingValue(memArea);
				}
			}
		}
	}

	public void updatePackedVariables(S7CommPlusPacket root, S7CommPlusPacket ret, ArrayList<DBValue> flat) {
		try {
			if (ret == null || ret.rootObject == null || ret.rootObject.attributes.isEmpty())
                throw new IllegalArgumentException("Packed response requires a non empty response");
			
			BlobValue b = null;
			
			if (ret.rootObject.attributes.get(0).value instanceof BlobValue) {
				// inner parts of DB
				b = (BlobValue) ret.rootObject.attributes.get(0).value;
			}
			
			if (ret.rootObject.attributes.get(0).value instanceof MultiVarStructValue) {
				// entire DB
				MultiVarStructValue s = (MultiVarStructValue) ret.rootObject.attributes.get(0).value;
				b = (BlobValue) s.getLargestBlob();
			}
			
			if (b == null)  throw new IllegalArgumentException("Packed response - no data provided");
            
			ArrayList<String> decoded = decodePackedValues(new Cursor(b.getValue()), flat);
            long timestamp = System.currentTimeMillis();
			
			for (int i=0; i<flat.size(); i++) {
				DBValue v = flat.get(i);
				String mLid = DBValue.addressKey(v.relationId, v.lid);
				DBValue memArea = this.flatList.get(mLid);
				if (memArea != null) {
					memArea.actualValue = decoded.get(i);
					memArea.lastUpdateTime = timestamp;
					updateObservingValue(memArea);
				}
			}	
		} catch (Exception e) {
			System.out.println("Exception at update packed variables");
			e.printStackTrace();
		}
	
	}

    /** Big-endian fields; packed BOOL runs end at a four-byte payload boundary. */
    public static ArrayList<String> decodePackedValues(Cursor in, java.util.List<DBValue> flat) {
        if (in == null || flat == null) throw new IllegalArgumentException("Cursor and fields are required");
        ArrayList<String> values = new ArrayList<>();
        int boolCount = 0;
        int payloadStart = in.position();
        for (DBValue field : flat) {
            if (field == null || field.type == null) throw new IllegalArgumentException("Missing packed field type");
            if (field.type == DBValue.DBValueType.BOOL) {
                int bits = in.peekU8N(boolCount / 8);
                values.add(Boolean.toString((bits & (1 << (boolCount % 8))) != 0));
                boolCount++;
                continue;
            }
            if (boolCount > 0) {
                finishPackedBools(in, boolCount, payloadStart);
                boolCount = 0;
            }
            
            switch (field.type) {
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
                case ULINT: case TIMESTAMP:
                    values.add(new BigInteger(1, in.readBytes(8)).toString()); break;
                case TIMESPAN:
                    values.add(new BigInteger(in.readBytes(8)).toString()); break;
                default:
                    throw new IllegalArgumentException("Unsupported packed type " + field.type + " for " + field.name);
            }
        }
        if (boolCount > 0) finishPackedBools(in, boolCount, payloadStart);
        return values;
    }

    private static void finishPackedBools(Cursor in, int count, int payloadStart) {
        int bytes = (count + 7) / 8;
        int endOffset = in.position() - payloadStart + bytes;
        int padding = (4 - endOffset % 4) % 4;
        in.readBytes(bytes + padding);
    }
}
