package djera.analyzer;

import djera.analyzer.models.IecTimerInspection;

import java.util.ArrayDeque;
import java.util.Locale;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketAddress;
import java.net.SocketTimeoutException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedList;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import djera.analyzer.Telegram.Type;
import djera.analyzer.models.DBValue;
import djera.analyzer.models.HardwareConfiguration;
import djera.analyzer.models.Device;
import djera.analyzer.models.S7AddressList;
import djera.analyzer.models.S7CommPlusPacket;
import djera.analyzer.models.S7CommPlusRequests;
import djera.analyzer.models.SetMultiVariablesData;
import djera.analyzer.models.S7AddressList.ReadState;
import djera.analyzer.models.S7CommPlusPacket.GetVariableSubstreamedRequest;
import djera.analyzer.models.S7CommPlusPacket.ItemAddress;
import djera.analyzer.models.S7CommPlusRequests.GetMultiVariablesRequest;
import djera.analyzer.models.S7CommPlusRequests.SetMultiVariablesRequest;
import djera.session.manager.Session;

public class PLCS7PlusConn implements Runnable {
    public static final int MAX_OBSERVATION_BATCH_SIZE = 65;
    /** Minimum idle period after an acquisition response, before dispatching the next request. */
    public static final int POLL_IDLE_TIME_MS = 3;
    private int observationBatchIndex;
	private final Session owner;
    private ItemAddress[] activeObservationRead;
    private final ArrayDeque<ItemAddress[]> rejectedObservationProbes = new ArrayDeque<>();

    private ItemAddress[] nextObservationRead() {
        ItemAddress[] current = owner.recordingSession.getCurrentVarReadObject();
        while (!rejectedObservationProbes.isEmpty()) {
            ArrayList<ItemAddress> selected = new ArrayList<>();
            for (ItemAddress candidate : rejectedObservationProbes.removeFirst())
                for (ItemAddress observed : current)
                    if (candidate.accessArea == observed.accessArea && candidate.accessSubArea == observed.accessSubArea
                            && Arrays.equals(candidate.lids, observed.lids)) { selected.add(candidate); break; }
            if (!selected.isEmpty()) return selected.toArray(new ItemAddress[0]);
        }
        if (current.length == 0) {
            observationBatchIndex = 0;
            return current;
        }
        // Balance the batches so each cycle reads the entire selection without a tiny final batch.
        int batchCount = 1 + (current.length - 1) / MAX_OBSERVATION_BATCH_SIZE;
        if (observationBatchIndex >= batchCount) observationBatchIndex = 0;
        int size = current.length / batchCount, extra = current.length % batchCount;
        int start = observationBatchIndex * size + Math.min(observationBatchIndex, extra);
        int count = size + (observationBatchIndex < extra ? 1 : 0);
        observationBatchIndex = (observationBatchIndex + 1) % batchCount;
        return Arrays.copyOfRange(current, start, start + count);
    }

    private void rejectObservationRead() {
        ItemAddress[] rejected = activeObservationRead;
        activeObservationRead = null;
        if (rejected == null || rejected.length == 0) return;
        if (rejected.length == 1) {
            if (owner.removeRejectedObservation(rejected[0]))
                logger.warn("PLC {} removed rejected variable {} from observation", PLCIp,
                    DBValue.addressKey(rejected[0].accessArea, rejected[0].lids));
        } else {
            int middle = rejected.length / 2;
            rejectedObservationProbes.addFirst(Arrays.copyOfRange(rejected, middle, rejected.length));
            rejectedObservationProbes.addFirst(Arrays.copyOfRange(rejected, 0, middle));
        }
    }


	final Logger logger = LoggerFactory.getLogger(PLCS7PlusConn.class);
	
	public enum Action {
		READ_ADDRESS_BOOK,
		DATA_ACQUISITION
	}
	
	public enum ConnectionState {
	   NO_CONNECTION,
	   TCP_CONNECTION,
	   INITIAL_COTP_SENT,
	   COTP_ESTABLISHED,
	   INIT_SSL_SENT,
	   TLS_HANDSHAKE,
	   V1_START,
	   V1_ESTABLISHED,
	   V2_START,
	   V2_ESTABLISHED,
	   V3_GETVARSUBSTREAMED_START,
	   V3_GETVARSUBSTREAMED_ESTABLISHED,
       V3_READ_DEVICEDATA,
       V3_READ_DEVICEDATA_SENT,
	   V3_ROOT_EXPLORE_START, 
	   AS_ROOT_ESTABLISHED, 
	   ADDRESS_BOOK_SUBSCRIPTION_START, 
	   V3_FETCH_ADDRESS_BOOK,
	   V3_DB_3_INIT,
	   V3_GET_MULTIVARIABLE_PEEK_SENT,
       V3_GET_MULTIVARIABLE_SIGNAL_SENT,
	   V3_GET_MULTIVARIABLE_SENT,
	   V3_GET_MULTIVARIABLE_RECEIVED,
	   V3_SET_MULTIVARIABLE_SENT,
	   V3_SET_MULTIVARIABLE_RECEIVED,
	   DELETE_OBJECT,
	   WAIT_FOR_COMMAND 
	}
	
	// COTP
    private static final byte COTP_SRC_REF    		= 0x01;
    private static final byte COTP_DST_REF 			= 0x00;
    private static final String COTP_SRC_REF_STR    = "\0\0";
    private static final String COTP_DST_REF_STR 	= "SIMATIC-ROOT-ES";
    
    // S7P Header pos
    private static final int HEADER_POS 		    = 8;
    private static final int DUMMY_DIGEST_LENGTH	= 0x20;
    private static final long DEVICE_DATA_READ_TIMEOUT_NANOS = 120000000000L; // 120s
    
    // Error Codes
    public static final int errTCPConnectionFailed = 0x0001;
    public static final int errTCPDataSend         = 0x0002;
    private static final int TLS_REQUIRED_ERROR = 0x3a;
    
    // Substream IDs
    private static final long CPU_PROXY_ID = 0x31;
    private static final long CPU_PROXY_ID_ARRAY = 2256;
	private static final long ASROOT_RID = 0x01;  
    private static final long ASROOT_RID_ARRAY = 2459;
    
	public String PLCName;
	public String PLCIp;
	
	public volatile ConnectionState connectionState = ConnectionState.NO_CONNECTION;
    /** Full reassembled/decrypted 0x02 response; kept out of normal API exports. */
    public volatile S7CommPlusPacket deviceData;
    public volatile byte[] rawDeviceData;
    private boolean deviceDataRead;
    private int deviceDataSequence;
    private long deviceDataDeadline;
	public volatile Action actionState = Action.READ_ADDRESS_BOOK;
	public volatile boolean connected = false;
	public volatile boolean secure = false;
    public volatile int lastError = 0;
    public short readDelay = 5;
    
