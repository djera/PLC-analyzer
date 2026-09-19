import java.util.ArrayList;
import ledinek.iba.models.DBValue;
import ledinek.iba.models.DBValue.DBValueType;

public class DBOffsetSmokeTest {
    private static DBValue add(ArrayList<DBValue> values, DBValueType type) {
        DBValue value = new DBValue();
        value.type = type;
        values.add(value);
        return value;
    }

    public static void main(String[] args) {
        for (int count : new int[] { 1, 7, 8, 9, 15, 16, 17, 32, 33 }) {
            ArrayList<DBValue> values = new ArrayList<>();
            for (int i = 0; i < count; i++) add(values, DBValueType.BOOL);
            int reserved = ((count + 15) / 16) * 2;
            check(DBValue.assignOffsets(values, 3) == reserved);
            DBValue integer = add(values, DBValueType.INT);
            DBValue real = add(values, DBValueType.REAL);
            check(DBValue.assignOffsets(values, 3) == reserved + 6);
            for (int i = 0; i < count; i++) {
                check(values.get(i).offset.equals("DB3.DBX" + (i / 8) + "." + (i % 8)));
            }
            check(integer.offset.equals("DB3.DBW" + reserved));
            check(real.offset.equals("DB3.DBD" + (reserved + 2)));
        }
        ArrayList<DBValue> values = new ArrayList<>();
        add(values, DBValueType.BYTE);
        DBValue flag = add(values, DBValueType.BOOL);
        DBValue integer = add(values, DBValueType.INT);
        add(values, DBValueType.BOOL);
        check(DBValue.assignOffsets(values, 3) == 7);
        check(flag.offset.equals("DB3.DBX1.0"));
        check(integer.offset.equals("DB3.DBW3"));
        check(DBValue.assignOffsets(new ArrayList<DBValue>(), 3) == 0);
        DBValue unknown = add(values, DBValueType.UNKNOWN);
        DBValue string = add(values, DBValueType.STRING);
        DBValue next = add(values, DBValueType.INT);
        check(DBValue.assignOffsets(values, 3) == 9);
        check(unknown.offset.equals("DB3.DBU7"));
        check(string.offset.equals("DB3.DBU7"));
        check(next.offset.equals("DB3.DBW7"));
        values.clear();
        add(values, DBValueType.INT);
        DBValue struct = add(values, DBValueType.STRUCT);
        DBValue childBool = add(struct.children, DBValueType.BOOL);
        DBValue nested = add(struct.children, DBValueType.STRUCT);
        DBValue childInt = add(nested.children, DBValueType.INT);
        DBValue trailingBool = add(nested.children, DBValueType.BOOL);
        DBValue childReal = add(struct.children, DBValueType.REAL);
        DBValue after = add(values, DBValueType.INT);
        check(DBValue.assignOffsets(values, 3) == 14);
        check(struct.offset.equals("DB3.DBU2"));
        check(childBool.offset.equals("DB3.DBX2.0"));
        check(nested.offset.equals("DB3.DBU4"));
        check(childInt.offset.equals("DB3.DBW4"));
        check(trailingBool.offset.equals("DB3.DBX6.0"));
        check(childReal.offset.equals("DB3.DBD8"));
        check(after.offset.equals("DB3.DBW12"));
        System.out.println("DB offset smoke test passed");
    }

    private static void check(boolean condition) {
        if (!condition) throw new AssertionError();
    }
}

