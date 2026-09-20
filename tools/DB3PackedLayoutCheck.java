import java.nio.file.*;
import java.lang.reflect.Method;
import java.util.*;
import com.fasterxml.jackson.databind.JsonNode;
import djera.analyzer.zlib.Zlib;
import djera.analyzer.models.DBValue;
import djera.analyzer.models.S7CommPlusPacket;
import djera.session.manager.Session;
import djera.session.manager.SessionManager;

/** Offline comparison of the supplied DB3 capture with its compiled interface. */
public class DB3PackedLayoutCheck {
    public static void main(String[] args) throws Exception {
        Method parser = Zlib.class.getDeclaredMethod("tryParseXml", byte[].class);
        parser.setAccessible(true);
        JsonNode xml = (JsonNode) parser.invoke(null, (Object) Files.readAllBytes(Paths.get(args[0])));
        ArrayList<DBValue> members = SessionManager.parseFromJson(new ArrayList<>(Arrays.asList(xml)), 3, 0x8a0e0003L, new HashMap<>());
        DBValue root = new DBValue(); root.children = members;
        ArrayList<DBValue> flat = DBValue.flattenChildren(root);
        String hex = "450001142cff40003f06a52a0a09fa58644000190066db01e7bfa01f9594429350182000fd990000030000ec02f080720300dd20c320f0a7f4f0a622ccd5abf0ab349689e2e520cd59c6e2e1eb9ad291ea8e1f68320000054c0000000a3400010017000005fd010012920000030600059baadbe6a5e5eed52c030014007c0000014d0000030000040000437f00000000437f00000000437f00000000437f00000000408000000000408000004a87a238000000000000000000000000000000000000000000000000000000000000442680000000000000000000000000000000000000000000000000000000000000000000000000004426800004001400000500140004030000060000007f0000000072030000";
        byte[] frame = new byte[hex.length()/2];
        for (int i=0; i<frame.length; i++) frame[i]=(byte)Integer.parseInt(hex.substring(i*2,i*2+2),16);
        S7CommPlusPacket packet = S7CommPlusPacket.parseTcpPayload(Arrays.copyOfRange(frame,40,frame.length));
        S7CommPlusPacket.MultiVarStructValue value = (S7CommPlusPacket.MultiVarStructValue) packet.rootObject.attributes.get(0).value;
        byte[] blob = value.getLargestBlob().getValue();
        S7CommPlusPacket.Cursor cursor = new S7CommPlusPacket.Cursor(blob);
        ArrayList<String> decoded = Session.decodePackedValues(cursor, flat, Session.DBType.STANDARD);
        System.out.println("BLOB="+blob.length+" decodedFields="+decoded.size()+" remaining="+cursor.remaining());
        for (int i=0; i<flat.size(); i++) {
            DBValue member=flat.get(i);
            System.out.println(member.offset+" "+Arrays.toString(member.lid)+" "+member.name+" = "+decoded.get(i));
        }
        // Independent checks at standard offsets from the XML, not decoder-derived offsets.
        java.nio.ByteBuffer bytes = java.nio.ByteBuffer.wrap(blob).order(java.nio.ByteOrder.BIG_ENDIAN);
        if (blob.length != 124 || bytes.getShort(2)!=333 || bytes.getShort(8)!=4
            || bytes.getFloat(46)!=4444444f || bytes.getFloat(80)!=666f || bytes.getFloat(120)!=666f)
            throw new AssertionError("Capture does not match XML standard layout");
        if (cursor.remaining() != 0 || decoded.size() != 43) throw new AssertionError("Wrong decoded layout size");
        if (!decoded.get(5).equals("333") || !decoded.get(8).equals("true") || !decoded.get(9).equals("true")
            || !decoded.get(10).equals("4") || !decoded.get(23).equals("4444444.0")
            || !decoded.get(32).equals("666.0") || !decoded.get(42).equals("666.0"))
            throw new AssertionError("DB3 field decoding mismatch");
        for (int i = 0; i < 6; i++) {
            if (!decoded.get(12 + i * 2).equals(i < 4 ? "255.0" : "4.0"))
                throw new AssertionError("DB3 nested array element " + i);
        }
        System.out.println("DB3 standard decoding passed: nested BOOL boundary, array values and 124-byte consumption.");
    }
}