    private int sequenceNumber = 0;
    private int waitingOnResponses = 0;
	private Socket tcpSocket;
	private DataInputStream inStream;
	private DataOutputStream outStream;
	private static final int RECEIVE_BUFFER_BYTES = 64 * 1024;
    private static final int MAX_RECEIVE_BUFFER_BYTES = 16 * 1024 * 1024;
    private ByteBuffer byteBuffer = ByteBuffer.allocate(RECEIVE_BUFFER_BYTES);

    /** Write-mode buffer: preserve incomplete frames, release large completed discovery buffers. */
    private void resizeReceiveBuffer() throws IOException {
        if (byteBuffer.position() == 0 && byteBuffer.capacity() > RECEIVE_BUFFER_BYTES) {
            byteBuffer = ByteBuffer.allocate(RECEIVE_BUFFER_BYTES);
        } else if (!byteBuffer.hasRemaining()) {
            if (byteBuffer.capacity() >= MAX_RECEIVE_BUFFER_BYTES)
                throw new IOException("PLC response exceeds 16 MiB receive buffer");
            ByteBuffer larger = ByteBuffer.allocate(Math.min(MAX_RECEIVE_BUFFER_BYTES, byteBuffer.capacity() * 2));
            byteBuffer.flip(); larger.put(byteBuffer); byteBuffer = larger;
        }
    }
	private S7TlsTransport tlsTransport;
	private final ArrayDeque<byte[]> tlsResponses = new ArrayDeque<>();
	private final String communicationMode;
	private boolean tlsRequested;
	private long secureHandshakeDeadline;
	private int cotpPayloadLimit = 1021;
	
	// server challenge - root data
	private AuthorizationData authData = null;
	public volatile S7CommPlusPacket rootObject = null;
	
	private boolean encryptionEstablished;
	private volatile boolean running = true;
	public SetMultiVariablesData currentVarSetObject;
	
	public PLCS7PlusConn(Session owner, String name, String ip, short refreshTime) {
		this.owner = Objects.requireNonNull(owner, "owner");
		PLCName = name;
		PLCIp = ip;
		this.readDelay = refreshTime;
		this.communicationMode = System.getProperty("plcanalyzer.communication." + ip,
		        System.getProperty("plcanalyzer.communication", "auto")).toLowerCase(Locale.ROOT);
		if (!Arrays.asList("auto", "tls", "legacy").contains(communicationMode)) {
			throw new IllegalArgumentException("PLC communication mode must be auto, tls or legacy");
		}
		this.tlsRequested = "tls".equals(communicationMode);
		this.rootObject = this.owner != null ? this.owner.rootObject : null;
        if (rootObject != null) {
            deviceData = rootObject.getDeviceData();
            rawDeviceData = rootObject.getRawDeviceData();
            deviceDataRead = rootObject.isDeviceDataRead();
        }
	}
	
    private int TCPConnect() {
		if (!running) return errTCPConnectionFailed;
        // A replacement transport starts a new S7 session, never reuses its keys/counters.
        authData = null;
        tlsTransport = null;
        secure = false;
        tlsResponses.clear();
        cotpPayloadLimit = 1021;
        encryptionEstablished = false;
        sequenceNumber = 0;
        waitingOnResponses = 0;
        byteBuffer = ByteBuffer.allocate(RECEIVE_BUFFER_BYTES);
        SocketAddress sockaddr = new InetSocketAddress(PLCIp, 102);
        this.lastError=0;
        try {                       
	        	Socket socket = new Socket();
	        	this.tcpSocket = socket;
	        	socket.connect(sockaddr,5000);
	        	if (!running) {
	        		socket.close();
	        		return errTCPConnectionFailed;
	        	}
            socket.setTcpNoDelay(true);
            socket.setSoTimeout(10); // Poll with read(), so a remote FIN is observable.
            this.inStream = new DataInputStream(socket.getInputStream());
            this.outStream = new DataOutputStream(socket.getOutputStream());       
            this.connected = true;
            this.connectionState = ConnectionState.TCP_CONNECTION;
        } catch (IOException e) {
            if (running) owner.lastException = e.toString();
            closeTransport();
        	this.lastError = errTCPConnectionFailed;
        }       
        return this.lastError;
    }
    
    private void sendPacket(byte[] buffer) {
        this.lastError = 0;
        try {
			if (!running || this.outStream == null) return;
            if (tlsTransport != null) tlsTransport.sendPacket(buffer);
            else sendRawPacket(buffer);
        } catch (IOException ex) {
            if (running) owner.lastException = ex.toString();
            this.lastError = errTCPDataSend; 
            closeTransport();
        }
    }

    private void sendRawPacket(byte[] buffer) throws IOException {
        DataOutputStream output = outStream;
        if (!running || output == null) throw new IOException("PLC transport is closed");
        output.write(buffer);
        output.flush();
    }

	public void close() {
		running = false;
		closeTransport();
	}

