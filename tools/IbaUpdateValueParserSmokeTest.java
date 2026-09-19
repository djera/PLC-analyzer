import ledinek.iba.models.IbaUpdateValueRequest;
import ledinek.iba.models.S7CommPlusPacket.*;

public class IbaUpdateValueParserSmokeTest {
    public static void main(String[] args) {
        IbaUpdateValueRequest request = new IbaUpdateValueRequest();
        request.DBValue = new ledinek.iba.models.DBValue();
        request.DBValue.type = ledinek.iba.models.DBValue.DBValueType.BOOL;
        request.value = "true";
        if (!((BoolValue) request.parseValue()).getValue()) throw new AssertionError();
        request.value = "false";
        if (((BoolValue) request.parseValue()).getValue()) throw new AssertionError();
        for (String text : new String[] {"888", "-888", "2147483647", "-2147483648"}) {
            request.DBValue.type = ledinek.iba.models.DBValue.DBValueType.DINT;
            request.value = text;
            if (((DIntValue) request.parseValue()).getValue() != Integer.parseInt(text)) throw new AssertionError();
        }
        request.value = "888.88";
        request.DBValue.type = ledinek.iba.models.DBValue.DBValueType.REAL;
        if (((RealValue) request.parseValue()).getValue() != 888.88f) throw new AssertionError();
        for (String text : new String[] {null, "", "TRUE", "yes", " 888", "888 ", "1e3", "NaN", "Infinity", ".5", "1.", "2147483648", "999999999999999999999999999999999999999999.0"}) {
            request.value = text;
            request.DBValue.type = "2147483648".equals(text)
                    ? ledinek.iba.models.DBValue.DBValueType.DINT : ledinek.iba.models.DBValue.DBValueType.REAL;
            try { request.parseValue(); throw new AssertionError("Accepted " + text); }
            catch (IllegalArgumentException expected) { }
        }
        System.out.println("IBA update value parser smoke test passed");
    }
}
