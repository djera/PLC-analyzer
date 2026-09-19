package ledinek.iba.models;

import java.io.ByteArrayOutputStream;
import java.util.Arrays;
import ledinek.iba.models.DBValue.DBValueType;

public class DBTypedWriteSmokeTest {
    public static void main(String[] args) {
        check(DBValueType.BOOL, "true", "000101");
        check(DBValueType.INT, "888", "00070378");
        check(DBValueType.INT, "-1", "0007ffff");
        check(DBValueType.DINT, "888", "00088678");
        check(DBValueType.REAL, "888", "000e445e0000");
        check(DBValueType.BYTE, "255", "000aff");
        check(DBValueType.CHAR, "65", "000241");
        check(DBValueType.WORD, "65535", "000bffff");
        check(DBValueType.DWORD, "4294967295", "000cffffffff");
        check(DBValueType.USINT, "255", "0002ff");
        check(DBValueType.UINT, "65535", "0003ffff");
        check(DBValueType.UDINT, "4294967295", "00048fffffff7f");
        check(DBValueType.ULINT, "18446744073709551615", "0005ffffffffffffffffff");
        reject(DBValueType.INT, "32768"); reject(DBValueType.UINT, "-1");
        reject(DBValueType.BYTE, "256"); reject(DBValueType.DINT, "888.88");
        reject(DBValueType.BOOL, "1"); reject(DBValueType.REAL, "NaN");
        reject(DBValueType.UNKNOWN, "888"); reject(DBValueType.STRING, "888");
        System.out.println("DB typed write smoke test passed");
    }
    private static IbaUpdateValueRequest request(DBValueType type, String value) {
        DBValue db = new DBValue(); db.type = type;
        return new IbaUpdateValueRequest("10.9.250.90", db, value);
    }
    private static void check(DBValueType type, String value, String hex) {
        ByteArrayOutputStream out = new ByteArrayOutputStream(); request(type, value).parsedValue.encode(out);
        byte[] expected = new byte[hex.length()/2];
        for (int i=0;i<expected.length;i++) expected[i]=(byte)Integer.parseInt(hex.substring(i*2,i*2+2),16);
        if (!Arrays.equals(expected, out.toByteArray())) throw new AssertionError(type + ": " + Arrays.toString(out.toByteArray()));
    }
    private static void reject(DBValueType type, String value) {
        try { request(type, value); throw new AssertionError("Accepted " + type + " " + value); }
        catch (IllegalArgumentException expected) { }
    }
}
