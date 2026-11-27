import java.util.*;
import djera.session.manager.Session;
import djera.analyzer.models.DBValue;
import djera.analyzer.models.DBValue.DBValueType;
import djera.analyzer.models.S7CommPlusPacket.Cursor;

public class PackedValuesSmokeTest {
    static DBValue field(DBValueType type) { DBValue v = new DBValue(); v.type = type; return v; }
    public static void main(String[] args) {
        if (args.length > 0 && "optimized".equals(args[0])) { testOptimizedDB2(); return; }
        testOptimizedDB2();
        List<DBValue> fields = Arrays.asList(field(DBValueType.BOOL), field(DBValueType.BOOL),
            field(DBValueType.INT), field(DBValueType.REAL), field(DBValueType.BOOL), field(DBValueType.DINT));
        Cursor cursor = new Cursor(new byte[]{1, 0, (byte)255, (byte)254, 0x3f, (byte)0xc0, 0, 0, 1, 0, 0, 0, 3, 0x78});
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
            int size = ((count+15)/16)*2;
            byte[] bytes = new byte[size]; Arrays.fill(bytes, (byte)255);
            Cursor in = new Cursor(bytes);
            for (String value : Session.decodePackedValues(in, bools)) if (!value.equals("true")) throw new AssertionError();
            if (in.remaining()!=0) throw new AssertionError("BOOL padding");
            try { Session.decodePackedValues(new Cursor(Arrays.copyOf(bytes, size-1)), bools); throw new AssertionError("Truncation accepted"); }
            catch (IllegalArgumentException expected) { }
        }
        byte[] unsigned = new byte[8]; Arrays.fill(unsigned, (byte)255);
        if (!Session.decodePackedValues(new Cursor(unsigned), Arrays.asList(field(DBValueType.ULINT))).get(0).equals("18446744073709551615")) throw new AssertionError();
        testStrings();
        expectRejected(new byte[10], field(DBValueType.STRUCT), "Unflattened STRUCT accepted");
        System.out.println("Packed values: mixed types, BOOL boundaries/padding, truncation, ULINT, strings and unsupported type passed");
    }

    static void expectRejected(byte[] bytes, DBValue field, String message) {
        try {
            Session.decodePackedValues(new Cursor(bytes), Collections.singletonList(field));
            throw new AssertionError(message);
        } catch (IllegalArgumentException expected) { }
    }

    static void testStrings() {
        Cursor empty = new Cursor(new byte[]{0, 0, 42});
        if (!Session.decodePackedValues(empty, Collections.singletonList(field(DBValueType.STRING)))
                .equals(Collections.singletonList("")) || empty.remaining() != 1 || empty.readU8() != 42)
            throw new AssertionError("Empty STRING must consume only its header");

        DBValue text = field(DBValueType.STRING);
        text.stringMaxLength = 4;
        // A STRING occupies its declared capacity, not just its current text length.
        Cursor mixed = new Cursor(new byte[]{4, 2, 'O', 'K', 0, 0, 0, 42});
        if (!Session.decodePackedValues(mixed, Arrays.asList(text, field(DBValueType.INT)))
                .equals(Arrays.asList("OK", "42")) || mixed.remaining() != 0)
            throw new AssertionError("STRING capacity padding misaligns the following INT");

        expectRejected(new byte[]{4}, text, "Truncated STRING header accepted");
        expectRejected(new byte[]{4, 2, 'O', 'K', 0}, text, "Truncated STRING capacity accepted");
        expectRejected(new byte[]{4, 5, 'O', 'K', 0, 0}, text, "STRING length above capacity accepted");
        expectRejected(new byte[]{3, 2, 'O', 'K', 0}, text, "STRING metadata capacity mismatch accepted");
        expectRejected(new byte[]{(byte)255, 0}, field(DBValueType.STRING), "Invalid STRING capacity accepted");
    }

    static void testOptimizedDB2() {
        DBValueType[] types = {DBValueType.BOOL, DBValueType.BOOL, DBValueType.BOOL,
            DBValueType.REAL, DBValueType.REAL, DBValueType.BOOL, DBValueType.INT, DBValueType.BOOL, DBValueType.BOOL};
        int[] offsets = {112, 120, 128, 32, 64, 136, 96, 144, 152};
        ArrayList<DBValue> fields = new ArrayList<>();
        for (int i = 0; i < types.length; i++) {
            DBValue value = field(types[i]); value.reportedOffset = Integer.toString(offsets[i]); fields.add(value);
        }
        byte[] db2 = {2, 0, 0, 6, 0, 0x24, 0x74, 0x49, 0, 0, 0, 0, (byte)0x9d, (byte)0x85, 1, 1, 0, 1, 0, 0};
        Cursor in = new Cursor(db2);
        List<String> expected = Arrays.asList("true", "true", "false", "1000000.0", "0.0", "true", "-31331", "false", "false");
        if (!Session.decodePackedValues(in, fields, Session.DBType.OPTIMIZED).equals(expected) || in.remaining() != 0)
            throw new AssertionError("Optimized DB2 decoding");
        Cursor truncated = new Cursor(Arrays.copyOf(db2, 19));
        try { Session.decodePackedValues(truncated, fields, Session.DBType.OPTIMIZED); throw new AssertionError("Truncated DB2 accepted"); }
        catch (IllegalArgumentException expectedError) { if (truncated.position() != 0) throw new AssertionError("Failed decode moved cursor"); }
        fields.get(0).reportedOffset = "";
        try { Session.decodePackedValues(new Cursor(db2), fields, Session.DBType.OPTIMIZED); throw new AssertionError("Missing offset accepted"); }
        catch (IllegalArgumentException expectedError) { }
        System.out.println("Optimized DB2: all nine values, out-of-order offsets, truncation and missing offsets passed");
    }
}