	private synchronized void closeTransport() {
		connected = false;
		secure = false;
		connectionState = ConnectionState.NO_CONNECTION;
		actionState = Action.READ_ADDRESS_BOOK;

		if (tcpSocket != null) {
			try {
				tcpSocket.close();
			} catch (IOException ignored) {
			}
		}

		tcpSocket = null;
		inStream = null;
		outStream = null;
        currentVarSetObject = null; // Never replay a write whose delivery is uncertain.
        activeObservationRead = null;
        rejectedObservationProbes.clear();
        observationBatchIndex = 0;
	}
 
    
    public static byte[] cleanupStitchedPackets(byte[] stitched) {
        if (stitched == null) {
            throw new IllegalArgumentException("Stitched data cannot be null");
        }

        ByteArrayOutputStream cleaned = new ByteArrayOutputStream();
        int packetStart = 0;
        int expectedVersion = -1;

        while (packetStart < stitched.length) {
            requireRange(stitched, packetStart, 4, "TPKT header");

            // TPKT: 03 00 <packet length:u16>
            if (u8(stitched, packetStart) != 0x03 || u8(stitched, packetStart + 1) != 0x00) {
                throw new IllegalArgumentException(
                    "Invalid TPKT header at offset " + packetStart
                );
            }

            int tpktLength = u16(stitched, packetStart + 2);

            if (tpktLength < 8) {
                throw new IllegalArgumentException(
                    "Invalid TPKT length " + tpktLength
                        + " at offset " + packetStart
                );
            }

            int packetEnd = packetStart + tpktLength;

            if (packetEnd > stitched.length) {
                throw new IllegalArgumentException(
                    "Incomplete TPKT packet at offset " + packetStart + " " + tpktLength + " " + stitched.length
                );
            }

            boolean lastPacket = packetEnd == stitched.length;

            /*
             * COTP:
             *
             * byte 0: LI — number of bytes following the LI byte
             * common data header: 02 F0 80
             */
            int cotpStart = packetStart + 4;
            requireRangeWithinPacket(
                stitched, cotpStart, 1, packetEnd, "COTP header"
            );

            int cotpLength = 1 + u8(stitched, cotpStart);
            int s7Start = cotpStart + cotpLength;

            requireRangeWithinPacket(
                stitched, s7Start, 4, packetEnd, "S7CommPlus header"
            );

            // S7CommPlus header: 72 <version> <declared length:u16>
            int protocolId = u8(stitched, s7Start);
            int version = u8(stitched, s7Start + 1);

            if (protocolId != 0x72) {
                throw new IllegalArgumentException(
                    "Invalid S7CommPlus protocol ID at offset " + s7Start
                );
            }

            if (version < 1 || version > 3) {
                throw new IllegalArgumentException(
                    "Unsupported S7CommPlus version " + version
                );
            }

            if (expectedVersion == -1) {
                expectedVersion = version;
            } else if (version != expectedVersion) {
                throw new IllegalArgumentException(
                    "S7CommPlus version changed between fragments"
                );
            }

            int payloadStart = s7Start + 4;
            int payloadEnd = packetEnd;

            /*
             * V3 integrity section:
             *
             * <digest length:u8> <digest bytes> <actual payload>
             */
            if (version == 3) {
                if (payloadStart >= payloadEnd) {
                    throw new IllegalArgumentException(
                        "V3 fragment is missing its integrity length"
                    );
                }

                int digestLength = u8(stitched, payloadStart);
                payloadStart++;

                if (digestLength > payloadEnd - payloadStart) {
                    throw new IllegalArgumentException(
                        "V3 digest exceeds fragment boundary at offset "
                            + packetStart
                    );
                }

                payloadStart += digestLength;
            }
            
            /*
             * Only the final fragment has the trailer:
             *
             * 72 <matching version> 00 00
             */
            if (lastPacket) {
                if (payloadEnd - payloadStart < 4) {
                    throw new IllegalArgumentException(
                        "Final fragment is missing the S7CommPlus trailer"
                    );
                }

                int trailerStart = payloadEnd - 4;

                if (u8(stitched, trailerStart) != 0x72
                        || u8(stitched, trailerStart + 1) != version
                        || u8(stitched, trailerStart + 2) != 0x00
                        || u8(stitched, trailerStart + 3) != 0x00) {
                    throw new IllegalArgumentException(
                        "Invalid final S7CommPlus trailer"
                    );
                }

                payloadEnd = trailerStart;
            }

            cleaned.write(
                stitched,
                payloadStart,
                payloadEnd - payloadStart
            );

            packetStart = packetEnd;
        }
        
        byte[] entireTelegram = cleaned.toByteArray();
        return appendDummyTrailer(entireTelegram, expectedVersion);
    }
    

	private static byte[] appendDummyTrailer(byte[] entireTelegram, int version) {
		byte[] dummyDigest = {};
		if (version == 3) {
			dummyDigest = new byte[DUMMY_DIGEST_LENGTH+1];
			dummyDigest[0] = DUMMY_DIGEST_LENGTH;	
		}
		byte[] s7T = {0x72, (byte) version, 0, 0};
		int totalS7Length = dummyDigest.length + entireTelegram.length;
		byte[] s7H = {0x72, (byte) version,  (byte) ((totalS7Length >>> 8) & 0xFF), (byte) (totalS7Length & 0xFF)};
		byte[] s7C = merge(s7H, dummyDigest, entireTelegram, s7T);
		int c = s7C.length + 3;
		byte[] cotp = {0x03, 0x00, (byte) ((c  >>> 8) & 0xFF), (byte) (c  & 0xFF), 0x02, (byte) 0xf0, (byte) 0x80};
		return merge(cotp, s7C);
	}

	private static void requireRangeWithinPacket(byte[] data, int offset, int length, int packetEnd, String description) {
	    requireRange(data, offset, length, description);
	    if (offset > packetEnd - length) {
	        throw new IllegalArgumentException(description + " exceeds its TPKT packet boundary");
	    }
	}
    
    private static void requireRange(byte[] data, int offset, int length, String description) {

        if (offset < 0 || length < 0 || offset > data.length - length) {
            throw new IllegalArgumentException("Incomplete " + description + " at offset " + offset);
        }
    }
    
    public static byte[] merge(byte[]... arrays) {
        int totalLength = 0;

        for (byte[] array : arrays) {
            if (array != null) {
                totalLength += array.length;
            }
        }

        byte[] result = new byte[totalLength];
        int offset = 0;

        for (byte[] array : arrays) {
            if (array != null) {
                System.arraycopy(array, 0, result, offset, array.length);
                offset += array.length;
            }
        }

        return result;
    }

    private static int u8(byte[] data, int offset) {
        return data[offset] & 0xFF;
    }

    private static int u16(byte[] data, int offset) {
        return (u8(data, offset) << 8) | u8(data, offset + 1);
    }

    private static void requireAvailable(byte[] data, int offset, int length, String field) {

        if (offset < 0 || length < 0 || offset + length > data.length) {
            throw new IllegalArgumentException("Incomplete " + field + " at offset " + offset);
        }
    }

    private static void requireAvailableWithinPacket(byte[] data, int offset, int length, int packetEnd, String field) {
        requireAvailable(data, offset, length, field);
        if (offset + length > packetEnd) {
            throw new IllegalArgumentException(field + " extends beyond its TPKT packet");
        }
    }
    
    private static boolean matches(ByteBuffer buffer, int position, byte[] sequence) {

        if (position + sequence.length > buffer.limit()) {
            return false;
        }

        for (int i = 0; i < sequence.length; i++) {

            if (buffer.get(position + i) != sequence[i]) {
            	System.out.println(buffer.get(position + i) + " BUFF");
                return false;
            }
        }

        return true;
    }
    
    public static Telegram tryReadTelegram(ByteBuffer buffer, int bytesRead) {
        while (buffer.hasRemaining()) {
            int start = buffer.position();
            // A TCP read may end halfway through the two-byte TPKT signature.
            if (buffer.remaining() < 2) return null;

            /*
             * TYPE 1
             *
             * 03 00 LL LL .....
             *
             * First 2 bytes = header
             * Next 2 bytes  = telegram length
             */
            if (matches(buffer, start, Telegram.COTP_HEADER)) {
				Telegram telegram = tryReadLengthTelegram(buffer, start, Telegram.Type.COTP, bytesRead);

                if (telegram != null) {
                    return telegram;
                }

                // Correct header, but telegram is incomplete.
                // Wait for more network data.
                buffer.position(start);
                return null;
            }

            /*
             * Unknown byte.
             *
             * Skip it and keep searching for a valid telegram header.
             */
            buffer.position(start + 1);
        }

        return null;
    }
    
