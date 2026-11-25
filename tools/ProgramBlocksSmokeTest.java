package djera.analyzer.models;

import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Properties;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import djera.analyzer.helpers.ProgramRawDump;
import djera.analyzer.helpers.ProgramNodeParser;
import djera.analyzer.helpers.PropUtils;
import djera.analyzer.models.ProgramNode;
import djera.analyzer.models.S7AddressList;
import djera.analyzer.models.S7CommPlusPacket;
import djera.analyzer.models.S7CommPlusPacket.S7Object;
import djera.session.manager.Session;
import djera.session.manager.SessionManager;

public final class ProgramBlocksSmokeTest {
    private static void check(boolean value, String reason) {
        if (!value) throw new AssertionError(reason);
    }

    public static void main(String[] args) throws Exception {
        S7Object fb = new S7Object(0x8a120003L, 0, 0, 0);
        S7Object fc = new S7Object(0x8a130003L, 0, 0, 0);
        S7Object ob = new S7Object(0x8a320001L, 0, 0, 0);
        S7Object instance = new S7Object(0x8a0e0003L, 0, 0, 0);
        for (S7Object program : Arrays.asList(fb, fc, ob, new S7Object(0x8a120050L, 0, 0, 0))) {
            check(program.isProgramBlock(false, 0), "FB/FC/OB discovered as program blocks");
            check(!program.isDataBlock(false, 0), "Program blocks must not enter the DB parser, including block 80");
        }
        check(instance.isDataBlock(false, 0) && !instance.isProgramBlock(false, 0), "Instance DB remains a DB");
        check(!new S7Object(0x8a127530L, 0, 0, 0).isProgramBlock(false, 0), "Existing system-block cutoff retained");
        S7Object plc = new S7Object(3, 2520, 0, 0);
        for (S7Object block : Arrays.asList(fb, fc, ob, instance)) plc.addChild(block);
        S7Object root = new S7Object(0, 0, 0, 0); root.addChild(plc);
        S7CommPlusPacket packet = new S7CommPlusPacket(3, S7CommPlusPacket.Opcode.RESPONSE,
            S7CommPlusPacket.Function.values()[0], 1, 1, 0, null, new byte[0], root, null);
        check(packet.getReadableAddressList().size() == 4, "Discovery keeps both program definitions and instance DBs");

        ObjectMapper mapper = new ObjectMapper();
        ArrayList<JsonNode> documents = new ArrayList<>();
        documents.add(mapper.readTree("{\"IdentES\":{\"DownloadHistory\":\"FB3-123;\"}}"));
        documents.add(mapper.readTree("{\"BlockInterface\":{\"Part\":{\"@BlockRID\":\"0x93000003\"}}}"));
        documents.add(mapper.readTree("{\"Network\":{\"@Lang\":\"LAD_CLASSIC\",\"@NetPos\":\"1\",\"@RefID\":\"1\"}}"));
        packet.addressBookList = new ArrayList<>();
        packet.addressBookList.add(new S7AddressList(fb) {
            @Override public String fetchName() { return "XCUT"; }
            @Override public int fetchDBNum() { return 3; }
            @Override public ArrayList<JsonNode> getJsonValues() { return documents; }
        });
        packet.addressBookFinished = true;
        Session session = new Session(); session.ip = "program-block-test"; session.rootObject = packet;
        SessionManager manager = new SessionManager(null); manager.sessions.put(session.ip, session);
        Properties previous = PropUtils.properties;
        Path output = null;
        try {
            PropUtils.properties = new Properties();
            manager.cleanupDBList(false);
            check(session.programNodes.size() == 1, "FB definition reaches programNodes");
            ProgramNode parsed = session.programNodes.get(0);
            check("FB".equals(parsed.blockType) && parsed.blockNumber == 3 && parsed.networks.size() == 1,
                  "FB type, block number, and networks survive parsing");
            check(session.dbList.isEmpty(), "FB interface is not exported as a data block");
            ProgramNode caller = ProgramNodeParser.parse(Arrays.asList(
                mapper.readTree("{\"IdentContainer\":{\"Ident\":[{\"@RefId\":\"211\",\"@Name\":\"XCUT\",\"Access\":{\"FBBlock\":{\"@BlockNumber\":\"3\",\"@BlockType\":\"FB\",\"@RId\":\"0x93000003\"}}},{\"@RefId\":\"218\",\"@Name\":\"XC\",\"Access\":{\"AufDBBlock\":{\"@BlockNumber\":\"191\",\"@BlockType\":\"DB\",\"@RId\":\"0x93000003\"}}},{\"@RefId\":\"219\",\"@Name\":\"XC2\",\"Access\":{\"AufDBBlock\":{\"@BlockNumber\":\"192\",\"@BlockType\":\"DB\",\"@RId\":\"0x93000003\"}}}]}}"),
                mapper.readTree("{\"Network\":{\"@Lang\":\"LAD_CLASSIC\",\"@NetPos\":\"1\",\"@RefID\":\"1\",\"FlgNet\":{\"Parts\":{\"CRef\":[{\"@UId\":\"22\",\"CodeBlock\":{\"@RefId\":\"211\"},\"Instance\":{\"@RefId\":\"218\"}},{\"@UId\":\"23\",\"CodeBlock\":{\"@RefId\":\"211\"},\"Instance\":{\"@RefId\":\"219\"}},{\"@UId\":\"24\",\"CodeBlock\":{\"@RefId\":\"211\"}},{\"@UId\":\"25\",\"CodeBlock\":{\"@RefId\":\"211\"},\"Instance\":{\"@RefId\":\"missing\"}}]}}}}")
            ), "Caller", 1, 0x8a130001L);
            ProgramNode.Element call = caller.networks.get(0).elements.get("22");
            check("FB".equals(call.calleeBlockType), "FB call type retained from its symbol before body resolution");
            ProgramNodeParser.resolveCalls(Arrays.asList(caller, parsed));
            check(call.calleeResolved && "FB".equals(call.calleeBlockType), "Resolved FB call retains its type for visualization");
            check(Integer.valueOf(191).equals(call.instanceDbNumber) && "XC".equals(call.instanceName)
                  && "218".equals(call.instanceSymbolRefId), "FB call retains its own DB191 instance reference");
            check(Integer.valueOf(192).equals(caller.networks.get(0).elements.get("23").instanceDbNumber),
                  "Two calls to one FB keep different instance DBs");
            check(caller.networks.get(0).elements.get("24").instanceDbNumber == null,
                  "A call without an instance must not inherit another call's DB");
            check(caller.networks.get(0).issues.contains("Unresolved instance reference missing"),
                  "Missing instance symbols remain explicit diagnostics");
            session.updateProgramNodes(new ArrayList<>(Arrays.asList(caller, parsed)));
            com.google.gson.JsonObject exportedCall = new com.google.gson.Gson().toJsonTree(session.getMachineData())
                .getAsJsonObject().getAsJsonArray("programNodes").get(0).getAsJsonObject()
                .getAsJsonArray("networks").get(0).getAsJsonObject().getAsJsonObject("elements").getAsJsonObject("22");
            check(exportedCall.get("instanceDbNumber").getAsInt() == 191
                  && exportedCall.get("instanceName").getAsString().equals("XC"),
                  "Machine data exports the per-call FB data instance");
            Field path = ProgramRawDump.class.getDeclaredField("path"); path.setAccessible(true);
            try (ProgramRawDump disabled = new ProgramRawDump("disabled")) {
                check(path.get(disabled) == null, "Raw dumping stays off when unset");
            }
            PropUtils.properties.setProperty("dump-raw-program", "true");
            try (ProgramRawDump dump = new ProgramRawDump("block-label-test")) {
                output = (Path) path.get(dump);
                dump.writeProgram(documents, "XCUT", 3, fb.getRelationId());
                dump.writeProgram(documents, "Caller", 3, fc.getRelationId());
                dump.writeProgram(documents, "Main", 1, ob.getRelationId());
            }
            String text = new String(Files.readAllBytes(output), StandardCharsets.UTF_8);
            for (String kind : Arrays.asList("FB", "FC", "OB")) {
                check(text.contains("------------ " + kind + ":"), kind + " source heading");
                check(text.contains("RAW NETWORK BEGIN: " + kind + "="), kind + " network heading");
            }
        } finally {
            PropUtils.properties = previous;
            if (output != null) Files.deleteIfExists(output);
        }
        System.out.println("FB discovery, instance DB separation, program parsing, raw-dump switch and block labels passed");
    }
}
