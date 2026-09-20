import java.util.*;
import djera.session.manager.Session;
import djera.analyzer.models.DBValue;
import djera.analyzer.models.DBValue.DBValueType;
import djera.analyzer.models.S7CommPlusPacket.Cursor;

public class PackedValuesSmokeTest {
    static DBValue field(DBValueType type) { DBValue v = new DBValue(); v.type = type; return v; }
    public static void main(String[] args) {
        List<DBValue> fields = Arrays.asList(field(DBValueType.BOOL), field(DBValueType.BOOL),
            field(DBValueType.INT), field(DBValueType.REAL), field(DBValueType.BOOL), field(DBValueType.DINT));
        Cursor cursor = new Cursor(new byte[]{1, 0, 0, 0, (byte)255, (byte)254, 0x3f, (byte)0xc0, 0, 0, 1, 0, 0, 0, 3, 0x78});
        if (!Session.decodePackedValues(cursor, fields).equals(Arrays.asList("true", "false", "-2", "1.5", "true", "888")))
            throw new AssertionError("Mixed fields failed");
        if (cursor.remaining() != 0) throw new AssertionError("Wrong byte count");
        List<DBValue> confirmed = Arrays.asList(field(DBValueType.INT), field(DBValueType.BOOL),
            field(DBValueType.BOOL), field(DBValueType.REAL));
        Cursor confirmedPayload = new Cursor(new byte[]{0, 42, 1, 0, 0x49, 0x74, 0x24, 0});
        if (!Session.decodePackedValues(confirmedPayload, confirmed).equals(Arrays.asList("42", "true", "false", "1000000.0"))
            || confirmedPayload.remaining() != 0) throw new AssertionError("INT/BOOL/BOOL/REAL alignment");
        for (int count : new int[]{1, 8, 9, 16, 17, 32, 33}) {
            ArrayList<DBValue> bools = new ArrayList<>();
            for (int i=0; i<count; i++) bools.add(field(DBValueType.BOOL));
            int size = ((count+31)/32)*4;
            byte[] bytes = new byte[size]; Arrays.fill(bytes, (byte)255);
            Cursor in = new Cursor(bytes);
            for (String value : Session.decodePackedValues(in, bools)) if (!value.equals("true")) throw new AssertionError();
            if (in.remaining()!=0) throw new AssertionError("BOOL padding");
            try { Session.decodePackedValues(new Cursor(Arrays.copyOf(bytes, size-1)), bools); throw new AssertionError("Truncation accepted"); }
            catch (IllegalArgumentException expected) { }
        }
        byte[] unsigned = new byte[8]; Arrays.fill(unsigned, (byte)255);
        if (!Session.decodePackedValues(new Cursor(unsigned), Arrays.asList(field(DBValueType.ULINT))).get(0).equals("18446744073709551615")) throw new AssertionError();
        try { Session.decodePackedValues(new Cursor(new byte[10]), Arrays.asList(field(DBValueType.STRING))); throw new AssertionError(); }
        catch (IllegalArgumentException expected) { }
        System.out.println("Packed values: mixed types, BOOL boundaries/padding, truncation, ULINT, unsupported type passed");
    }
}