    private static Telegram tryReadLengthTelegram(ByteBuffer buffer, int start, Telegram.Type type, int bytesRead) {
    	switch (type) {
    		case COTP:
			    // 2 header bytes + 2 length bytes
		        final int HEADER_SIZE = 4;
		        
		        if (buffer.limit() - start < HEADER_SIZE) {
		            return null;
		        }
		        
		        int length = ((buffer.get(start + 2) & 0xFF) << 8) | (buffer.get(start + 3) & 0xFF);
	    	        
    	        // Sanity check - VERY important with network protocols
    	        if (length < HEADER_SIZE || length > 100000) {
    	            throw new IllegalStateException("Invalid telegram length: " + length);
    	        }
	
		        Type s7PlusType = getS7PlusType(buffer, start);
		        
		        if (s7PlusType != null) {

		        	int telegramEnd = findS7PlusTrailerEnd(buffer, start, s7PlusType);
		        	if (telegramEnd < 0) {
		        		return null;
		        	}
	
		        	byte[] telegram = new byte[telegramEnd - start];
		        	buffer.position(start);
		        	buffer.get(telegram);
		        	return new Telegram(s7PlusType, cleanupStitchedPackets(telegram));
		        }
	
		        if (buffer.limit() - start < length) {
		            // Part of telegram hasn't arrived yet
		            return null;
		        }
		        
		        byte[] telegram = new byte[length];
		        buffer.position(start);
		        buffer.get(telegram);
		        
		        return new Telegram(getTelegramType(telegram), telegram);
	        default:
	        	break;
    	}
    	return null;
    }

	private static Type getS7PlusType(ByteBuffer buffer, int start) {
		if (buffer.limit() - start <= HEADER_POS) return null;
		int protocolId = buffer.get(start + HEADER_POS - 1) & 0xff;
		int version = buffer.get(start + HEADER_POS) & 0xff;
		if (protocolId != 0x72) return null;
		return version == 1 ? Type.S7PLUS_V1 : version == 2 ? Type.S7PLUS_V2 : version == 3 ? Type.S7PLUS_V3 : null;
	}

    private static int findS7PlusTrailerEnd(ByteBuffer buffer, int start, Type type) {
        int expectedVersion = type == Type.S7PLUS_V1 ? 1 : type == Type.S7PLUS_V2 ? 2 : 3;
        int packetStart = start;
        while (buffer.limit() - packetStart >= 4) {
            if ((buffer.get(packetStart) & 0xff) != 3 || buffer.get(packetStart + 1) != 0)
                throw new IllegalArgumentException("Invalid TPKT header at offset " + packetStart);
            int length = ((buffer.get(packetStart + 2) & 0xff) << 8) | (buffer.get(packetStart + 3) & 0xff);
            if (length < 8) throw new IllegalArgumentException("Invalid TPKT length " + length);
            if (buffer.limit() - packetStart < length) return -1;
            int end = packetStart + length;
            // Trailer-like bytes inside DB data cannot terminate a transport packet.
            if ((buffer.get(end - 4) & 0xff) == 0x72 && (buffer.get(end - 3) & 0xff) == expectedVersion
                    && buffer.get(end - 2) == 0 && buffer.get(end - 1) == 0) return end;
            packetStart = end;
        }
        return -1;
    }
    
	private static Type getTelegramType(byte[] telegram) {
		if (telegram.length > HEADER_POS) {
			byte[] offsetHeader = { telegram[HEADER_POS-1], telegram[HEADER_POS] };
			if (Arrays.equals(offsetHeader, Telegram.S7PLUS_V1_HEADER)) return Type.S7PLUS_V1;
			else if (Arrays.equals(offsetHeader, Telegram.S7PLUS_V2_HEADER)) return Type.S7PLUS_V2;
			else if (Arrays.equals(offsetHeader, Telegram.S7PLUS_V3_HEADER)) return Type.S7PLUS_V3;
			else return Type.COTP;
		}
		return Type.MALFORMED;
	}

