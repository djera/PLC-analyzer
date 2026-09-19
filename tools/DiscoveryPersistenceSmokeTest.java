package djera.analyzer.models;

import java.util.ArrayList;
import djera.control.dbstorage.SessionStore;
import djera.session.manager.Session;

public class DiscoveryPersistenceSmokeTest {
    public static void main(String[] args) throws Exception {
        S7CommPlusPacket.S7Object object = new S7CommPlusPacket.S7Object(123, 1, 0, 0);
        S7CommPlusPacket packet = new S7CommPlusPacket(3, S7CommPlusPacket.Opcode.RESPONSE,
            S7CommPlusPacket.Function.values()[0], 1, 1, 0, null, new byte[0], object, null);
        packet.addressBookList = new ArrayList<>();
        packet.addressBookList.add(new S7AddressList(object));
        packet.addressBookFinished = packet.addressBookCompiled = true;
        byte[] compressed = SessionStore.compressDiscovery(packet);
        S7CommPlusPacket restored = SessionStore.decompressDiscovery(compressed);
        if (!restored.addressBookCompiled || restored.rootObject.getRelationId() != 123
            || restored.addressBookList.size() != 1) throw new AssertionError("Discovery round-trip failed");
        Session session = new Session();
        session.rootObject = packet;
        if (SessionStore.deserialize(SessionStore.serialize(session)).rootObject != null)
            throw new AssertionError("Large root leaked into routine payload");
        System.out.println("Compressed discovery round-trip and separate session payload passed: " + compressed.length + " bytes");
    }
}
