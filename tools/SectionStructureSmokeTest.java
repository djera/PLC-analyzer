import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.*;
import com.fasterxml.jackson.databind.JsonNode;
import ledinek.iba.zlib.Zlib;
import ledinek.iba.models.DBValue;
import ledinek.session.manager.SessionManager;

public class SectionStructureSmokeTest {
    public static void main(String[] args) throws Exception {
        StringBuilder xml = new StringBuilder("<BlockInterface><Part Kind='Values'><Payload/><SubParts><Part Kind='BlockSource'><Payload><Root>");
        String[] sections = {"Input", "Output", "InOut", "Static", "Temp", "Return", "Constant"};
        for (int i = 0; i < sections.length; i++) {
            xml.append("<Member Name='").append(sections[i]).append("' SubPartIndex='").append(i).append("'>");
            xml.append("<Member Name='TIME_DEL' RID='0x0200000B' LID='").append(9 + i).append("'/>");
            xml.append("<Member Name='Missing' RID='0x02000007'/>");
            if (i >= 4) xml.append("<Member Name='Nested' LID='80'><Member Name='Leaf' LID='81' RID='0x02000007'/></Member>");
            xml.append("</Member>");
        }
        xml.append("<Member Name='UnaddressableStruct'><Member Name='Child' RID='0x02000007' LID='99'/></Member>");
        xml.append("</Root></Payload><SubParts><Part/><Part/><Part/><Part/><Part/></SubParts></Part></SubParts></Part></BlockInterface>");
        Method parser = Zlib.class.getDeclaredMethod("tryParseXml", byte[].class);
        parser.setAccessible(true);
        JsonNode json = (JsonNode) parser.invoke(null, (Object) xml.toString().getBytes(StandardCharsets.UTF_8));
        HashMap<String, DBValue> flat = new HashMap<>();
        ArrayList<DBValue> values = SessionManager.parseFromJson(new ArrayList<>(Arrays.asList(json)), 67, 0x8a0e0043L, flat);
        if (values.size() != 8 || flat.size() != 4) throw new AssertionError("Incorrect section/flat count");
        for (int i = 0; i < sections.length; i++) {
            DBValue section = values.get(i);
            if (!section.name.equals(sections[i]) || section.children.size() != (i >= 4 ? 3 : 2) || !section.missingLid || section.readable) throw new AssertionError("Incorrect section");
            DBValue time = section.children.get(0), missing = section.children.get(1);
            if (time.missingLid || !Arrays.equals(time.lid, new long[]{9 + i})) throw new AssertionError("Incorrect section child LID");
            if (time.readable != (i < 4) || missing.readable) throw new AssertionError("Incorrect readability");
            if (i >= 4) {
                DBValue nested = section.children.get(2), leaf = nested.children.get(0);
                if (nested.readable || leaf.readable || leaf.missingLid || !Arrays.equals(leaf.lid, new long[]{80, 81})) throw new AssertionError("Readability not inherited");
            }
            if (!missing.missingLid || missing.lid.length != 0 || !missing.memAddress.isEmpty()) throw new AssertionError("Missing LID not preserved");
            if (time.type != DBValue.DBValueType.TIME || time.type.getSizeInBytes() != 4) throw new AssertionError("Incorrect TIME type/size");
            if (i < 4 && !missing.offset.equals("DB67.DBD" + (i * 8 + 4))) throw new AssertionError("TIME did not advance offset by four bytes");
        }
        if (!values.get(7).children.get(0).missingLid || values.get(7).children.get(0).readable) throw new AssertionError("Incomplete parent path accepted");
        System.out.println("Section structure and TIME smoke test passed");
    }
}