	@Override
	public void run() {
		byte[] receiveBytes = new byte[8192];

		try {
		while(running && !Thread.currentThread().isInterrupted()) {
			if (!this.connected) {
				int error = TCPConnect();
				if (error > 0) {
					System.out.println("PLC.java - error - " + PLCName);
					try { Thread.sleep(1000); }
                    catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                    continue;
				}
			} else {
				this.connected = true;
			}
			
			switch(this.actionState) {
				case READ_ADDRESS_BOOK:
					switch(this.connectionState) {
						case NO_CONNECTION:
							this.sequenceNumber = 0;
							if (this.authData != null) {
								this.authData.readIntegritySequence = 0;
								this.authData.writeIntegritySequence = 0;
								this.encryptionEstablished = false;
							}
							this.closeTransport();
						case TCP_CONNECTION:
							// send initial COTP packet
							byte[] out = Cotp.connectionRequest(COTP_DST_REF, COTP_SRC_REF, 1024, COTP_SRC_REF_STR.getBytes(StandardCharsets.UTF_8), COTP_DST_REF_STR.getBytes(StandardCharsets.UTF_8));
							this.sendPacket(out);
							this.connectionState = ConnectionState.INITIAL_COTP_SENT;
						case INITIAL_COTP_SENT:
							break;
						case COTP_ESTABLISHED: 
							if (tlsRequested) {
								secureHandshakeDeadline = System.nanoTime() + 15000000000L;
								this.sendPacket(S7CommPlusRequests.initSsl(this.sequenceNumber).encodeTcpPayload());
								if (connected) this.connectionState = ConnectionState.INIT_SSL_SENT;
							} else {
								this.sendPacket(S7CommPlusRequests.v1CommInit(this.sequenceNumber).encodeTcpPayload());
								if (connected) this.connectionState = ConnectionState.V1_START;
							}
							break;
						case TLS_HANDSHAKE:
							if (tlsTransport != null && tlsTransport.isReady()) {
                                secure = true;
								this.sendPacket(S7CommPlusRequests.v1CommInit(this.sequenceNumber).encodeTcpPayload());
								if (connected) this.connectionState = ConnectionState.V1_START;
							}
							break;
						case V1_ESTABLISHED:
							byte[] outV2 = (authData.tls ? S7CommPlusRequests.tlsSessionSetup(this.authData, this.sequenceNumber)
							        : S7CommPlusRequests.v2SetMultiVariable(this.authData, this.sequenceNumber)).encodeTcpPayload();
							this.sendPacket(outV2);
							this.connectionState = ConnectionState.V2_START;
							break;
						case V2_ESTABLISHED:
							if (authData.tls) {
								this.connectionState = ConnectionState.V3_GETVARSUBSTREAMED_ESTABLISHED;
								break;
							}
							byte[] outGetVarSubStreamed = S7CommPlusRequests.v3GetVariableSubstreamed(this.authData, this.sequenceNumber, new GetVariableSubstreamedRequest(this.authData.primaryObject, new long[] {1842}, S7CommPlusRequests.getDefaultObject(), 0)).encodeTcpPayload();
							this.authData.readIntegritySequence++;
							this.sendPacket(outGetVarSubStreamed);
							this.connectionState = ConnectionState.V3_GETVARSUBSTREAMED_START;
							break;
						case V3_GETVARSUBSTREAMED_ESTABLISHED:
                            if (this.owner.readDeviceData && !deviceDataRead) {
                                this.connectionState = ConnectionState.V3_READ_DEVICEDATA;
                                break;
                            }
							if (this.rootObject == null) {
								byte[] explore = S7CommPlusRequests.v3ExploreASRoot(this.authData, this.sequenceNumber).encodeTcpPayload();
								this.authData.readIntegritySequence++;
								this.sendPacket(explore);
								this.connectionState = ConnectionState.V3_ROOT_EXPLORE_START;
							} else this.connectionState = ConnectionState.AS_ROOT_ESTABLISHED;
							break;
                        case V3_READ_DEVICEDATA:
                            this.deviceDataSequence = this.sequenceNumber;
                            this.deviceDataDeadline = System.nanoTime() + DEVICE_DATA_READ_TIMEOUT_NANOS;
                            this.connectionState = ConnectionState.V3_READ_DEVICEDATA_SENT;
                            this.sendPacket(S7CommPlusRequests.v3ExploreDevices(this.authData,
                                0x02L, this.sequenceNumber, true).encodeTcpPayload());
                            this.authData.readIntegritySequence++;
                            this.sequenceNumber++;
                            break;
						case AS_ROOT_ESTABLISHED:
							// SEND CPUPROXY, ASROOT_RID SUBSCRIPTION - needs to be done better later
							this.sendPacket(
									S7CommPlusRequests.v3GetVariableSubstreamed(
									this.authData, this.sequenceNumber++, new GetVariableSubstreamedRequest(CPU_PROXY_ID, new long[] {CPU_PROXY_ID_ARRAY}, S7CommPlusRequests.getDefaultObject(), this.authData.readIntegritySequence++)
							).encodeTcpPayload());
							this.sendPacket(
									S7CommPlusRequests.v3GetVariableSubstreamed(
									this.authData, this.sequenceNumber, new GetVariableSubstreamedRequest(ASROOT_RID, new long[] {ASROOT_RID_ARRAY}, S7CommPlusRequests.getDefaultObject(), this.authData.readIntegritySequence++)
							).encodeTcpPayload());
							this.connectionState = ConnectionState.ADDRESS_BOOK_SUBSCRIPTION_START;
							break;
						case V3_FETCH_ADDRESS_BOOK:
							S7AddressList next = this.rootObject != null ? this.rootObject.getNextToRead() : null;
							if (next != null) {
								this.sendPacket(S7CommPlusRequests.v3ExploreDB(this.authData, next.relationId, this.sequenceNumber).encodeTcpPayload());		
								this.sequenceNumber++;
								this.authData.readIntegritySequence++;
								next.readState = ReadState.SENT;
							} else {
								boolean addressBookFinished = this.rootObject != null ? this.rootObject.allRead() : true;
								if (addressBookFinished) {
									this.rootObject.addressBookFinished = true;
									this.connectionState = ConnectionState.WAIT_FOR_COMMAND;
									this.actionState = Action.DATA_ACQUISITION;
								}
							}
							break;
					
						default:
							break;
					}
					break;
				case DATA_ACQUISITION:
					switch(this.connectionState) {
						case V3_GET_MULTIVARIABLE_SENT:
						case V3_SET_MULTIVARIABLE_SENT:
						case DELETE_OBJECT:
							break;
						case V3_GET_MULTIVARIABLE_RECEIVED:
						case V3_SET_MULTIVARIABLE_RECEIVED:
							this.connectionState = ConnectionState.WAIT_FOR_COMMAND;
                            // Fall through after the idle period below; no additional socket read.
						case WAIT_FOR_COMMAND:
                            ArrayList<DBValue> signalValues = this.owner.beginSignalRead();
                            if (signalValues != null) {
                                try {
                                    ItemAddress[] addresses = this.getItemAddressArr(signalValues, true);
                                    if (addresses.length == 0) throw new IllegalArgumentException("Signal has no readable address");
                                    GetMultiVariablesRequest read = new S7CommPlusRequests.GetMultiVariablesRequest(0, addresses,
                                        S7CommPlusRequests.getDefaultObject(), this.authData.readIntegritySequence);
                                    this.sendPacket(S7CommPlusRequests.v3GetMultiVariables(this.authData, this.sequenceNumber, read).encodeTcpPayload());
                                    this.connectionState = ConnectionState.V3_GET_MULTIVARIABLE_SIGNAL_SENT;
                                    this.authData.readIntegritySequence++;
                                    this.sequenceNumber++;
                                } catch (Exception e) { this.owner.finishSignalRead(null, e); }
                                break;
                            }
                            this.owner.prepareTracePeek();
							if (this.currentVarSetObject != null) {
								SetMultiVariablesRequest getRequestObject = this.currentVarSetObject.getRequestObject(S7CommPlusRequests.getDefaultObject(), this.authData.writeIntegritySequence);
								S7CommPlusPacket packet =  S7CommPlusRequests.v3SetMultiVariables(this.authData, this.sequenceNumber, getRequestObject);
								this.sendPacket(packet.encodeTcpPayload());
								this.connectionState = ConnectionState.V3_GET_MULTIVARIABLE_SENT;
								this.authData.writeIntegritySequence++;
								this.sequenceNumber++;
							} else if (this.owner.peekItem != null) { 
								DBValue value = this.owner.getFromFlatList(this.owner.peekItem);
								if (value != null) {
									this.owner.peekItem = value;
                                    this.owner.activePeekItem = value;
									ArrayList<DBValue> items = new ArrayList<>(Collections.singletonList(value));
									ItemAddress[] addresses = this.getItemAddressArr(items, true);
									if (addresses.length == 0) break;
									GetMultiVariablesRequest readVariables = new S7CommPlusRequests.GetMultiVariablesRequest(0, addresses, S7CommPlusRequests.getDefaultObject(), this.authData.readIntegritySequence);					
									this.sendPacket(S7CommPlusRequests.v3GetMultiVariables(this.authData, this.sequenceNumber, readVariables).encodeTcpPayload());
									this.connectionState = ConnectionState.V3_GET_MULTIVARIABLE_PEEK_SENT;
									this.authData.readIntegritySequence++;
								} else {
									this.owner.peekItem = null; // error
								}
							} else {
								ItemAddress[] readAddresses = nextObservationRead();
                                activeObservationRead = readAddresses;
								if (readAddresses.length == 0) break;
								GetMultiVariablesRequest readVariables = new S7CommPlusRequests.GetMultiVariablesRequest(0, readAddresses, S7CommPlusRequests.getDefaultObject(), this.authData.readIntegritySequence);					
								this.sendPacket(S7CommPlusRequests.v3GetMultiVariables(this.authData, this.sequenceNumber, readVariables).encodeTcpPayload());
								this.connectionState = ConnectionState.V3_GET_MULTIVARIABLE_SENT;
								this.authData.readIntegritySequence++;
							}

							break;
						default:
							break;
					}
				default:
					break;
			}
			
			if (!connected) {
                this.owner.failSignalReads("PLC disconnected");
                connectionState = ConnectionState.NO_CONNECTION;
                actionState = Action.READ_ADDRESS_BOOK;
                continue;
            }
			
			try {
                if (connectionState == ConnectionState.V3_READ_DEVICEDATA_SENT
                        && System.nanoTime() > deviceDataDeadline) {
                    deviceDataRead = true;
                    throw new IOException("Hardware configuration Explore timed out");
                }
				if ((connectionState == ConnectionState.INIT_SSL_SENT || connectionState == ConnectionState.TLS_HANDSHAKE)
				        && System.nanoTime() > secureHandshakeDeadline) throw new IOException("PLC secure handshake timed out");
				if (tlsTransport != null) tlsTransport.checkTimeout();
				int bytesRead = 0;
                resizeReceiveBuffer();
                DataInputStream input = this.inStream;
                if (input != null && this.byteBuffer.hasRemaining()) {
                    try {
                        bytesRead = input.read(receiveBytes, 0, Math.min(receiveBytes.length, this.byteBuffer.remaining()));
                        
                    } catch (SocketTimeoutException idle) {
                        // No bytes yet; an idle connection is still healthy.
                    }
                    if (bytesRead == -1) {
                        closeTransport();
                        continue;
                    }
                    if (bytesRead > 0) {
                        if (tlsTransport != null) tlsTransport.receive(receiveBytes, bytesRead);
                        else this.byteBuffer.put(receiveBytes, 0, bytesRead);
                    }
                }
				
				this.byteBuffer.flip();
				Telegram telegram = connectionState == ConnectionState.INIT_SSL_SENT
				        ? readInitSslTelegram(this.byteBuffer) : tryReadTelegram(this.byteBuffer, bytesRead);
				if (telegram != null) {
					this.processTelegram(telegram);
				}
				this.byteBuffer.compact();
                resizeReceiveBuffer();
                while (connected && !tlsResponses.isEmpty()) {
                    byte[] response = tlsResponses.removeFirst();
                    processTelegram(new Telegram(getTelegramType(response), response));
                }
			} catch (IOException | IllegalArgumentException | IllegalStateException e) {
				if (running) {
					owner.lastException = e.toString();
					e.printStackTrace();
				}
				closeTransport();
			}
			
			try {
                boolean readyForNextRequest = actionState == Action.DATA_ACQUISITION
                    && (connectionState == ConnectionState.V3_GET_MULTIVARIABLE_RECEIVED
                        || connectionState == ConnectionState.V3_SET_MULTIVARIABLE_RECEIVED
                        || connectionState == ConnectionState.WAIT_FOR_COMMAND);
                Thread.sleep(readyForNextRequest ? POLL_IDLE_TIME_MS : this.readDelay);
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
				break;
			}
		}
		} catch (RuntimeException | Error e) {
			if (running) owner.lastException = e.toString();
			throw e;
		} finally {
			closeTransport();
		}
	}

