package djera.analyzer;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import djera.session.manager.Session;
import djera.analyzer.PLCS7PlusConn;

public final class TransportFramingTest {
    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static byte[] packet(boolean last) {
        byte[] result = new byte[988];
        result[0] = 3; result[2] = 3; result[3] = (byte) 220;
        result[4] = 2; result[5] = (byte) 0xf0; result[6] = (byte) 0x80;
        result[7] = 0x72; result[8] = 3;
        int size = result.length - 15;
        result[9] = (byte) (size >>> 8); result[10] = (byte) size;
        // A fake S7 trailer in ordinary payload data, followed by more data.
        result[584] = 0x72; result[585] = 3;
        result[600] = 42;
        if (last) { result[984] = 0x72; result[985] = 3; }
        else result[987] = 42;
        return result;
    }

    public static void main(String[] args) throws Exception {
        PLCS7PlusConn connection = new PLCS7PlusConn(new Session(), "test", "127.0.0.1", (short)5);
        Field received = PLCS7PlusConn.class.getDeclaredField("byteBuffer"); received.setAccessible(true);
        Method resize = PLCS7PlusConn.class.getDeclaredMethod("resizeReceiveBuffer"); resize.setAccessible(true);
        ByteBuffer initial = (ByteBuffer)received.get(connection);
        check(initial.capacity() == 65536, "Idle connections reserve 64 KiB rather than 16 MiB");
        initial.put(new byte[initial.capacity()]); initial.put(0, (byte)42);
        resize.invoke(connection);
        ByteBuffer grown = (ByteBuffer)received.get(connection);
        check(grown.capacity() == 131072 && grown.position() == 65536 && grown.get(0) == 42,
            "Full receive buffer grows without dropping incomplete response bytes");
        resize.invoke(connection);
        check(received.get(connection) == grown, "Pending fragments prevent shrinking");
        grown.clear(); resize.invoke(connection);
        check(((ByteBuffer)received.get(connection)).capacity() == 65536, "Drained large buffer is released");

        byte[] complete = packet(true);
        ByteBuffer buffer = ByteBuffer.allocate(complete.length);
        for (int i = 0; i < complete.length - 1; i++) {
            buffer.put(complete[i]); buffer.flip();
            check(PLCS7PlusConn.tryReadTelegram(buffer, 1) == null, "partial packet waits at byte " + i);
            check(buffer.position() == 0, "partial header or packet must remain buffered");
            buffer.compact();
        }
        buffer.put(complete[complete.length - 1]); buffer.flip();
        check(PLCS7PlusConn.tryReadTelegram(buffer, 1) != null, "complete packet is returned");
        check(!buffer.hasRemaining(), "complete packet consumed exactly");

        ByteArrayOutputStream fragments = new ByteArrayOutputStream();
        for (int i = 0; i < 75; i++) fragments.write(packet(false), 0, 988);
        fragments.write(complete, 0, complete.length);
        byte[] stitched = fragments.toByteArray();
        buffer = ByteBuffer.allocate(stitched.length + complete.length);
        int split = 75 * 988 + 588;
        buffer.put(stitched, 0, split); buffer.flip();
        check(PLCS7PlusConn.tryReadTelegram(buffer, split) == null, "large fragmented response ignores fake trailer");
        check(buffer.position() == 0, "large incomplete response remains buffered");
        buffer.compact(); buffer.put(stitched, split, stitched.length - split);
        buffer.put(complete); buffer.flip();
        Telegram first = PLCS7PlusConn.tryReadTelegram(buffer, stitched.length - split);
        check(first != null && buffer.position() == stitched.length, "reassembly ends at TPKT boundary");
        check(Arrays.equals(first.data, PLCS7PlusConn.cleanupStitchedPackets(stitched)), "complete reassembly preserves payload");
        check(PLCS7PlusConn.tryReadTelegram(buffer, 0) != null && !buffer.hasRemaining(), "coalesced next response remains readable");
        for (int version = 1; version <= 3; version++) {
            byte[] versionPacket = packet(true);
            versionPacket[8] = (byte) version; versionPacket[585] = (byte) version; versionPacket[985] = (byte) version;
            ByteBuffer offset = ByteBuffer.allocate(versionPacket.length + 9);
            offset.position(9); offset.put(versionPacket); offset.flip(); offset.position(9);
            check(PLCS7PlusConn.tryReadTelegram(offset, versionPacket.length) != null && !offset.hasRemaining(),
                "version " + version + " supports a nonzero buffer start");
        }
        byte[] invalid = packet(false); invalid[2] = 0; invalid[3] = 7;
        boolean rejected = false;
        try { PLCS7PlusConn.tryReadTelegram(ByteBuffer.wrap(invalid), invalid.length); }
        catch (IllegalArgumentException expected) { rejected = true; }
        check(rejected, "invalid framing is rejected rather than treated as incomplete");
        ByteArrayOutputStream decoded = new ByteArrayOutputStream();
        S7TlsTransport tls = new S7TlsTransport("127.0.0.1", 1021, bytes -> {}, bytes -> decoded.write(bytes));
        Field appField = S7TlsTransport.class.getDeclaredField("application"); appField.setAccessible(true);
        Field fragmentsField = S7TlsTransport.class.getDeclaredField("fragments"); fragmentsField.setAccessible(true);
        Method dispatch = S7TlsTransport.class.getDeclaredMethod("dispatchFrames"); dispatch.setAccessible(true);
        Object oldFragments = fragmentsField.get(tls);
        ByteBuffer app = (ByteBuffer)appField.get(tls);
        for (int i = 0; i < 4; i++) {
            app.put(new byte[]{0x72, 1, 0x75, 0x30}); app.put(new byte[30000]);
        }
        app.put(new byte[]{0x72, 1, 0, 0});
        dispatch.invoke(tls);
        check(decoded.size() > 120000, "Large TLS discovery still reaches the packet decoder");
        check(fragmentsField.get(tls) != oldFragments, "Large TLS assembly allocation is released after completion");
        check(((ByteArrayOutputStream)fragmentsField.get(tls)).size() == 0, "TLS assembly starts empty for next response");
        System.out.println("Transport framing tests passed");
    }
}
