package djera.analyzer;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.util.Arrays;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLEngine;
import javax.net.ssl.SSLEngineResult;
import javax.net.ssl.SSLException;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;

/** TLS records are carried inside COTP DT, not directly on the TCP socket. */
final class S7TlsTransport {
    interface Sink { void accept(byte[] bytes) throws IOException; }
    private final SSLEngine engine;
    private final Sink network;
    private final Sink plaintext;
    private final int cotpPayloadLimit;
    private ByteBuffer tcp = ByteBuffer.allocate(131072);
    private ByteBuffer encrypted = ByteBuffer.allocate(131072);
    private ByteBuffer application = ByteBuffer.allocate(131072);
    private ByteArrayOutputStream fragments = new ByteArrayOutputStream();
    private boolean ready;
    private final long deadline = System.nanoTime() + 15000000000L;

    S7TlsTransport(String host, int cotpPayloadLimit, Sink network, Sink plaintext) throws IOException {
        this.network = network;
        this.plaintext = plaintext;
        this.cotpPayloadLimit = cotpPayloadLimit;
        try {
            String pin = System.getProperty("plcanalyzer.tls.sha256." + host, "").replace(":", "").trim();
            boolean insecure = Boolean.getBoolean("plcanalyzer.tls.insecure");
            SSLContext context;
            if (insecure) {
                context = SSLContext.getInstance("TLS");
                context.init(null, new TrustManager[] {new X509TrustManager() {
                    public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }
                    public void checkClientTrusted(X509Certificate[] chain, String auth) { }
                    public void checkServerTrusted(X509Certificate[] chain, String auth) { }
                }}, null);
            } else if (pin.isEmpty()) {
                context = SSLContext.getDefault();
            } else {
                if (!pin.matches("[a-fA-F0-9]{64}")) throw new SSLException("PLC certificate pin must contain 64 hexadecimal digits");
                final byte[] expected = new byte[32];
                for (int i = 0; i < expected.length; i++) expected[i] = (byte) Integer.parseInt(pin.substring(i * 2, i * 2 + 2), 16);
                context = SSLContext.getInstance("TLS");
                context.init(null, new TrustManager[] {new X509TrustManager() {
                    public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }
                    public void checkClientTrusted(X509Certificate[] chain, String auth) throws CertificateException { throw new CertificateException("Client verification is not supported"); }
                    public void checkServerTrusted(X509Certificate[] chain, String auth) throws CertificateException {
                        if (chain == null || chain.length == 0) throw new CertificateException("PLC did not present a certificate");
                        chain[0].checkValidity();
                        try {
                            if (!MessageDigest.isEqual(expected, MessageDigest.getInstance("SHA-256").digest(chain[0].getEncoded()))) {
                                throw new CertificateException("PLC certificate SHA-256 does not match configured pin");
                            }
                        } catch (GeneralSecurityException e) { throw new CertificateException(e); }
                    }
                }}, null);
            }
            engine = context.createSSLEngine(host, 102);
            engine.setUseClientMode(true);
            SSLParameters parameters = engine.getSSLParameters();
            if (!Arrays.asList(engine.getSupportedProtocols()).contains("TLSv1.3")) {
                throw new SSLException("PLC secure communication requires a Java runtime with TLS 1.3 support");
            }
            parameters.setProtocols(new String[] {"TLSv1.3"});
            parameters.setCipherSuites(new String[] {
                    "TLS_AES_128_GCM_SHA256", "TLS_AES_256_GCM_SHA384"
            });
            if (!insecure && pin.isEmpty()) parameters.setEndpointIdentificationAlgorithm("HTTPS");
            // Newer JDKs expose per-engine named groups; older JDKs use -Djdk.tls.namedGroups.
            try {
                SSLParameters.class.getMethod("setNamedGroups", String[].class)
                        .invoke(parameters, (Object) new String[] {"x25519"});
            } catch (NoSuchMethodException ignored) {
                if (!"x25519".equalsIgnoreCase(System.getProperty("jdk.tls.namedGroups", "").trim())) {
                    throw new SSLException("This Java runtime requires -Djdk.tls.namedGroups=x25519 at JVM startup for PLC TLS");
                }
            } catch (ReflectiveOperationException e) { throw new SSLException("Cannot configure PLC TLS groups", e); }
            engine.setSSLParameters(parameters);
        } catch (GeneralSecurityException e) { throw new SSLException("Cannot initialize PLC TLS", e); }
    }

    void start() throws IOException { engine.beginHandshake(); pump(); }
    boolean isReady() { return ready; }
    void checkTimeout() throws IOException {
        if (!ready && System.nanoTime() > deadline) throw new SSLException("PLC TLS handshake timed out");
    }

    void receive(byte[] bytes, int length) throws IOException {
        tcp = append(tcp, bytes, 0, length);
        tcp.flip();
        while (tcp.remaining() >= 4) {
            int start = tcp.position();
            if (tcp.get(start) != 3 || tcp.get(start + 1) != 0) throw new SSLException("Invalid TLS TPKT header");
            int size = ((tcp.get(start + 2) & 255) << 8) | (tcp.get(start + 3) & 255);
            if (size < 7) throw new SSLException("Invalid TLS TPKT length");
            if (tcp.remaining() < size) break;
            int li = tcp.get(start + 4) & 255;
            if (li != 2 || (tcp.get(start + 5) & 255) != 0xf0) throw new SSLException("Expected COTP DT during TLS");
            byte[] record = new byte[size - 7];
            tcp.position(start + 7);
            tcp.get(record);
            encrypted = append(encrypted, record, 0, record.length);
            pump();
        }
        tcp.compact();
    }

    void sendPacket(byte[] packet) throws IOException {
        if (!ready) throw new SSLException("TLS handshake is not complete");
        int offset = 0;
        while (offset < packet.length) {
            if (packet.length - offset < 7) throw new SSLException("Truncated outgoing TPKT");
            int length = ((packet[offset + 2] & 255) << 8) | (packet[offset + 3] & 255);
            if (length < 7 || offset + length > packet.length) throw new SSLException("Invalid outgoing TPKT length");
            ByteBuffer data = ByteBuffer.wrap(packet, offset + 7, length - 7);
            while (data.hasRemaining()) {
                int before = data.remaining();
                wrap(data);
                pump();
                if (data.remaining() == before) throw new SSLException("TLS write needs peer handshake data");
            }
            offset += length;
        }
    }

    private void pump() throws IOException {
        checkTimeout();
        while (true) {
            SSLEngineResult.HandshakeStatus status = engine.getHandshakeStatus();
            if (status == SSLEngineResult.HandshakeStatus.NEED_TASK) {
                Runnable task;
                while ((task = engine.getDelegatedTask()) != null) task.run();
                continue;
            }
            if (status == SSLEngineResult.HandshakeStatus.NEED_WRAP) {
                wrap(ByteBuffer.allocate(0));
                continue;
            }
            if (status == SSLEngineResult.HandshakeStatus.NOT_HANDSHAKING) ready = true;
            boolean unwrapAgain = "NEED_UNWRAP_AGAIN".equals(status.name());
            if (encrypted.position() == 0 && !unwrapAgain) return;
            ByteBuffer plain = ByteBuffer.allocate(engine.getSession().getApplicationBufferSize());
            encrypted.flip();
            SSLEngineResult result = engine.unwrap(encrypted, plain);
            encrypted.compact();
            if (result.getStatus() == SSLEngineResult.Status.CLOSED) throw new SSLException("PLC closed TLS connection");
            if (result.getStatus() == SSLEngineResult.Status.BUFFER_OVERFLOW) throw new SSLException("TLS application buffer overflow");
            if (plain.position() > 0) {
                application = append(application, plain.array(), 0, plain.position());
                dispatchFrames();
            }
            if (result.getHandshakeStatus() == SSLEngineResult.HandshakeStatus.FINISHED) ready = true;
            if (result.getStatus() == SSLEngineResult.Status.BUFFER_UNDERFLOW) return;
            if (result.bytesConsumed() == 0 && result.bytesProduced() == 0 && result.getHandshakeStatus() == status) return;
        }
    }

    private void wrap(ByteBuffer plain) throws IOException {
        ByteBuffer record = ByteBuffer.allocate(engine.getSession().getPacketBufferSize());
        SSLEngineResult result = engine.wrap(plain, record);
        if (result.getStatus() != SSLEngineResult.Status.OK) throw new SSLException("TLS wrap failed: " + result.getStatus());
        if (result.getHandshakeStatus() == SSLEngineResult.HandshakeStatus.FINISHED) ready = true;
        int offset = 0;
        while (offset < record.position()) {
            int count = Math.min(cotpPayloadLimit, record.position() - offset);
            byte[] tpkt = frame(Arrays.copyOfRange(record.array(), offset, offset + count));
            tpkt[6] = (byte) (offset + count == record.position() ? 0x80 : 0);
            network.accept(tpkt);
            offset += count;
        }
    }

    private void dispatchFrames() throws IOException {
        application.flip();
        while (application.remaining() >= 8) {
            int start = application.position();
            int version = application.get(start + 1) & 255;
            if ((application.get(start) & 255) != 0x72 || version < 1 || version > 3) throw new SSLException("Invalid decrypted S7 header");
            int length = ((application.get(start + 2) & 255) << 8) | (application.get(start + 3) & 255);
            if (application.remaining() < length + 8) break;
            int next = start + 4 + length;
            boolean last = (application.get(next) & 255) == 0x72 && (application.get(next + 1) & 255) == version
                    && application.get(next + 2) == 0 && application.get(next + 3) == 0;
            byte[] fragment = new byte[length + 4 + (last ? 4 : 0)];
            application.get(fragment);
            byte[] packet = frame(fragment);
            fragments.write(packet, 0, packet.length);
            if (fragments.size() > 16 * 1024 * 1024) throw new SSLException("S7 response exceeds 16 MiB");
            if (last) {
                byte[] stitched = fragments.toByteArray();
                if (fragments.size() > 64 * 1024) fragments = new ByteArrayOutputStream();
                else fragments.reset();
                plaintext.accept(PLCS7PlusConn.cleanupStitchedPackets(stitched));
            }
        }
        application.compact();
    }

    static byte[] frame(byte[] payload) {
        int length = payload.length + 7;
        byte[] result = new byte[length];
        result[0] = 3; result[2] = (byte) (length >>> 8); result[3] = (byte) length;
        result[4] = 2; result[5] = (byte) 0xf0; result[6] = (byte) 0x80;
        System.arraycopy(payload, 0, result, 7, payload.length);
        return result;
    }

    private static ByteBuffer append(ByteBuffer buffer, byte[] data, int offset, int count) throws SSLException {
        if (buffer.position() + count > 16 * 1024 * 1024) throw new SSLException("PLC receive buffer limit exceeded");
        if (buffer.remaining() < count) {
            ByteBuffer larger = ByteBuffer.allocate(Math.max(buffer.capacity() * 2, buffer.position() + count));
            buffer.flip(); larger.put(buffer); buffer = larger;
        }
        buffer.put(data, offset, count);
        return buffer;
    }
}