    private static Telegram readInitSslTelegram(ByteBuffer buffer) throws IOException {
        if (buffer.remaining() < 4) return null;
        int start = buffer.position();
        if (buffer.get(start) != 3 || buffer.get(start + 1) != 0) throw new IOException("Invalid InitSSL TPKT header");
        int length = ((buffer.get(start + 2) & 255) << 8) | (buffer.get(start + 3) & 255);
        if (length < 22) throw new IOException("Invalid InitSSL response length");
        if (buffer.remaining() < length) return null;
        byte[] response = new byte[length];
        buffer.get(response);
        return new Telegram(getTelegramType(response), response);
    }

	private void processTelegram(Telegram telegram) throws IOException {
        if (telegram.data.length >= 11 && (telegram.data[5] & 0xf0) == 0xf0
                && (telegram.data[7] & 255) == 0x72 && (telegram.data[8] & 255) == 0xfe) {
            handleSystemEvent(telegram.data);
            return;
        }
        if (captureDeviceData(telegram.data)) return;
        if (connectionState == ConnectionState.INIT_SSL_SENT) {
            if (telegram.data.length < 22 || u16(telegram.data, 14) != 0x05b3
                    || u16(telegram.data, 18) != sequenceNumber) throw new IOException("Unexpected InitSSL response");
            long code = S7CommPlusPacket.responseReturnCode(telegram.data);
            if (code != 0) throw new IOException(String.format("InitSSL rejected: 0x%08X", code & 0xffffffffL));
            sequenceNumber++;
            tlsTransport = new S7TlsTransport(PLCIp, cotpPayloadLimit, this::sendRawPacket, tlsResponses::addLast);
            connectionState = ConnectionState.TLS_HANDSHAKE;
            tlsTransport.start();
            return;
        }
        if (connectionState == ConnectionState.V1_START) {
            long code = S7CommPlusPacket.responseReturnCode(telegram.data);
            byte[] returnCodeBytes = S7CommPlusPacket.responseReturnCodeBytes(telegram.data);
            boolean tlsRequired = returnCodeBytes.length >= 3
                    && (returnCodeBytes[2] & 0x7f) == TLS_REQUIRED_ERROR;
            if (tlsRequired && tlsTransport == null && "auto".equals(communicationMode)) {
                tlsRequested = true;
                logger.info("PLC {} requires TLS; reconnecting securely", PLCIp);
                closeTransport();
                return;
            }
            if (tlsRequired || code < 0 || (code & 0xffff0000L) == 0xfff50000L) throw new IOException(String.format("CreateObject rejected: 0x%016X", code));
            if (tlsTransport != null) {
                S7CommPlusPacket created = S7CommPlusPacket.parseTcpPayload(telegram.data, e -> owner.lastException = e.toString(), true);
                logConnectionInformation(created, telegram.data);
                authData = new AuthorizationData(created, true);
                connectionState = ConnectionState.V1_ESTABLISHED;
                sequenceNumber++;
                return;
            }
        }
        if (tlsTransport != null && connectionState == ConnectionState.V2_START) {
            long code = S7CommPlusPacket.responseReturnCode(telegram.data);
            if (code != 0) throw new IOException(String.format("TLS session setup rejected: 0x%08X", code & 0xffffffffL));
            encryptionEstablished = true;
            authData.readIntegritySequence = 0;
            authData.writeIntegritySequence = 0;
            connectionState = ConnectionState.V2_ESTABLISHED;
            logger.info("PLC {} TLS session established", PLCIp);
            sequenceNumber++;
            return;
        }
        if (tlsTransport != null) {
            long code = S7CommPlusPacket.responseReturnCode(telegram.data);
            boolean variableRead = connectionState == ConnectionState.V3_GET_MULTIVARIABLE_PEEK_SENT
                || connectionState == ConnectionState.V3_GET_MULTIVARIABLE_SIGNAL_SENT
                || connectionState == ConnectionState.V3_GET_MULTIVARIABLE_SENT && currentVarSetObject == null;
            if (code != 0 && !variableRead) throw new IOException(String.format("PLC secure request rejected: 0x%08X", code & 0xffffffffL));
            processV3(S7CommPlusPacket.parseTcpPayload(telegram.data, e -> owner.lastException = e.toString(), true));
            if (u16(telegram.data, 18) == (sequenceNumber & 0xffff)) sequenceNumber = (sequenceNumber + 1) & 0xffff;
            return;
        }
		switch (telegram.getType()) {
			case COTP:
                if (telegram.data.length < 11 || (telegram.data[5] & 0xf0) != 0xd0) {
                    StringBuilder header = new StringBuilder();
                    for (int i = 0; i < Math.min(telegram.data.length, 24); i++)
                        header.append(String.format("%02X ", telegram.data[i] & 255));
                    throw new IOException("Unexpected PLC transport packet in " + connectionState
                        + " (COTP type=" + (telegram.data.length > 5 ? String.format("0x%02X", telegram.data[5] & 255) : "missing")
                        + ", length=" + telegram.data.length + ", header=" + header.toString().trim() + ")");
                }
                int parameterEnd = Math.min(telegram.data.length, 5 + (telegram.data[4] & 255));
                for (int offset = 11; offset + 2 <= parameterEnd;) {
                    int tag = telegram.data[offset++] & 255;
                    int length = telegram.data[offset++] & 255;
                    if (offset + length > parameterEnd) throw new IOException("Truncated COTP parameter");
                    if (tag == 0xc0 && length == 1) {
                        int exponent = telegram.data[offset] & 255;
                        if (exponent < 7 || exponent > 16) throw new IOException("Invalid COTP TPDU size");
                        cotpPayloadLimit = Math.min(1024, 1 << exponent) - 3;
                    }
                    offset += length;
                }
				this.connectionState = ConnectionState.COTP_ESTABLISHED;
				this.sequenceNumber++;
				break;
			case S7PLUS_V1:
				if (!this.encryptionEstablished) {
					S7CommPlusPacket p = S7CommPlusPacket.parseTcpPayload(telegram.data, e -> owner.lastException = e.toString());
					logConnectionInformation(p, telegram.data);
					this.authData = p.extractSessionKey();				
					this.connectionState = ConnectionState.V1_ESTABLISHED;
					this.sequenceNumber++;
					break;	
				}
			case S7PLUS_V2:
				S7CommPlusPacket setMultiV = S7CommPlusPacket.parseTcpPayload(telegram.data, e -> owner.lastException = e.toString());
				boolean connectionGood = setMultiV.checkResponse(); // to-do later
				if (connectionGood) this.connectionState = ConnectionState.V2_ESTABLISHED;
				this.encryptionEstablished = true;
				this.sequenceNumber++;
				break;
			case S7PLUS_V3:
				S7CommPlusPacket v3P = S7CommPlusPacket.parseTcpPayload(telegram.data, e -> owner.lastException = e.toString());
				this.processV3(v3P);
			default:
				break;
		}
	}

    private void handleSystemEvent(byte[] response) throws IOException {
        int length = u16(response, 9);
        if (length < 16 || length != response.length - 11)
            throw new IOException("Invalid S7CommPlus system event length: " + length);
        // System events have a 16-byte fixed header and no S7 trailer or integrity digest.
        if (length == 16) return;
        int payload = 27;
        if (length >= 20 && response[payload] == 0 && response[payload + 1] == 0
                && response[payload + 2] == 0 && response[payload + 3] == 0x17) {
            // Structured events can report fatal protocol errors; retain their diagnostic bytes.
            StringBuilder hex = new StringBuilder();
            for (int i = payload; i < Math.min(response.length, payload + 256); i++)
                hex.append(String.format("%02X ", response[i] & 255));
            throw new IOException("S7CommPlus structured system event in " + connectionState
                + ": " + hex.toString().trim());
        }
        String message = new String(response, payload, length - 16, StandardCharsets.UTF_16BE);
        logger.info("PLC {} S7CommPlus system event in {}: {}", PLCIp, connectionState, message);
    }

    private boolean captureDeviceData(byte[] response) {
        if (connectionState != ConnectionState.V3_READ_DEVICEDATA_SENT || response.length < 12) return false;
        int header = 11;
        if ((response[8] & 255) == 3) header += 1 + (response[11] & 255);
        if (response.length < header + 10 || (response[header] & 255) != 0x32
                || u16(response, header + 3) != 0x04bb
                || u16(response, header + 7) != (deviceDataSequence & 0xffff)) return false;
        rawDeviceData = response.clone();
        deviceDataRead = true;
        try {
            long code = S7CommPlusPacket.responseReturnCode(response);
            if (code != 0) throw new IllegalArgumentException(String.format("Hardware configuration Explore returned 0x%016X", code));
            deviceData = S7CommPlusPacket.parseTcpPayload(response, error -> { throw error; }, tlsTransport != null);
            owner.devices = HardwareConfiguration.devices(deviceData);
        } catch (RuntimeException error) {
            owner.lastException = "Hardware configuration: " + error.getMessage();
        } finally {
            connectionState = ConnectionState.V3_GETVARSUBSTREAMED_ESTABLISHED;
        }
        return true;
    }

    private void logConnectionInformation(S7CommPlusPacket packet, byte[] response) {
        logger.info("PLC {} connection setup: transport={}, endpoint={}:102", PLCIp,
            tlsTransport == null ? "S7CommPlus" : "S7CommPlus/TLS", PLCIp);
        if (packet.rootObject == null) {
            logger.info("PLC {} CPU/session information unavailable in CreateObject response", PLCIp);
            StringBuilder hex = new StringBuilder(response.length * 3);
            for (byte value : response) {
                if (hex.length() > 0) hex.append(' ');
                hex.append(String.format(Locale.ROOT, "%02X", value & 255));
            }
            logger.info("PLC {} CreateObject response payload ({} bytes, hex): {}", PLCIp, response.length, hex);
            return;
        }
        S7CommPlusPacket.S7Value keyDescriptor = null;
        if (tlsTransport == null && !packet.rootObject.attributes.isEmpty()
                && packet.rootObject.attributes.get(0).value instanceof S7CommPlusPacket.StringValue) {
            keyDescriptor = packet.rootObject.attributes.get(0).value;
            logger.info("PLC {} public-key descriptor: {}", PLCIp, packet.rootObject.attributes.get(0).getString());
        }
        logCpuStrings(packet.rootObject, keyDescriptor);
        for (S7CommPlusPacket.Attribute attribute : packet.rootObject.attributes)
            if (attribute.getId() == AuthorizationData.SESSION_VERSION) {
                if (attribute.value instanceof S7CommPlusPacket.Struct) {
                    for (S7CommPlusPacket.S7Value field : ((S7CommPlusPacket.Struct)attribute.value).getValues())
                        logger.info("PLC {} server session version field {}: {}", PLCIp, field.idNumber, field.inspection().get("value"));
                } else logger.info("PLC {} server session version: {}", PLCIp, attribute.getString());
            }
    }

    private void logCpuStrings(S7CommPlusPacket.S7Object object, S7CommPlusPacket.S7Value keyDescriptor) {
        for (S7CommPlusPacket.Attribute attribute : object.attributes)
            if (attribute.value != keyDescriptor && attribute.value instanceof S7CommPlusPacket.StringValue)
                logger.info("PLC {} CPU/session information: object={}, attribute={}, value={}", PLCIp,
                    object.getRelationId(), attribute.getId(), attribute.getString());
        for (S7CommPlusPacket.S7Object child : object.children) logCpuStrings(child, keyDescriptor);
    }

	private void processV3(S7CommPlusPacket v3p) {

		if (v3p != null) {
			switch (v3p.opcode) {
				case RESPONSE:
					this.checkResponse(v3p);
					break;
				default:
					System.out.println("V3P - Unknown OPCODE " + v3p.opcode.code());
					break;
			}
		} else {
			System.out.println("V3 TELEGRAM NULL!");
		}
	}

	private void checkResponse(S7CommPlusPacket v3p) {
		switch (v3p.function) {
			case CREATE_OBJECT:
				break;
			case GET_VAR_SUBSTREAMED:
				// only change if initial get_var_substreamed for PLC root
				if (this.connectionState == ConnectionState.V3_GETVARSUBSTREAMED_START)
					this.connectionState = ConnectionState.V3_GETVARSUBSTREAMED_ESTABLISHED;
				if (this.connectionState == ConnectionState.ADDRESS_BOOK_SUBSCRIPTION_START) {
					this.waitingOnResponses++;
					if (this.waitingOnResponses == 2) {
						this.connectionState = ConnectionState.V3_FETCH_ADDRESS_BOOK;
					}
				}
				break;
			case EXPLORE:
				boolean isASRoot = v3p.checkRoot();
				if (isASRoot) {
					this.rootObject = v3p;
                    if (deviceDataRead && !rootObject.isDeviceDataRead())
                        rootObject.saveDeviceData(deviceData, rawDeviceData, true);
					ArrayList<S7AddressList> list = v3p.getReadableAddressList();
					this.rootObject.addressBookList = list;
					this.connectionState = ConnectionState.AS_ROOT_ESTABLISHED;
				} 
				if (this.connectionState == ConnectionState.V3_FETCH_ADDRESS_BOOK) {
					if (v3p.rootObject != null && this.rootObject != null && this.rootObject.addressBookList != null) {
						this.rootObject.setAddressBookListItem(v3p);
					}
				}
				break;
			case GET_MULTIVARIABLES:
                String readError = v3p.getMultiVariableError();
                if (readError != null) {
                    owner.lastException = readError;
                    logger.warn("PLC {} variable read failed: {}", PLCIp, readError);
                    if (connectionState == ConnectionState.V3_GET_MULTIVARIABLE_SIGNAL_SENT)
                        owner.rejectSignalRead(readError);
                    else if (connectionState == ConnectionState.V3_GET_MULTIVARIABLE_PEEK_SENT) {
                        DBValue rejected = owner.activePeekItem;
                        if (rejected != null && rejected.lid != null)
                            owner.removeRejectedObservation(new ItemAddress(rejected.relationId, rejected.getAccessSubArea(), rejected.lid));
                        owner.capturePeekError(owner.activePeekItem, readError);
                        if (owner.peekItem == owner.activePeekItem) owner.peekItem = null;
                        owner.activePeekItem = null;
                    }
                    else if (connectionState == ConnectionState.V3_GET_MULTIVARIABLE_SENT) rejectObservationRead();
                    connectionState = ConnectionState.V3_GET_MULTIVARIABLE_RECEIVED;
                    break;
                }
				switch (this.connectionState) {
                    case V3_GET_MULTIVARIABLE_SIGNAL_SENT:
                        this.owner.finishSignalRead(v3p, null);
                        break;
					case V3_GET_MULTIVARIABLE_PEEK_SENT:
						try {
                            if (IecTimerInspection.isTimer(this.owner.activePeekItem)) {
                                this.owner.captureTimerInspection(this.owner.activePeekItem, v3p);
                            } else if (this.owner.activePeekItem.type == DBValue.DBValueType.STRUCT || this.owner.activePeekItem.type == DBValue.DBValueType.ARRAY) {
                                this.owner.capturePackedInspection(this.owner.activePeekItem, v3p, false);
                                ArrayList<DBValue> flatten = DBValue.flattenChildren(this.owner.activePeekItem);
                                this.owner.updatePackedVariables(this.rootObject, v3p, flatten);
                            } else this.owner.updateScalarPeek(v3p, this.owner.activePeekItem);
						} catch (Exception e) {
							if (running) owner.lastException = e.toString();
							e.printStackTrace();
						}
						if (this.owner.peekItem == this.owner.activePeekItem) this.owner.peekItem = null;
                        this.owner.activePeekItem = null;
						break;
					default:
						if (activeObservationRead != null) {
                                owner.updateActualValues(v3p, owner.recordingSession, activeObservationRead);
                                activeObservationRead = null;
                            } else this.updateActualValues(this.rootObject, v3p);
				}
				this.connectionState = ConnectionState.V3_GET_MULTIVARIABLE_RECEIVED;
				break;
			case SET_MULTIVARIABLES:
				this.currentVarSetObject = null;
				this.connectionState = ConnectionState.V3_SET_MULTIVARIABLE_RECEIVED;
				break;
			default:
				System.out.println("V3P - Unknown FUNCTION " + v3p.function.code());
				break;
		}
	}

	private void updateActualValues(S7CommPlusPacket rootObject, S7CommPlusPacket values) {
		if (owner != null) {
			owner.updateActualValues(rootObject, values, owner.recordingSession);
		}
	}
	
	public ItemAddress[] getItemAddressArr(ArrayList<DBValue> list, boolean ignoreMissingLid) {
		ItemAddress[] newList = new ItemAddress[list.size()];
		for (int i=0; i<list.size(); i++) {
            if (!list.get(i).readable) {
                if (!ignoreMissingLid) throw new IllegalArgumentException("Member is not readable as DB data: " + list.get(i).name);
            }
            if (list.get(i).lid == null || list.get(i).lid.length == 0) {
            	if (!ignoreMissingLid) throw new IllegalArgumentException("Missing LID path for " + list.get(i).name);
            }
			newList[i] = new S7CommPlusPacket.ItemAddress(list.get(i).relationId, list.get(i).getAccessSubArea(), list.get(i).lid);
		}
		return newList;
	}

	public void setObservingItems(ArrayList<DBValue> observingList) {
		ItemAddress[] newList = getItemAddressArr(observingList, false);
		owner.recordingSession.updateSignals(observingList, newList);
	}
}

