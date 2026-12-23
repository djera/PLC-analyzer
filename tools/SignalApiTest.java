import java.io.*;
import java.lang.reflect.*;
import java.lang.management.ManagementFactory;
import java.lang.management.ThreadInfo;
import java.lang.management.MonitorInfo;
import java.nio.charset.StandardCharsets;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.*;
import java.util.HexFormat;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;
import djera.analyzer.program.elements.Element;
import djera.analyzer.program.elements.TickResult;
import djera.analyzer.program.elements.instructions.CoilSdElement;
import djera.analyzer.program.elements.instructions.CoilSfElement;
import djera.analyzer.program.elements.instructions.CoilSpElement;
import javax.servlet.*;
import javax.servlet.http.*;
import javax.xml.parsers.DocumentBuilderFactory;
import com.google.gson.*;
import djera.analyzer.models.*;
import djera.analyzer.PLCS7PlusConn;
import djera.analyzer.drive.LenzeSnapshot;
import java.util.concurrent.Semaphore;
import java.lang.ref.Reference;
import djera.control.dbstorage.SessionStore;
import djera.analyzer.helpers.ProgramRawDump;
import djera.analyzer.program.LadderRenderer;
import djera.analyzer.program.StlNormalizer;
import djera.analyzer.program.SclNormalizer;
import djera.analyzer.program.elements.ElementRegistry;
import djera.analyzer.helpers.ProgramNodeParser;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import djera.control.http.ApiServlet;
import djera.session.manager.*;

public final class SignalApiTest {
    private static final Gson GSON = new GsonBuilder().serializeNulls().create();
    private static void check(boolean condition, String message) { if (!condition) throw new AssertionError(message); }

    public static void main(String[] args) throws Exception {
        if (args.length > 0 && args[0].equals("iec-timer-captures")) {
            System.out.print(GSON.toJson(iecTimerCaptures())); return;
        }
        if (args.length > 0 && args[0].equals("poll-timing")) {
            pollingTimings(); batchedMultiTrace();
            System.out.println("Polling correlation, queue/read/decode timings, errors and batching passed"); return;
        }

        if (args.length > 0 && args[0].equals("fu-api")) {
            Map<String, Object> snapshot = new LinkedHashMap<>();
            snapshot.put("ip", "127.0.0.1"); snapshot.put("profile", "9400-gci");
            snapshot.put("requestId", "fu-test"); snapshot.put("ok", true);
            snapshot.put("values", Arrays.asList(Collections.singletonMap("rawHex", "01000000")));
            snapshot.put("snapshotId", "saved-snapshot");
            AtomicLong calls = new AtomicLong();
            ApiServlet servlet = new ApiServlet(() -> null, capture -> {
                check(capture.parameters.equals(Arrays.asList("183:0", "168:0")), "Selected parameters forwarded unchanged");
                calls.incrementAndGet(); return snapshot;
            });
            String payload = "{\"ip\":\"127.0.0.1\",\"profile\":\"9400-gci\",\"requestId\":\"fu-test\",\"parameters\":[\"183:0\",\"168:0\"]}";
            Exchange result = call(servlet, "/fuSnapshot", payload);
            JsonObject body = result.json();
            check(result.status == 200 && calls.get() == 1, "FU endpoint works without a PLC session manager");
            check(body.size() == 3 && !body.has("identifier"), "Response contains only ip, profile and data");
            check(body.get("ip").getAsString().equals("127.0.0.1") && body.get("profile").getAsString().equals("9400-gci"), "Response identifies drive");
            check(body.get("data").equals(GSON.toJsonTree(snapshot)), "HTTP retains the complete WebSocket snapshot data");
            for (String invalid : Arrays.asList("null", "{", "{}", payload.replace("9400-gci", "unsupported"), payload.replace("183:0", "99999:0")))
                check(call(servlet, "/fuSnapshot", invalid).status == 400, "Invalid FU request rejected before reading");
            Field field = ApiServlet.class.getDeclaredField("fuReads"); field.setAccessible(true);
            Semaphore permits = (Semaphore)field.get(servlet); permits.acquire(2);
            try { check(call(servlet, "/fuSnapshot", payload).status == 503, "Concurrent drive reads are bounded"); }
            finally { permits.release(2); }
            check(calls.get() == 1, "Rejected requests never read a drive");
            check(call(servlet, "/fuSnapshot", payload).status == 200, "Capacity remains usable after rejection");
            Method get = ApiServlet.class.getDeclaredMethod("doGet", HttpServletRequest.class, HttpServletResponse.class);
            get.setAccessible(true);
            for (String profile : Arrays.asList("9400-gci", "i550-gci")) {
                Exchange catalog = new Exchange("/fuParameters", "", Collections.singletonMap("profile", profile));
                get.invoke(servlet, catalog.request, catalog.response);
                check(catalog.status == 200 && catalog.json().get("data").equals(GSON.toJsonTree(LenzeSnapshot.parameters(profile))), "Complete FU parameter catalog returned");
            }
            System.out.println("FU API payload, snapshot parity, validation, catalog and capacity tests passed"); return;
        }
        if (args.length > 0 && args[0].equals("scl-normalize")) {
            JsonObject input = JsonParser.parseReader(new InputStreamReader(System.in, StandardCharsets.UTF_8)).getAsJsonObject();
            ProgramNode program = GSON.fromJson(input.get("program"), ProgramNode.class);
            ProgramNode.Network network = program.networks.get(0);
            SclNormalizer.normalize(program, network, new ObjectMapper().readTree(input.get("source").toString()));
            resolvePreservingScl(program);
            resolvePreservingScl(program); // Repeated interface resolution must also preserve normalized code.
            System.out.print(GSON.toJson(program)); return;
        }

        if (args.length > 0 && args[0].equals("machine-cache")) {
            Session session = new Session();
            ProgramNode program = new ProgramNode(); program.name = "Original";
            session.updateProgramNodes(new ArrayList<>(Arrays.asList(program)));
            Map<String, Object> first = session.getMachineData();
            Map<String, Object> second = session.getMachineData();
            check(first.get("programNodes") == second.get("programNodes"), "reuse block definitions");
            check(first.get("signalWriters") == second.get("signalWriters"), "reuse writer export");
            session.ip = "changed"; session.connected = true;
            check("changed".equals(session.getMachineData().get("ip")), "live metadata not cached");
            check(first.get("programNodes") == session.getMachineData().get("programNodes"), "live status does not rebuild definitions");
            session.updateProgramNodes(new ArrayList<>(Arrays.asList(program)));
            Map<String, Object> replaced = session.getMachineData();
            check(first.get("programNodes") != replaced.get("programNodes"), "program publication invalidates");
            session.updateHashMap(new HashMap<>());
            Map<String, Object> rebuilt = session.getMachineData();
            check(replaced.get("programNodes") != rebuilt.get("programNodes"), "address publication invalidates");
            session.updateDbList(new ArrayList<>());
            Map<String, Object> dbRebuilt = session.getMachineData();
            check(rebuilt.get("programNodes") != dbRebuilt.get("programNodes"), "DB publication invalidates");
            List<CompletableFuture<Map<String, Object>>> concurrent = new ArrayList<>();
            session.updateProgramNodes(new ArrayList<>(Arrays.asList(program)));
            for (int i = 0; i < 8; i++) concurrent.add(CompletableFuture.supplyAsync(session::getMachineData));
            Object shared = concurrent.get(0).get(5, TimeUnit.SECONDS).get("programNodes");
            for (CompletableFuture<Map<String, Object>> future : concurrent)
                check(future.get(5, TimeUnit.SECONDS).get("programNodes") == shared, "concurrent callers share one build");
            Field cached = Session.class.getDeclaredField("machineDefinitions"); cached.setAccessible(true);
            ((Reference<?>)cached.get(session)).clear();
            Object reclaimed = session.getMachineData().get("programNodes");
            check(reclaimed != shared, "Reclaimed export is rebuilt from retained discovery definitions");
            check(reclaimed == session.getMachineData().get("programNodes"), "Rebuilt export is cached again");
            Field building = Session.class.getDeclaredField("buildingMachineDefinitions"); building.setAccessible(true);
            check(building.get(session) == null, "Completed exports have no strong in-flight cache reference");
            System.out.println("Machine definition cache reuse, invalidation and concurrent sharing passed"); return;
        }

        if (args.length > 0 && args[0].equals("fc-projection")) {
            JsonObject input = JsonParser.parseReader(new InputStreamReader(System.in, StandardCharsets.UTF_8)).getAsJsonObject();
            Session session = new Session();
            for (JsonElement program : input.getAsJsonArray("programs")) session.programNodes.add(GSON.fromJson(program, ProgramNode.class));
            String before = GSON.toJson(session.programNodes);
            JsonObject result = ProgramCallContext.open(session, input.getAsJsonArray("callPath"));
            check(before.equals(GSON.toJson(session.programNodes)), "call projection must not mutate templates");
            System.out.print(GSON.toJson(result)); return;
        }

        if (args.length > 0 && args[0].equals("retained-db")) {
            retainedDb(); System.out.println("DB97 HW_IO discovery, retained and volatile member routing, inheritance and standard/direct regressions passed"); return;
        }
        if (args.length > 0 && args[0].equals("stl-identities")) {
            ProgramNode program = new ProgramNode(); program.name = "FB5"; program.blockNumber = 5; program.relationId = 2316500005L;
            String[] refs = {"raw", "last", "difference"};
            for (String ref : refs) {
                ProgramNode.Symbol symbol = new ProgramNode.Symbol(); symbol.refId = ref; symbol.name = "#" + ref; symbol.type = "Real";
                symbol.scope = "Local"; symbol.declaredName = ref; symbol.interfacePath.add("Static"); symbol.interfacePath.add(ref);
                symbol.memAddress = "bound-instance-" + ref; symbol.bindingStatus = "instance-bound"; program.symbols.put(ref, symbol);
            }
            ProgramNode.Symbol original = program.symbols.get("last");
            ProgramNode.Network network = new ProgramNode.Network(); network.language = "STL"; network.refId = "net"; network.position = 1; program.networks.add(network);
            JsonNode statements = new ObjectMapper().readTree("{\"Statement\":[{\"@UId\":\"1\",\"Token\":{\"@DispName\":\"L\"},\"OpdAccess\":{\"@RefId\":\"raw\"}},{\"@UId\":\"2\",\"Token\":{\"@DispName\":\"L\"},\"OpdAccess\":{\"@RefId\":\"last\"}},{\"@UId\":\"3\",\"Token\":{\"@DispName\":\"-R\"}},{\"@UId\":\"4\",\"Token\":{\"@DispName\":\"T\"},\"OpdAccess\":{\"@RefId\":\"difference\"}}]}");
            StlNormalizer.normalize(program, network, statements); ProgramNodeParser.resolveCalls(Collections.singletonList(program));
            check(program.symbols.get("last") == original && original.memAddress.equals("bound-instance-last")
                && original.interfacePath.equals(Arrays.asList("Static", "last")), "existing instance-bound identity retained");
            List<SignalExplorer.Reference> writers = SignalExplorer.index(Arrays.asList(program)).get("bound-instance-difference");
            check(writers.size() == 1 && writers.get(0).elementId.equals("stl:4"), "normalized assignment indexed");
            Set<String> dependencies = SignalExplorer.dependencies(writers);
            check(dependencies.contains("bound-instance-raw") && dependencies.contains("bound-instance-last"), "existing dependency walker finds STL inputs");
            Session session = new Session(); session.programNodes.add(program);
            JsonObject trace = GSON.toJsonTree(session.getMachineData()).getAsJsonObject().getAsJsonArray("programNodes").get(0).getAsJsonObject().getAsJsonObject("localTrace");
            check(trace.getAsJsonObject("localValues").size() == 0 && trace.get("evaluationStatus").getAsString().equals("requires_control_flow_evaluation"), "no assumed local zeros exported as STL results");
            System.out.println("STL identity, instance binding, indexing and value separation tests passed"); return;
        }
        if (args.length > 0 && args[0].equals("stl-normalize")) {
            JsonObject input = JsonParser.parseReader(new InputStreamReader(System.in, StandardCharsets.UTF_8)).getAsJsonObject();
            ArrayList<JsonNode> documents = new ArrayList<>(); ObjectMapper mapper = new ObjectMapper();
            for (JsonElement item : input.getAsJsonArray("documents")) documents.add(mapper.readTree(item.toString()));
            ProgramNode program = ProgramNodeParser.parse(documents, input.get("name").getAsString(), input.get("blockNumber").getAsInt(), input.get("relationId").getAsLong());
            resolvePreservingScl(program);
            System.out.print(GSON.toJson(program)); return;
        }
        if (args.length > 0 && args[0].equals("stl-text")) {
            JsonArray input = JsonParser.parseReader(new InputStreamReader(System.in, StandardCharsets.UTF_8)).getAsJsonArray();
            ArrayList<JsonNode> documents = new ArrayList<>(); ObjectMapper mapper = new ObjectMapper();
            for (JsonElement item : input) documents.add(mapper.readTree(item.toString()));
            ProgramNode program = ProgramNodeParser.parse(documents, "STL test", 83, 83);
            System.out.print(GSON.toJson(program)); return;
        }
        if (args.length > 0 && args[0].equals("indirect-bind")) {
            JsonObject input = JsonParser.parseReader(new InputStreamReader(System.in, StandardCharsets.UTF_8)).getAsJsonObject();
            ProgramNode program = GSON.fromJson(input.get("program"), ProgramNode.class);
            List<DataBlock> blocks = new ArrayList<>(); List<DBValue> values = new ArrayList<>();
            for (JsonElement item : input.getAsJsonArray("blocks")) {
                DataBlock block = GSON.fromJson(item, DataBlock.class); blocks.add(block);
                DBValue root = new DBValue(); root.children = block.values; values.addAll(DBValue.flattenChildren(root));
            }
            ProgramNodeParser.bindAddresses(program, values, blocks);
            String first = GSON.toJson(program);
            ProgramNodeParser.bindAddresses(program, values, blocks);
            check(first.equals(GSON.toJson(program)), "indirect binding is idempotent");
            JsonObject result = new JsonObject(); result.add("program", GSON.toJsonTree(program));
            List<SignalExplorer.Reference> writers = SignalExplorer.index(Arrays.asList(program)).get(input.get("target").getAsString());
            result.add("dependencies", GSON.toJsonTree(writers == null ? Collections.emptyList() : SignalExplorer.dependencies(writers)));
            System.out.print(result); return;
        }
        if (args.length > 0 && args[0].equals("packed-timer-symbols")) {
            timerInspection(); System.out.println("Packed timer member root export and writer binding passed"); return;
        }
        if (args.length > 0 && args[0].equals("s5-backtrace")) {
            JsonObject input = JsonParser.parseReader(new InputStreamReader(System.in, StandardCharsets.UTF_8)).getAsJsonObject();
            List<ProgramNode> programs = new ArrayList<>();
            for (JsonElement item : input.getAsJsonArray("programs")) programs.add(GSON.fromJson(item, ProgramNode.class));
            Map<String, List<SignalExplorer.Reference>> index = SignalExplorer.index(programs);
            List<SignalExplorer.Reference> expanded = SignalExplorer.withTimerWriters(index.get(input.get("address").getAsString()), index);
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("writers", expanded); payload.put("ip", "test"); payload.put("memAddress", input.get("address").getAsString());
            payload.put("readings", new JsonObject()); payload.put("connected", false); payload.put("capturedAt", 10000L);
            JsonObject result = new JsonObject(); result.add("dependencies", GSON.toJsonTree(SignalExplorer.dependencies(expanded)));
            result.add("trace", SignalExplorer.render(payload)); System.out.print(result); return;
        }
        if (args.length > 0 && args[0].equals("timer-pin-wiring")) {
            String json = "{\"Network\":{\"@Lang\":\"LAD_CLASSIC\",\"FlgNet\":{\"Parts\":{\"Part\":[{\"@Gate\":\"Contact\",\"@UId\":\"1\"},{\"@Gate\":\"Sd\",\"@UId\":\"2\"},{\"@Gate\":\"NContact\",\"@UId\":\"3\"},{\"@Gate\":\"Coil\",\"@UId\":\"4\"}]},\"Wires\":{\"Wire\":[{\"@UId\":\"p\",\"Powerrail\":\"\",\"PCon\":{\"@UId\":\"1\",\"@PinName\":\"in\"}},{\"@UId\":\"s\",\"PCon\":[{\"@UId\":\"1\",\"@PinName\":\"out\"},{\"@UId\":\"2\",\"@PinName\":\"s\"}]},{\"@UId\":\"q\",\"PCon\":[{\"@UId\":\"2\",\"@PinName\":\"q\"},{\"@UId\":\"3\",\"@PinName\":\"pre\"}]},{\"@UId\":\"n\",\"PCon\":[{\"@UId\":\"3\",\"@PinName\":\"out\"},{\"@UId\":\"4\",\"@PinName\":\"in\"}]}]}}}}";
            ProgramNode program = ProgramNodeParser.parse(Collections.singletonList(new ObjectMapper().readTree(json)), "wiring", 1, 1);
            ProgramNode.Network network = program.networks.get(0);
            check(network.elements.get("2").incoming.stream().anyMatch(edge -> edge.fromElementId.equals("1") && edge.toPin.equals("in")), "s connects to timer start");
            check(network.elements.get("3").incoming.stream().anyMatch(edge -> edge.fromElementId.equals("2") && edge.fromPin.equals("Q") && edge.toPin.equals("in")), "q connects to NContact pre");
            check(network.elements.get("4").incoming.stream().anyMatch(edge -> edge.fromElementId.equals("3")), "downstream branch retained");
            System.out.println("Timer S Q and NContact pre wiring tests passed"); return;
        }
        if (args.length > 0 && args[0].equals("recent-gate-audit")) {
            JsonObject examples = JsonParser.parseReader(new InputStreamReader(System.in, StandardCharsets.UTF_8)).getAsJsonObject();
            ObjectMapper mapper = new ObjectMapper();
            for (Map.Entry<String, JsonElement> example : examples.entrySet()) {
                JsonObject source = example.getValue().getAsJsonObject();
                ProgramNode program = ProgramNodeParser.parse(Collections.singletonList(mapper.readTree(source.get("document").toString())), "audit", 1, 1);
                String id = source.getAsJsonObject("gate").get("@UId").getAsString();
                ProgramNode.Network network = program.networks.stream().filter(n -> n.elements.containsKey(id)).findFirst().get();
                ProgramNode.Element element = network.elements.get(id);
                check(element.kind != ProgramNode.ElementKind.UNKNOWN, "known gate " + example.getKey());
                for (ProgramNode.Wire wire : network.wires) for (ProgramNode.Pin pin : wire.pins) {
                    if (pin.kind == ProgramNode.PinKind.ELEMENT && pin.nodeId.equals(id))
                        check(element.pinDirections.containsKey(pin.name) || pin.name.equals("in") || pin.name.equals("out"),
                            "discovered pin not defined: " + example.getKey() + " " + pin.name);
                }
                check(!element.incoming.isEmpty(), "power reaches " + example.getKey());
                System.out.println(example.getKey() + " pins=" + element.pinDirections.keySet() + " incoming=" + element.incoming.size() + " outgoing=" + element.outgoing.size());
            }
            return;
        }
        if (args.length > 0 && args[0].equals("shift-right")) {
            ObjectMapper mapper = new ObjectMapper(); ObjectNode document = mapper.createObjectNode();
            ObjectNode network = document.putObject("Network"); network.put("@Lang", "LAD_CLASSIC");
            network.putObject("FlgNet").putObject("Parts").putObject("Part").put("@Gate", "Shr").put("@UId", "shift");
            ProgramNode.Element parsed = ProgramNodeParser.parse(Collections.singletonList(document), "test", 1, 1).networks.get(0).elements.get("shift");
            check(parsed.instruction.equals("SHR") && parsed.logicImplemented && parsed.powerInputs.contains("EN"), "Shr gate alias");
            Element shift = ElementRegistry.create("Shr"); shift.outputs.get("OUT").type = "WORD";
            shift.setInput("EN", true); shift.setInput("IN", 32768); shift.setInput("N", 1);
            check(shift.tick().status == TickResult.Status.OK && shift.getOutput("OUT").toString().equals("16384"), "runtime shift");
            shift.setInput("EN", false); shift.setInput("IN", 0); shift.tick();
            check(shift.getOutput("OUT").toString().equals("16384"), "disabled shift retains output");
            System.out.println("Shr parser and runtime tests passed"); return;
        }
        if (args.length > 0 && args[0].equals("pulse-timer")) {
            pulseTimer(); System.out.println("Sp gate and pulse timer tests passed"); return;
        }
        if (args.length > 0 && args[0].equals("string-move")) {
            stringMove(); System.out.println("S_Move parser, binding and runtime tests passed"); return;
        }
        if (args.length > 0 && args[0].equals("legacy-instructions")) {
            legacyInstructions(); System.out.println("SD SF NContact parser and runtime tests passed"); return;
        }
        if (args.length > 0 && args[0].equals("observation-batches")) {
            observationBatches(); System.out.println("Balanced observation batches, cycling, response mapping and selection changes passed"); return;
        }
        if (args.length > 0 && args[0].equals("rejected-observation")) {
            rejectedObservation(); System.out.println("Rejected observation isolation and removal tests passed"); return;
        }
        if (args.length > 0 && args[0].equals("plc-read-error")) {
            plcReadError(); System.out.println("Captured Invalid meta type surfaces on Peek and API reads without value decoding, batching or reconnecting passed"); return;
        }
        if (args.length > 0 && args[0].equals("optimized-instance-prefix")) {
            optimizedInstancePrefix(); System.out.println("Generic optimized instance headers, captured whole-DB Peek and unchanged raw payload passed"); return;
        }
        if (args.length > 0 && args[0].equals("native-arrays")) {
            nativeArrays(); System.out.println("Captured REAL array Peek, native numeric arrays, signed values, STRING compatibility and count validation passed"); return;
        }
        if (args.length > 0 && args[0].equals("discovery-layout")) {
            discoveryLayout(); System.out.println("Discovery-time optimized layout, member addresses and cached inspection precedence passed"); return;
        }
        if (args.length > 0 && args[0].equals("counted-packed")) {
            countedPacked(); System.out.println("Count2Present parsing, packed flags and captured nested board arrays passed"); return;
        }
        if (args.length > 0 && args[0].equals("dtl")) {
            dtlReadings(); System.out.println("DTL RID discovery, packed layouts, nanosecond date strings and invalid readings passed"); return;
        }
        if (args.length > 0 && args[0].equals("usint-array")) {
            usintArray(); System.out.println("USINT structure array discovery, named lookup and fresh acquisition passed"); return;
        }
        if (args.length > 0 && args[0].equals("batched-multi-trace")) {
            batchedMultiTrace(); System.out.println("Multi-trace configured batches, aggregate results, per-signal errors, cancellation and failures passed"); return;
        }
        if (args.length > 0 && args[0].equals("named-batch")) {
            namedBatch(); System.out.println("Named multi-trace lookup, readings, aliases, validation and cancellation passed"); return;
        }
        if (args.length > 0 && args[0].equals("packed-batch")) {
            packedBatch(); System.out.println("Packed batch tests passed"); return;
        }
        if (args.length > 0 && args[0].equals("machine-export-concurrency")) {
            JsonObject input = JsonParser.parseReader(new InputStreamReader(System.in, StandardCharsets.UTF_8)).getAsJsonObject();
            Session session = new Session(); session.connected = true;
            ProgramNode program = GSON.fromJson(input.get("program"), ProgramNode.class);
            for (int i = 0; i < 500; i++) session.programNodes.add(program);
            CompletableFuture<Map<String, Object>> export = new CompletableFuture<>();
            Thread thread = new Thread(() -> {
                try { export.complete(session.getMachineData()); }
                catch (Throwable failure) { export.completeExceptionally(failure); }
            }, "machine-export-test");
            thread.start();
            boolean observed = false;
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
            while (!export.isDone() && System.nanoTime() < deadline) {
                ThreadInfo info = ManagementFactory.getThreadMXBean().getThreadInfo(new long[]{thread.getId()}, true, false)[0];
                if (info != null && Arrays.stream(info.getStackTrace()).anyMatch(frame -> frame.getClassName().equals(SignalExplorer.class.getName()))) {
                    for (MonitorInfo monitor : info.getLockedMonitors())
                        check(monitor.getIdentityHashCode() != System.identityHashCode(session), "block export must not hold session monitor");
                    observed = true; break;
                }
                Thread.yield();
            }
            check(observed, "observed ladder export in progress");
            DBValue signal = new DBValue(); signal.memAddress = "test"; signal.readable = true;
            signal.type = DBValue.DBValueType.BOOL; signal.lid = new long[]{1};
            CompletableFuture.runAsync(() -> {
                CompletableFuture<Object> read = session.readSignals(new ArrayList<>(Arrays.asList(signal)));
                check(session.beginSignalRead().get(0) == signal, "queued read starts during export");
                session.finishSignalRead(response(true), null);
                check(read.isDone() && !read.isCompletedExceptionally(), "read response completes during export");
            }).get(2, TimeUnit.SECONDS);
            check(export.get(30, TimeUnit.SECONDS).containsKey("programNodes"), "export completes normally");
            Session ready = new Session() {
                @Override public Map<String, Object> getMachineData() { throw new AssertionError("readiness must not build an export"); }
            };
            ready.rootObject = response(); ready.rootObject.addressBookCompiled = true;
            Method wait = ApiServlet.class.getDeclaredMethod("waitForAddressBook", Session.class, long.class);
            wait.setAccessible(true);
            check((Boolean) wait.invoke(new ApiServlet(() -> null), ready, 100L), "readiness polling bypasses full export");
            System.out.println("Machine export concurrency tests passed"); return;
        }
        if (args.length > 0 && args[0].equals("restore-discovery")) {
            restoreDiscovery();
            System.out.println("Saved discovery restores programs, bindings, writers and readiness before export"); return;
        }
        if (args.length > 0 && args[0].equals("restored-writers")) {
            JsonObject input = JsonParser.parseReader(new InputStreamReader(System.in, StandardCharsets.UTF_8)).getAsJsonObject();
            Session session = new Session();
            session.programNodes.add(GSON.fromJson(input.get("program"), ProgramNode.class));
            Field field = Session.class.getDeclaredField("signalWriters"); field.setAccessible(true); field.set(session, null);
            Map<String, Object> result = session.getMachineData();
            check(field.get(session) != null, "restored transient writer index rebuilt");
            System.out.print(GSON.toJson(result)); return;
        }
        if (args.length > 0 && args[0].equals("machine-locals")) {
            JsonObject input = JsonParser.parseReader(new InputStreamReader(System.in, StandardCharsets.UTF_8)).getAsJsonObject();
            Session session = new Session();
            session.programNodes.add(GSON.fromJson(input.get("program"), ProgramNode.class));
            System.out.print(GSON.toJson(session.getMachineData()));
            return;
        }
        if (args.length > 0 && (args[0].equals("snapshot") || args[0].equals("dependencies"))) {
            JsonObject input = JsonParser.parseReader(new InputStreamReader(System.in, StandardCharsets.UTF_8)).getAsJsonObject();
            if (args[0].equals("dependencies")) {
                ProgramNode program = GSON.fromJson(input.get("program"), ProgramNode.class);
                System.out.print(GSON.toJson(SignalExplorer.dependencies(SignalExplorer.index(Arrays.asList(program)).get(input.get("address").getAsString()))));
            } else System.out.print(GSON.toJson(LadderRenderer.captureSnapshot(input.getAsJsonObject("program"), input.getAsJsonObject("network"),
                input.getAsJsonArray("writerIds"), input.getAsJsonObject("readings"), input.get("connected").getAsBoolean(), input.get("capturedAt").getAsDouble())));
            return;
        }
        if (args.length > 1 && args[0].equals("hardware-dump")) {
            byte[] data = java.nio.file.Files.readAllBytes(java.nio.file.Paths.get(args[1]));
            testHardware(data);
            return;
        }
        if (args.length > 0 && args[0].equals("devices")) {
            testDevices();
            System.out.println("Device collection tests passed");
            return;
        }
        if (args.length > 0 && args[0].equals("render")) {
            JsonObject input = JsonParser.parseReader(new InputStreamReader(System.in, StandardCharsets.UTF_8)).getAsJsonObject();
            JsonObject program = input.getAsJsonObject("program"), network = input.getAsJsonObject("network");
            JsonObject originalReadings = input.getAsJsonObject("readings").deepCopy();
            JsonObject snapshot = LadderRenderer.captureSnapshot(program, network, input.getAsJsonArray("writerIds"),
                input.getAsJsonObject("readings"), input.get("connected").getAsBoolean(), input.get("capturedAt").getAsDouble());
            String svg = LadderRenderer.renderSvg(program, network, snapshot);
            DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(new ByteArrayInputStream(svg.getBytes(StandardCharsets.UTF_8)));
            JsonObject result = new JsonObject(); result.add("layout", LadderRenderer.layoutNetwork(network));
            result.add("snapshot", snapshot); result.addProperty("svg", svg);
            result.add("scene", LadderRenderer.scene(program, network));
            check(originalReadings.equals(input.getAsJsonObject("readings")), "Snapshot rendering must not mutate captured readings");
            System.out.print(GSON.toJson(result));
            return;
        }
        if (args.length > 0 && args[0].equals("formula")) {
            JsonObject input = JsonParser.parseReader(new InputStreamReader(System.in, StandardCharsets.UTF_8)).getAsJsonObject();
            System.out.print(GSON.toJson(LadderRenderer.calculateEquation(input.get("equation").getAsString(), input.getAsJsonObject("inputs"), input.get("type").getAsString())));
            return;
        }
        if (args.length > 0 && args[0].equals("assignment")) {
            JsonObject input = JsonParser.parseReader(new InputStreamReader(System.in, StandardCharsets.UTF_8)).getAsJsonObject();
            System.out.print(GSON.toJson(LadderRenderer.calculateAssignment(input.get("instruction").getAsString(), input.getAsJsonObject("values"), input.get("type").getAsString())));
            return;
        }
        if (args.length > 0 && args[0].equals("typed-or")) {
            JsonObject input = JsonParser.parseReader(new InputStreamReader(System.in, StandardCharsets.UTF_8)).getAsJsonObject();
            System.out.print(GSON.toJson(LadderRenderer.calculateOr(input.getAsJsonObject("inputs"), input.get("type").getAsString(), input.get("count").getAsDouble())));
            return;
        }
        testDevices();
        gateAliases();
        apiAndQueue();
        timerInspection();
        optimizedDB123();
        optimizedDB63();
        System.out.println("Signal API and queue tests passed");
    }

    private static JsonArray sclExecution(ProgramNode program) {
        JsonArray result = new JsonArray();
        for (ProgramNode.Network network : program.networks) if ("SCL".equals(network.language)) {
            JsonObject state = new JsonObject(), bindings = new JsonObject();
            state.addProperty("networkRefId", network.refId);
            for (ProgramNode.Element element : network.elements.values())
                bindings.add(element.id, GSON.toJsonTree(element.operandRefs));
            state.add("operandRefs", bindings);
            state.add("executionOrder", GSON.toJsonTree(network.executionOrder));
            state.add("controlFlowEdges", GSON.toJsonTree(network.controlFlowEdges));
            result.add(state);
        }
        return result;
    }

    private static void resolvePreservingScl(ProgramNode program) {
        JsonArray before = sclExecution(program);
        ProgramNodeParser.resolveCalls(Collections.singletonList(program));
        check(before.equals(sclExecution(program)), "resolveCalls must preserve all SCL operands, execution order and control-flow edges");
    }

    private static void countBytes(ByteArrayOutputStream out, int value) {
        boolean started=false;
        for(int shift=28;shift>=0;shift-=7) {
            int digit=(value>>>shift)&127;
            if(digit!=0||started||shift==0) {out.write(digit|(shift>0?128:0));started=true;}
        }
    }

    private static S7CommPlusPacket parseCapturedArray(byte[] body) throws Exception {
        ByteArrayOutputStream packet=new ByteArrayOutputStream();
        int length=body.length-4+1;
        packet.write(new byte[]{0x72,3,(byte)(length>>>8),(byte)length,0});
        packet.write(body);
        return S7CommPlusPacket.parseS7CommPlus(packet.toByteArray());
    }

    private static void pulseTimer() throws Exception {
        ObjectMapper mapper = new ObjectMapper(); ObjectNode document = mapper.createObjectNode();
        ObjectNode network = document.putObject("Network"); network.put("@Lang", "LAD_CLASSIC");
        network.putObject("FlgNet").putObject("Parts").putObject("Part").put("@Gate", "Sp").put("@UId", "pulse");
        ProgramNode.Element parsed = ProgramNodeParser.parse(Collections.singletonList(document), "test", 1, 1).networks.get(0).elements.get("pulse");
        check(parsed.instruction.equals("SP") && parsed.logicImplemented && parsed.powerInputs.contains("in"), "Sp parsed with power pins");
        AtomicLong now = new AtomicLong(); Element timer = new CoilSpElement(now::get);
        timer.setInput("<Operand1>", 0x1001); timer.setInput("in", false); timer.tick();
        check(timer.getOutput("Q").equals(false), "initially inactive");
        timer.setInput("in", true); timer.tick(); check(timer.getOutput("Q").equals(true), "rising edge starts pulse");
        now.set(99); timer.tick(); check(timer.getOutput("Q").equals(true), "pulse runs before preset");
        now.set(100); timer.tick(); check(timer.getOutput("Q").equals(false), "pulse expires while input high");
        now.set(200); timer.tick(); check(timer.getOutput("Q").equals(false), "held input cannot restart pulse");
        timer.setInput("in", false); timer.tick(); timer.setInput("in", true); timer.tick();
        check(timer.getOutput("Q").equals(true), "next rising edge restarts pulse");
        now.set(210); timer.setInput("in", false); timer.tick();
        check(timer.getOutput("Q").equals(false), "falling input cancels pulse");
    }

    private static void stringMove() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        ObjectNode document = mapper.createObjectNode();
        ObjectNode network = document.putObject("Network"); network.put("@Lang", "LAD_CLASSIC");
        network.putObject("FlgNet").putObject("Parts").putObject("Part").put("@Gate", "S_Move").put("@UId", "test");
        ProgramNode.Element parsed = ProgramNodeParser.parse(Collections.singletonList(document), "test", 1, 1).networks.get(0).elements.get("test");
        check(parsed.kind == ProgramNode.ElementKind.FUNCTION && parsed.instruction.equals("S_MOVE") && parsed.logicImplemented,
            "S_Move exported alias resolves");
        Element move = ElementRegistry.create("S_Move"); move.setInput("EN", true); move.setInput("IN", "Hello world");
        move.outputs.get("OUT").type = "STRING[5]";
        check(move.tick().status == TickResult.Status.OK && move.getOutput("OUT").equals("Hello"), "copy truncated to destination capacity");
        move.setInput("IN", ""); move.tick(); check(move.getOutput("OUT").equals(""), "empty string copied");
        move.setInput("EN", false); move.setInput("IN", "new");
        check(move.tick().status == TickResult.Status.DISABLED && move.getOutput("OUT").equals(""), "disabled copy retains destination");
        ProgramNode program = new ProgramNode(); ProgramNode.Symbol symbol = new ProgramNode.Symbol();
        symbol.name = "DB.Label"; symbol.type = "String"; symbol.address = ""; program.symbols.put("text", symbol);
        DBValue value = new DBValue(); value.name = "Label"; value.type = DBValue.DBValueType.STRING; value.readable = true;
        value.memAddress = "8A0E0001-0001"; value.offset = "DB1.DBB0"; value.stringMaxLength = 5;
        DataBlock block = new DataBlock(1, "DB", new ArrayList<>(Arrays.asList(value)), 0x8a0e0001L);
        ProgramNodeParser.bindAddresses(program, Arrays.asList(value), Arrays.asList(block));
        check(value.memAddress.equals(symbol.memAddress) && symbol.stringMaxLength == 5, "STRING address and capacity binding");
    }

    private static void legacyInstructions() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        for (String gate : Arrays.asList("Sd", "Sf", "NContact")) {
            ObjectNode document = mapper.createObjectNode();
            ObjectNode network = document.putObject("Network"); network.put("@Lang", "LAD_CLASSIC");
            network.putObject("FlgNet").putObject("Parts").putObject("Part").put("@Gate", gate).put("@UId", "test");
            ProgramNode.Element parsed = ProgramNodeParser.parse(Collections.singletonList(document), gate, 1, 1).networks.get(0).elements.get("test");
            check(parsed.kind != ProgramNode.ElementKind.UNKNOWN && parsed.logicImplemented, "exported gate recognized: " + gate);
            check(parsed.powerInputs.contains("in") && parsed.powerOutputs.contains(gate.equals("NContact") ? "out" : "Q"), "power pins retained: " + gate);
            if (gate.equals("NContact")) check(parsed.kind == ProgramNode.ElementKind.CONTACT, "NContact contact classification");
        }
        Element n = ElementRegistry.create("NContact");
        for (boolean incoming : new boolean[]{false, true}) for (boolean before : new boolean[]{false, true}) for (boolean current : new boolean[]{false, true}) {
            n.setInput("in", incoming); n.setInput("<Operand1>", current); n.setInput("<Operand2>", before);
            check(n.tick().status == TickResult.Status.OK, "negative edge executed");
            check(n.getOutput("out").equals(incoming && before && !current), "falling edge truth table");
            check(n.getOutput("<Operand2>").equals(current), "edge memory updated");
        }
        AtomicLong clock = new AtomicLong();
        Element sd = new CoilSdElement(clock::get), sf = new CoilSfElement(clock::get);
        for (Element timer : Arrays.asList(sd, sf)) {
            timer.setInput("<Operand1>", 0x1001); timer.setInput("in", false); timer.tick();
            check(timer.getOutput("Q").equals(false), "timer starts inactive");
            timer.setInput("in", true); timer.tick();
        }
        check(sd.getOutput("Q").equals(false) && sf.getOutput("Q").equals(true), "on/off initial delay behavior");
        clock.set(99); sd.tick(); check(sd.getOutput("Q").equals(false), "SD waits for preset");
        clock.set(100); sd.tick(); check(sd.getOutput("Q").equals(true), "SD expires at S5TIME preset");
        sd.setInput("in", false); sd.tick(); check(sd.getOutput("Q").equals(false), "SD resets immediately");
        sf.setInput("in", false); sf.tick(); check(sf.getOutput("Q").equals(true), "SF holds on falling edge");
        clock.set(199); sf.tick(); check(sf.getOutput("Q").equals(true), "SF still waiting");
        clock.set(200); sf.tick(); check(sf.getOutput("Q").equals(false), "SF expires");
        sf.setInput("in", true); sf.tick(); sf.setInput("R", true); sf.tick();
        check(sf.getOutput("Q").equals(false) && sf.getOutput("BI").equals(0), "reset overrides active SF start and clears remaining time");
        sd.setInput("<Operand1>", 0x1a); check(sd.tick().status == TickResult.Status.INVALID_INPUT, "invalid S5TIME rejected");
    }

    private static void observationBatches() throws Exception {
        Method next = PLCS7PlusConn.class.getDeclaredMethod("nextObservationRead"); next.setAccessible(true);
        Method process = PLCS7PlusConn.class.getDeclaredMethod("processV3", S7CommPlusPacket.class); process.setAccessible(true);
        Field active = PLCS7PlusConn.class.getDeclaredField("activeObservationRead"); active.setAccessible(true);
        for (int count : new int[]{0, 1, 65, 66, 130, 131, 1000}) {
            Session session = new Session(); session.ip = "test-plc";
            ArrayList<DBValue> observed = new ArrayList<>(); HashMap<String, DBValue> flat = new HashMap<>();
            for (int i = 0; i < count; i++) {
                DBValue signal = new DBValue(); signal.name = "s" + i; signal.type = DBValue.DBValueType.BOOL;
                signal.relationId = 0x8a0e0001L; signal.lid = new long[]{i + 1}; signal.readable = true;
                signal.memAddress = DBValue.addressKey(signal.relationId, signal.lid);
                observed.add(signal); flat.put(signal.memAddress, signal);
            }
            session.updateHashMap(flat); session.updateObservingValues(observed);
            PLCS7PlusConn connection = new PLCS7PlusConn(session, "test", "127.0.0.1", (short)5);
            connection.setObservingItems(observed);
            int batches = count == 0 ? 1 : 1 + (count - 1) / PLCS7PlusConn.MAX_OBSERVATION_BATCH_SIZE;
            for (int cycle = 0; cycle < 2; cycle++) {
                Set<Long> seen = new HashSet<>(); int min = Integer.MAX_VALUE, max = 0;
                for (int b = 0; b < batches; b++) {
                    S7CommPlusPacket.ItemAddress[] addresses = (S7CommPlusPacket.ItemAddress[])next.invoke(connection);
                    check(addresses.length <= 65, "Observation request never exceeds configured limit");
                    min = Math.min(min, addresses.length); max = Math.max(max, addresses.length);
                    S7CommPlusPacket packet = parseCapturedArray(HexFormat.of().parseHex("320000054c0000000434010072030000"));
                    packet.requestData.put("retCode", new byte[]{0}); packet.rootObject = response().rootObject;
                    for (S7CommPlusPacket.ItemAddress address : addresses) {
                        check(seen.add(address.lids[0]), "Each signal is polled once per cycle");
                        packet.rootObject.add(new S7CommPlusPacket.Attribute(1, new S7CommPlusPacket.BoolValue(address.lids[0] % 2 == 0)));
                    }
                    active.set(connection, addresses); connection.connectionState = PLCS7PlusConn.ConnectionState.V3_GET_MULTIVARIABLE_SENT;
                    process.invoke(connection, packet);
                }
                check(seen.size() == count && max - min <= 1, "Balanced cycle covers every selected signal");
            }
            for (DBValue signal : observed)
                check(signal.actualValue.equals(Boolean.toString(signal.lid[0] % 2 == 0)), "Responses update the matching batch's addresses");
            if (count > 65) {
                session.updateObservingValues(new ArrayList<>(Arrays.asList(observed.get(count - 1))));
                connection.setObservingItems(session.observingList);
                S7CommPlusPacket.ItemAddress[] selected = (S7CommPlusPacket.ItemAddress[])next.invoke(connection);
                check(selected.length == 1 && selected[0].lids[0] == count, "Changed selection replaces previous batch cycle");
            }
            session.updateObservingValues(new ArrayList<>()); connection.setObservingItems(session.observingList);
            check(((S7CommPlusPacket.ItemAddress[])next.invoke(connection)).length == 0, "Empty selection stops monitoring reads");
        }
    }

    private static void rejectedObservation() throws Exception {
        Session session = new Session();
        ArrayList<DBValue> observed = new ArrayList<>(); HashMap<String, DBValue> index = new HashMap<>();
        for (int i = 1; i <= 3; i++) {
            DBValue value = new DBValue(); value.name = "signal" + i; value.type = DBValue.DBValueType.BOOL;
            value.relationId = 82; value.lid = new long[]{i}; value.readable = true;
            value.memAddress = DBValue.addressKey(82, value.lid); observed.add(value); index.put(value.memAddress, value);
        }
        session.updateHashMap(index); session.updateObservingValues(observed); session.recordingSession.rebuildReadAddresses();
        PLCS7PlusConn connection = new PLCS7PlusConn(session, "test", "127.0.0.1", (short)5);
        Method next = PLCS7PlusConn.class.getDeclaredMethod("nextObservationRead"); next.setAccessible(true);
        Field active = PLCS7PlusConn.class.getDeclaredField("activeObservationRead"); active.setAccessible(true);
        Method process = PLCS7PlusConn.class.getDeclaredMethod("processV3", S7CommPlusPacket.class); process.setAccessible(true);
        S7CommPlusPacket refused = parseCapturedArray(java.util.HexFormat.of().parseHex("320000054c0000000434010072030000"));
        active.set(connection, next.invoke(connection)); connection.connectionState = PLCS7PlusConn.ConnectionState.V3_GET_MULTIVARIABLE_SENT;
        process.invoke(connection, refused);
        check(session.observingList.size() == 3, "batch error must not remove innocent variables");
        S7CommPlusPacket.ItemAddress[] first = (S7CommPlusPacket.ItemAddress[])next.invoke(connection);
        check(first.length == 1 && first[0].lids[0] == 1, "failed batch split for isolation");
        String previousHash = session.observingHash;
        active.set(connection, first); connection.connectionState = PLCS7PlusConn.ConnectionState.V3_GET_MULTIVARIABLE_SENT;
        process.invoke(connection, refused);
        check(session.observingList.size() == 2 && !session.observingList.contains(observed.get(0)), "only confirmed rejected variable removed");
        check(!previousHash.equals(session.observingHash) && session.recordingSession.getCurrentVarReadObject().length == 2,
            "hash and read selection immediately updated");
        S7CommPlusPacket.ItemAddress[] remaining = (S7CommPlusPacket.ItemAddress[])next.invoke(connection);
        check(remaining.length == 2 && remaining[0].lids[0] == 2, "valid remaining subset retained");
        active.set(connection, remaining); connection.connectionState = PLCS7PlusConn.ConnectionState.V3_GET_MULTIVARIABLE_SENT;
        S7CommPlusPacket success = parseCapturedArray(java.util.HexFormat.of().parseHex("320000054c0000000434010072030000"));
        success.requestData.put("retCode", new byte[]{0}); success.rootObject = response(false, true).rootObject;
        process.invoke(connection, success);
        check(observed.get(1).actualValue.equals("false") && observed.get(2).actualValue.equals("true"), "subset values use original request addresses");
        active.set(connection, remaining); connection.connectionState = PLCS7PlusConn.ConnectionState.V3_GET_MULTIVARIABLE_SENT;
        process.invoke(connection, refused);
        session.updateObservingValues(new ArrayList<>(Arrays.asList(observed.get(2)))); session.recordingSession.rebuildReadAddresses();
        S7CommPlusPacket.ItemAddress[] last = (S7CommPlusPacket.ItemAddress[])next.invoke(connection);
        check(last.length == 1 && last[0].lids[0] == 3, "pending probes skip user-removed observations");
        active.set(connection, last); connection.connectionState = PLCS7PlusConn.ConnectionState.V3_GET_MULTIVARIABLE_SENT;
        process.invoke(connection, refused);
        check(session.observingList.isEmpty() && session.recordingSession.getCurrentVarReadObject().length == 0,
            "last rejected variable stops polling");
        session.connected = true;
        session.updateObservingValues(new ArrayList<>(Arrays.asList(observed.get(0), observed.get(1))));
        session.recordingSession.rebuildReadAddresses();
        CompletableFuture<Object> api = session.readSignals(new ArrayList<>(Arrays.asList(observed.get(0))));
        session.beginSignalRead(); connection.connectionState = PLCS7PlusConn.ConnectionState.V3_GET_MULTIVARIABLE_SIGNAL_SENT;
        process.invoke(connection, refused);
        check(api.isCompletedExceptionally() && session.observingList.equals(Arrays.asList(observed.get(1))),
            "confirmed singleton API rejection also removes an observed signal");
        session.activePeekItem = observed.get(1); session.peekItem = observed.get(1);
        connection.connectionState = PLCS7PlusConn.ConnectionState.V3_GET_MULTIVARIABLE_PEEK_SENT;
        process.invoke(connection, refused);
        check(session.observingList.isEmpty(), "confirmed Peek rejection also removes an observed signal");
    }

    private static void plcReadError() throws Exception {
        byte[] capture=readHexFixture("stats-array-invalid-meta-response.hex"),original=capture.clone();
        int ipBytes=(capture[0]&15)*4,tcpBytes=((capture[ipBytes+12]&255)>>>4)*4;
        byte[] tcpPayload=Arrays.copyOfRange(capture,ipBytes+tcpBytes,capture.length);
        String expected="Invalid meta type (0x20278000009A0013)";
        Method process=PLCS7PlusConn.class.getDeclaredMethod("processV3",S7CommPlusPacket.class);process.setAccessible(true);
        for(boolean tls:new boolean[]{false,true}) {
            ArrayList<IllegalArgumentException> parseErrors=new ArrayList<>();
            S7CommPlusPacket packet=S7CommPlusPacket.parseTcpPayload(tcpPayload,parseErrors::add,tls);
            check(packet.rootObject==null&&parseErrors.isEmpty(),"PLC rejection diagnostics must not be parsed as variable values");
            check(expected.equals(packet.getMultiVariableError()),"Captured PLC return code is exposed with its human-readable name: "+packet.getMultiVariableError());
            Session session=new Session();session.ip="test-plc";session.connected=true;
            DBValue array=new DBValue();array.name="stats";array.type=DBValue.DBValueType.ARRAY;array.readable=true;
            array.memAddress="8A0E001A-0029";array.relationId=0x8a0e001aL;array.lid=new long[]{41};
            DBValue member=new DBValue();member.name="value";member.type=DBValue.DBValueType.REAL;member.readable=true;
            member.memAddress="8A0E001A-0029-0000-0001-0024";member.relationId=array.relationId;member.lid=new long[]{41,0,1,36};member.actualValue="42.5";member.lastUpdateTime=123;
            array.children.add(member);HashMap<String,DBValue> index=new HashMap<>();index.put(array.memAddress,array);index.put(member.memAddress,member);session.updateHashMap(index);
            session.peekItem=array;session.activePeekItem=array;
            PLCS7PlusConn connection=new PLCS7PlusConn(session,"error-test","127.0.0.1",(short)5);
            S7CommPlusPacket.ItemAddress[] request=connection.getItemAddressArr(new ArrayList<>(Arrays.asList(array)),true);
            check(request.length==1&&Arrays.equals(request[0].lids,new long[]{41}),"UDT array request remains unchanged");
            connection.connectionState=PLCS7PlusConn.ConnectionState.V3_GET_MULTIVARIABLE_PEEK_SENT;
            process.invoke(connection,packet);
            check(session.lastException.equals(expected)&&session.lastPackedInspection.get("error").equals(expected)&&array.packedInspection==session.lastPackedInspection,"Peek rejection reaches the selected object's UI inspection and session error");
            check(session.peekItem==null&&session.activePeekItem==null&&session.beginSignalRead()==null,"Rejected Peek is cleared without retrying or queueing element batches");
            check(session.connected&&connection.connectionState==PLCS7PlusConn.ConnectionState.V3_GET_MULTIVARIABLE_RECEIVED,"A refused Peek leaves the connection usable");
            check(member.actualValue.equals("42.5")&&member.lastUpdateTime==123,"A refusal does not publish diagnostic bytes as fresh values");

            session.peekItem=member;session.activePeekItem=array;connection.connectionState=PLCS7PlusConn.ConnectionState.V3_GET_MULTIVARIABLE_PEEK_SENT;
            process.invoke(connection,packet);
            check(session.peekItem==member&&session.activePeekItem==null,"A newer queued Peek survives the previous Peek's failure");session.peekItem=null;
            CompletableFuture<Object> read=session.readSignals(new ArrayList<>(Arrays.asList(member)));session.beginSignalRead();
            connection.connectionState=PLCS7PlusConn.ConnectionState.V3_GET_MULTIVARIABLE_SIGNAL_SENT;process.invoke(connection,packet);
            try {read.get();throw new AssertionError("PLC refusal accepted as a successful snapshot");}
            catch(ExecutionException failure) {check(failure.getCause().getMessage().equals(expected),"API snapshot receives the real PLC error");}
            check(session.beginSignalRead()==null,"Failed API read leaves no extra requests queued");
            CompletableFuture<Object> next=session.readSignals(new ArrayList<>(Arrays.asList(member)));session.beginSignalRead();
            S7CommPlusPacket success=response();success.rootObject.add(new S7CommPlusPacket.Attribute(1,new S7CommPlusPacket.RealValue(125.5f)));session.finishSignalRead(success,null);
            check(next.isDone()&&!next.isCompletedExceptionally()&&member.actualValue.equals("125.5"),"Following reads still complete normally");
        }
        S7CommPlusPacket unknown=parseCapturedArray(java.util.HexFormat.of().parseHex("320000054c0000000434010072030000"));
        check(unknown.getMultiVariableError().equals("PLC rejected variable read (0x0000000000000001)"),"Unknown rejection codes are surfaced without inventing a description");
        check(Arrays.equals(capture,original),"Raw error response remains unchanged");
    }

    private static S7CommPlusPacket.NativeArrayValue nativeArray(int type, int count, byte[] payload) throws Exception {
        ByteArrayOutputStream out=new ByteArrayOutputStream();out.write(new byte[]{1,0x10,(byte)type});countBytes(out,count);out.write(payload);
        out.write(new byte[]{2,0,1,1});
        Method parser=S7CommPlusPacket.class.getDeclaredMethod("parseValueGetMultiVar",S7CommPlusPacket.Cursor.class,int.class);parser.setAccessible(true);
        S7CommPlusPacket.Cursor cursor=new S7CommPlusPacket.Cursor(out.toByteArray());
        S7CommPlusPacket.NativeArrayValue value=(S7CommPlusPacket.NativeArrayValue)parser.invoke(null,cursor,3);
        check(cursor.remaining()==4,"Native array stops exactly before the following response item");
        S7CommPlusPacket.S7Value next=(S7CommPlusPacket.S7Value)parser.invoke(null,cursor,3);
        check(cursor.remaining()==0&&new S7CommPlusPacket.Attribute(2,next).getString().equals("true"),"Native array preserves following BOOL");
        check(Arrays.equals(payload,value.getElementPayload()),"Native array retains exact element bytes");
        return value;
    }

    private static Session nativeArraySession(DBValue.DBValueType type, int count) {
        Session session=new Session();session.ip="test-plc";session.connected=true;
        DBValue array=new DBValue();array.name="lamella-lengths-zeroing";array.type=DBValue.DBValueType.ARRAY;
        array.relationId=0x8a0e001aL;array.lid=new long[]{67};array.memAddress=DBValue.addressKey(array.relationId,array.lid);array.readable=true;
        HashMap<String,DBValue> index=new HashMap<>();index.put(array.memAddress,array);
        for(int i=0;i<count;i++) {
            DBValue child=new DBValue();child.name="["+i+"]";child.type=type;child.readable=true;child.relationId=array.relationId;
            child.lid=new long[]{67,i};child.memAddress=DBValue.addressKey(child.relationId,child.lid);child.actualValue="stale";
            array.children.add(child);index.put(child.memAddress,child);
        }
        session.updateHashMap(index);session.peekItem=array;session.activePeekItem=array;
        return session;
    }

    private static void nativeArrays() throws Exception {
        byte[] body=readHexFixture("xc-statistics-lamella-lengths-zeroing-response.hex"),original=body.clone();
        S7CommPlusPacket captured=parseCapturedArray(body);
        check(captured.rootObject.attributes.size()==1,"Captured response contains one array item");
        S7CommPlusPacket.NativeArrayValue array=(S7CommPlusPacket.NativeArrayValue)captured.rootObject.attributes.get(0).value;
        check(array.getDataType()==0x0e&&array.getValues().size()==251&&array.getElementPayload().length==1004,"Captured 81 7B count means 251 REAL values");
        check(array.getValues().stream().allMatch("0.0"::equals),"Captured lamella zeroing values are all zero");
        Session session=nativeArraySession(DBValue.DBValueType.REAL,251);DBValue root=session.peekItem;
        PLCS7PlusConn connection=new PLCS7PlusConn(session,"native-array-test","127.0.0.1",(short)5);
        connection.connectionState=PLCS7PlusConn.ConnectionState.V3_GET_MULTIVARIABLE_PEEK_SENT;
        Method process=PLCS7PlusConn.class.getDeclaredMethod("processV3",S7CommPlusPacket.class);process.setAccessible(true);process.invoke(connection,captured);
        check(session.lastException.isEmpty()&&session.peekItem==null&&session.activePeekItem==null,"Real Peek handler completes without packed-blob errors");
        check(root.children.stream().allMatch(v->v.actualValue.equals("0.0")&&v.lastUpdateTime>0),"All 251 values reach their actual flat-list children");
        check(root.children.get(0).lastUpdateTime==root.children.get(250).lastUpdateTime,"All array children share one snapshot time");
        Map<?,?> inspection=(Map<?,?>)((List<?>)root.packedInspection.get("attributes")).get(0);
        check(((Map<?,?>)inspection.get("value")).get("elementCount").equals(251),"Peek inspection includes native count and values");
        check(Arrays.equals(body,original),"Captured response remains unchanged");

        byte[] nonzero=body.clone();java.nio.ByteBuffer floats=java.nio.ByteBuffer.wrap(nonzero);
        floats.putFloat(16,-1.25f);floats.putFloat(16+125*4,123.5f);floats.putFloat(16+250*4,987.75f);
        S7CommPlusPacket changed=parseCapturedArray(nonzero);session.updatePackedVariables(null,changed,DBValue.flattenChildren(root));
        check(root.children.get(0).actualValue.equals("-1.25")&&root.children.get(125).actualValue.equals("123.5")&&root.children.get(250).actualValue.equals("987.75"),"Nonzero sentinels verify float byte order and first/middle/last child mapping");
        CompletableFuture<Object> batch=session.readSignals(new ArrayList<>(Arrays.asList(root)));session.beginSignalRead();session.finishSignalRead(changed,null);
        JsonObject sample=GSON.toJsonTree(batch.get()).getAsJsonObject().getAsJsonObject(root.memAddress);
        check(sample.get("byteLength").getAsInt()==1004&&!sample.has("decodingError")&&sample.getAsJsonArray("members").get(250).getAsJsonObject().get("actualValue").getAsString().equals("987.75"),"Batched array reads also retain raw bytes and decoded members");

        int[] types={1,2,3,4,5,7,8,9,10,11,12,14,15};
        DBValue.DBValueType[] dbTypes={DBValue.DBValueType.BOOL,DBValue.DBValueType.USINT,DBValue.DBValueType.UINT,DBValue.DBValueType.UDINT,DBValue.DBValueType.ULINT,DBValue.DBValueType.INT,DBValue.DBValueType.DINT,DBValue.DBValueType.LINT,DBValue.DBValueType.BYTE,DBValue.DBValueType.WORD,DBValue.DBValueType.DWORD,DBValue.DBValueType.REAL,DBValue.DBValueType.LREAL};
        String[] hex={"0001","00ff","0000ffff","008fffffff7f","00ffffffffffffffffff","80007fff","7f8100","7f8100","00ff","0000ffff","00000000ffffffff","bfa0000042f70000","bff4000000000000405ee00000000000"};
        String[][] expected={{"false","true"},{"0","255"},{"0","65535"},{"0","4294967295"},{"0","18446744073709551615"},{"-32768","32767"},{"-1","128"},{"-1","128"},{"0","255"},{"0","65535"},{"0","4294967295"},{"-1.25","123.5"},{"-1.25","123.5"}};
        for(int i=0;i<types.length;i++) {
            S7CommPlusPacket.NativeArrayValue numeric=nativeArray(types[i],2,java.util.HexFormat.of().parseHex(hex[i]));
            check(numeric.getValues().equals(Arrays.asList(expected[i])),"Native scalar values decoded correctly for datatype "+types[i]);
            Session numericSession=nativeArraySession(dbTypes[i],2);DBValue numericRoot=numericSession.peekItem;
            S7CommPlusPacket packet=response();packet.rootObject.add(new S7CommPlusPacket.Attribute(1,numeric));
            numericSession.updatePackedVariables(null,packet,DBValue.flattenChildren(numericRoot));
            check(numericSession.lastException.isEmpty()&&numericRoot.children.get(0).actualValue.equals(expected[i][0])&&numericRoot.children.get(1).actualValue.equals(expected[i][1]),"Native numeric array maps both children for "+dbTypes[i]);
        }
        check(nativeArray(6,2,new byte[]{(byte)0x80,0x7f}).getValues().equals(Arrays.asList("-128","127")),"Signed byte array uses signed scalar values");
        check(nativeArray(14,0,new byte[0]).getValues().isEmpty(),"Empty native arrays preserve the following response item");
        S7CommPlusPacket.NativeArrayValue string=nativeArray(2,7,new byte[]{5,3,'a','b','c',0,0});
        DBValue text=new DBValue();text.type=DBValue.DBValueType.STRING;text.memAddress="text";
        S7CommPlusPacket stringResponse=response();stringResponse.rootObject.add(new S7CommPlusPacket.Attribute(1,string));
        session.updateScalarPeek(stringResponse,text);check(text.actualValue.equals("abc"),"USINT arrays preserve PLC STRING Peek behavior");

        Method parser=S7CommPlusPacket.class.getDeclaredMethod("parseValueGetMultiVar",S7CommPlusPacket.Cursor.class,int.class);parser.setAccessible(true);
        for(String invalid:new String[]{"01100e81","01100e0200000000","01100702800000","0110018fffffff7f"}) {
            try {parser.invoke(null,new S7CommPlusPacket.Cursor(java.util.HexFormat.of().parseHex(invalid)),3);throw new AssertionError("Truncated or impossible array accepted");}
            catch(InvocationTargetException expectedFailure) {check(expectedFailure.getCause() instanceof IllegalArgumentException,"Malformed native arrays fail with bounds/count validation");}
        }
        Method decode=Session.class.getDeclaredMethod("decodePackedResponse",S7CommPlusPacket.S7Value.class,ArrayList.class);decode.setAccessible(true);
        for(Session invalid:new Session[]{nativeArraySession(DBValue.DBValueType.REAL,250),nativeArraySession(DBValue.DBValueType.INT,251)}) {
            try {decode.invoke(null,array,DBValue.flattenChildren(invalid.peekItem));throw new AssertionError("Mismatched array schema accepted");}
            catch(InvocationTargetException expectedFailure) {check(expectedFailure.getCause() instanceof IllegalArgumentException,"Array count/type mismatch requires address-book reread");}
            check(invalid.peekItem.children.stream().allMatch(v->v.actualValue.equals("stale")),"Mismatched array must not partially publish values");
        }
    }

    private static S7CommPlusPacket.BlobValue typedPacked(int datatypeFlags,int transportFlags,int elementBytes,byte[] payload) throws Exception {
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        out.write(new byte[]{1,(byte)datatypeFlags,0x17,(byte)0x91,0,0,7});out.write(new byte[8]);
        countBytes(out,transportFlags);countBytes(out,elementBytes);
        if((transportFlags&0x400)!=0)countBytes(out,payload.length);
        out.write(payload);out.write(new byte[]{2,0,1,1});
        Method parser=S7CommPlusPacket.class.getDeclaredMethod("parseValueGetMultiVar",S7CommPlusPacket.Cursor.class,int.class);parser.setAccessible(true);
        S7CommPlusPacket.Cursor cursor=new S7CommPlusPacket.Cursor(out.toByteArray());
        S7CommPlusPacket.BlobValue value=(S7CommPlusPacket.BlobValue)parser.invoke(null,cursor,3);
        check(cursor.remaining()==4,"Packed count parsing stops exactly before the next response item");
        S7CommPlusPacket.S7Value following=(S7CommPlusPacket.S7Value)parser.invoke(null,cursor,3);
        check(cursor.remaining()==0&&new S7CommPlusPacket.Attribute(2,following).getString().equals("true"),"A following BOOL is neither consumed nor corrupted");
        check(value.getPackedElementByteLength()==elementBytes&&Arrays.equals(value.getValue(),payload),"Both byte counts and the exact payload are preserved");
        return value;
    }

    private static void countedPacked() throws Exception {
        byte[] captured=readHexFixture("xc-statistics-board0-payload.hex");
        check(captured.length==1046,"Captured previous_boards[0] has 1046 data bytes");
        for(int datatypeFlags:new int[]{0,0x10})for(int flags:new int[]{2,3,0x402,0x403}) {
            S7CommPlusPacket.BlobValue parsed=typedPacked(datatypeFlags,flags,(flags&0x400)==0?captured.length:1048,captured);
            check(parsed.hasSupportedPackedFlags(),"Known classic and counted packed flags are recognized");
            check(parsed.inspection().get("count2Present").equals((flags&0x400)!=0),"Inspection exposes Count2Present independently of datatype array flags");
        }
        Method parser=S7CommPlusPacket.class.getDeclaredMethod("parseValueGetMultiVar",S7CommPlusPacket.Cursor.class,int.class);parser.setAccessible(true);
        ByteArrayOutputStream missingCount=new ByteArrayOutputStream();
        missingCount.write(new byte[]{1,0,0x17,(byte)0x91,0,0,7});missingCount.write(new byte[8]);
        countBytes(missingCount,0x402);countBytes(missingCount,4);
        ByteArrayOutputStream truncated=new ByteArrayOutputStream();truncated.write(missingCount.toByteArray());countBytes(truncated,4);truncated.write(new byte[]{1,2});
        for(byte[] invalid:new byte[][]{missingCount.toByteArray(),truncated.toByteArray()}) {
            try {parser.invoke(null,new S7CommPlusPacket.Cursor(invalid),3);throw new AssertionError("Incomplete counted response accepted");}
            catch(InvocationTargetException expected) {check(expected.getCause() instanceof IllegalArgumentException,"Missing second count and truncated payloads fail with a bounds error");}
        }
        HashMap<String,DBValue> index=new HashMap<>();
        JsonNode document=new ObjectMapper().readTree(new File("electron/tests/fixtures/xc-statistics-board-layout.json"));
        DBValue array=SessionManager.parseFromJson(new ArrayList<>(Arrays.asList(document)),26,0x8a0e001aL,index).get(0);
        DBValue first=array.children.get(0),second=array.children.get(1),board=first.children.get(1),positions=board.children.get(0);
        ArrayList<DBValue> flat=DBValue.flattenChildren(first);
        check(flat.size()==262&&flat.stream().noneMatch(v->v.stdO.isEmpty()||v.reportedOffset.isEmpty()),"All 262 fields have resolved nested array offsets");
        check(second.stdO.equals("6384")&&second.reportedOffset.equals("8384"),"Outer array uses separate standard and optimized CPU structure strides");
        check(positions.children.get(1).stdO.equals("48")&&positions.children.get(1).reportedOffset.equals("64"),"Five-byte position data reserves a six-byte standard or eight-byte optimized slot");
        DBValue lastCut=board.children.get(9).children.get(0).children.get(31);
        check(lastCut.stdO.equals("1488")&&lastCut.reportedOffset.equals("1984"),"Cutlist array retains independent aligned element origins");
        Map<String,DBValue> flattened=new HashMap<>();for(DBValue v:flat)flattened.put(v.memAddress,v);
        DBValue lastPosition=positions.children.get(90).children.get(0);
        check(flattened.get(lastPosition.memAddress).reportedOffset.equals("5856"),"Flattening accumulates optimized nested offsets relative to the selected board");
        check(flattened.get(lastPosition.memAddress).stdO.equals("4416"),"Flattening accumulates standard nested offsets independently");
        Session session=new Session();session.ip="test-plc";session.connected=true;session.updateHashMap(index);
        S7CommPlusPacket packet=response();packet.rootObject.add(new S7CommPlusPacket.Attribute(1,typedPacked(0x10,0x402,1048,captured)));
        CompletableFuture<Object> pending=session.readSignals(new ArrayList<>(Arrays.asList(first)));
        session.beginSignalRead();session.finishSignalRead(packet,null);
        JsonObject sample=GSON.toJsonTree(pending.get()).getAsJsonObject().getAsJsonObject(first.memAddress);
        check(!sample.has("decodingError")&&sample.getAsJsonArray("members").size()==262,"One-shot packed API reads decode the complete captured board");
        for(JsonElement member:sample.getAsJsonArray("members"))check(!member.getAsJsonObject().get("actualValue").isJsonNull(),"No nested array field is silently left unresolved");
        check(sample.getAsJsonArray("members").get(0).getAsJsonObject().get("actualValue").getAsString().equals("1970-01-01T00:00:00.000000000"),"Captured native DTL is decoded from the optimized image");
        byte[] original=captured.clone();byte[] changed=captured.clone();
        java.nio.ByteBuffer opt=java.nio.ByteBuffer.wrap(changed).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        opt.putFloat(20,3.5f);changed[24]=1;opt.putFloat(732,97.25f);changed[736]=1;
        opt.putFloat(1012,123.5f);opt.putShort(1016,(short)7);opt.putFloat(752,1800f);
        packet=response();packet.rootObject.add(new S7CommPlusPacket.Attribute(1,typedPacked(0,0x402,1048,changed)));
        session.updatePackedVariables(null,packet,flat);
        check(session.lastException.isEmpty(),"UI packed peeks accept the counted optimized layout");
        check(positions.children.get(1).children.get(0).actualValue.equals("3.5")&&positions.children.get(1).children.get(1).actualValue.equals("true"),"First nonzero nested position uses its own array slot");
        check(lastPosition.actualValue.equals("97.25")&&positions.children.get(90).children.get(1).actualValue.equals("true"),"Last position stays within the captured payload");
        check(lastCut.children.get(0).actualValue.equals("123.5")&&lastCut.children.get(1).actualValue.equals("7"),"A second deeper array uses its own stride and parent offsets");
        check(board.children.get(6).actualValue.equals("1800.0"),"Data after the position array is not shifted");
        byte[] standard=new byte[798];java.nio.ByteBuffer std=java.nio.ByteBuffer.wrap(standard);
        std.putShort(0,(short)1970);standard[2]=1;standard[3]=1;standard[4]=5;
        std.putFloat(18,3.5f);standard[22]=1;std.putFloat(552,97.25f);standard[556]=1;
        std.putFloat(770,123.5f);std.putShort(774,(short)7);std.putFloat(572,1800f);
        for(int flags:new int[]{3,0x403}) {
            packet=response();packet.rootObject.add(new S7CommPlusPacket.Attribute(1,typedPacked(0,flags,standard.length,standard)));
            session.updatePackedVariables(null,packet,flat);
            check(session.lastException.isEmpty()&&lastPosition.actualValue.equals("97.25")&&lastCut.children.get(0).actualValue.equals("123.5"),"Classic packed layouts use standard offsets and byte order");
        }
        check(Arrays.equals(captured,original),"Raw PLC capture is never changed by decoding");
        S7CommPlusPacket.BlobValue unsupported=typedPacked(0,0xC02,1048,captured);
        check(!unsupported.hasSupportedPackedFlags(),"Unknown transport bits remain explicitly unsupported");
    }

    private static void restoreDiscovery() throws Exception {
        Session original = new Session(); original.ip = "test-plc";
        original.rootObject = response();
        original.rootObject.addressBookFinished = true;
        original.rootObject.addressBookList = new ArrayList<>();
        Constructor<S7CommPlusPacket.BlobValue> blob = S7CommPlusPacket.BlobValue.class
            .getDeclaredConstructor(int.class, long.class, byte[].class, int.class, ArrayList.class);
        blob.setAccessible(true);
        JsonArray documents = JsonParser.parseReader(new InputStreamReader(System.in, StandardCharsets.UTF_8)).getAsJsonArray();
        S7AddressList item = new S7AddressList(new S7CommPlusPacket.S7Object(0x8a130005L, 2574, 32, 0));
        item.detailedObject = new S7CommPlusPacket.S7Object(item.relationId, 2574, 32, 0);
        item.detailedObject.add(new S7CommPlusPacket.Attribute(233, new S7CommPlusPacket.StringValue("Restore test")));
        item.detailedObject.add(new S7CommPlusPacket.Attribute(2521, new S7CommPlusPacket.UIntValue(5)));
        ArrayList<JsonNode> nodes = new ArrayList<>();
        ObjectMapper mapper = new ObjectMapper();
        for (JsonElement document : documents) nodes.add(mapper.readTree(document.toString()));
        item.detailedObject.add(new S7CommPlusPacket.Attribute(2544, blob.newInstance(0, 0L, new byte[0], 0, nodes)));
        original.rootObject.addressBookList.add(item);
        S7AddressList db = new S7AddressList(new S7CommPlusPacket.S7Object(0x8a0e0001L, 2574, 32, 0));
        db.detailedObject = new S7CommPlusPacket.S7Object(db.relationId, 2574, 32, 0);
        db.detailedObject.add(new S7CommPlusPacket.Attribute(233, new S7CommPlusPacket.StringValue("DB1")));
        db.detailedObject.add(new S7CommPlusPacket.Attribute(2521, new S7CommPlusPacket.UIntValue(1)));
        JsonNode schema = mapper.readTree("{\"BlockInterface\":{\"Part\":{\"Payload\":{\"Root\":{\"Member\":{\"@Name\":\"flag\",\"@LID\":\"1\",\"@RID\":\"0x02000001\",\"@StdO\":\"0\"},\"Offsets\":{\"o\":{\"@o\":\"0\"}}}}}}}");
        db.detailedObject.add(new S7CommPlusPacket.Attribute(2544, blob.newInstance(0, 0L, new byte[0], 0, new ArrayList<>(Arrays.asList(schema)))));
        original.rootObject.addressBookList.add(db);
        SessionManager.compileDiscovery(original);
        check(original.isAddressBookReady() && original.programNodes.size() == 1, "Fixture compiles programs");
        String expected = GSON.toJson(original.getMachineData().get("signalWriters"));
        check(!expected.equals("{}"), "Fixture has an indexed writer");
        byte[] savedDiscovery = SessionStore.compressDiscovery(original.rootObject);
        Session restored = SessionStore.deserialize(SessionStore.serialize(original));
        check(restored.programNodes.isEmpty() && !restored.isAddressBookReady(), "Restart clears derived programs and readiness");
        restored.getMachineData(); // An early empty cache must be invalidated by restoration.
        SessionManager manager = new SessionManager(null); manager.sessions.put(restored.ip, restored);
        ApiServlet servlet = new ApiServlet(() -> manager);
        Method get = ApiServlet.class.getDeclaredMethod("doGet", HttpServletRequest.class, HttpServletResponse.class);
        get.setAccessible(true);
        Exchange unready = new Exchange("/getMachineData", "", Collections.singletonMap("ip", restored.ip));
        get.invoke(servlet, unready.request, unready.response);
        check(unready.status == 503, "Unready existing sessions cannot return a successful empty export");
        ResultSet rows = proxy(ResultSet.class, (p, m, a) -> {
            if (m.getName().equals("next")) return true;
            if (m.getName().equals("getString")) return restored.schemaHash;
            if (m.getName().equals("getInt")) return 0;
            if (m.getName().equals("getBytes")) return savedDiscovery;
            return null;
        });
        PreparedStatement query = proxy(PreparedStatement.class, (p, m, a) -> m.getName().equals("executeQuery") ? rows : null);
        Connection connection = proxy(Connection.class, (p, m, a) -> m.getName().equals("prepareStatement") ? query : null);
        Method restore = SessionStore.class.getDeclaredMethod("restoreDiscovery", Connection.class, Session.class);
        restore.setAccessible(true);
        try (SessionStore store = new SessionStore(null, new SessionManager(null))) {
            restore.invoke(store, connection, restored);
        }
        check(restored.isAddressBookReady(), "Saved compiled flag cannot bypass reconstruction");
        check(restored.programNodes.size() == 1, "Programs reconstructed from saved raw discovery");
        check(GSON.toJson(restored.getMachineData().get("signalWriters")).equals(expected), "Writer identities and bindings survive restart");
        Map<String, String> parameters = new HashMap<>(); parameters.put("ip", restored.ip); parameters.put("format", "raw");
        Exchange ready = new Exchange("/getMachineData", "", parameters);
        get.invoke(servlet, ready.request, ready.response);
        check(ready.status == 200 && ready.json().getAsJsonArray("programNodes").size() == 1,
            "First API export after restore includes programs");
        check(restored.beginSignalRead() == null, "Restoration queues no PLC reads");
        byte[] compiled = SessionStore.compressPrograms(original.programNodes);
        S7CommPlusPacket noParsing = SessionStore.decompressDiscovery(savedDiscovery);
        // If a valid cache accidentally goes through the raw parser, this fixture cannot compile.
        noParsing.addressBookList.get(0).detailedObject = null;
        byte[] cacheOnlyDiscovery = SessionStore.compressDiscovery(noParsing);
        for (int mode = 0; mode < 4; mode++) {
            final int cacheMode = mode;
            Session candidate = SessionStore.deserialize(SessionStore.serialize(original));
            ResultSet cachedRows = proxy(ResultSet.class, (p, m, a) -> {
                if (m.getName().equals("next")) return true;
                if (m.getName().equals("getString")) return candidate.schemaHash;
                if (m.getName().equals("getInt")) return cacheMode == 2 ? -1 : SessionStore.COMPILED_PROGRAM_CACHE_VERSION;
                if (m.getName().equals("getBytes")) {
                    if ((Integer)a[0] == 2) return cacheMode == 0 ? cacheOnlyDiscovery : savedDiscovery;
                    return cacheMode == 1 ? null : cacheMode == 3 ? new byte[]{1, 2, 3} : compiled;
                }
                return null;
            });
            PreparedStatement cachedQuery = proxy(PreparedStatement.class, (p, m, a) -> m.getName().equals("executeQuery") ? cachedRows : null);
            Connection cachedConnection = proxy(Connection.class, (p, m, a) -> m.getName().equals("prepareStatement") ? cachedQuery : null);
            try (SessionStore store = new SessionStore(null, new SessionManager(null))) {
                restore.invoke(store, cachedConnection, candidate);
            }
            check(candidate.isAddressBookReady(), "Cache restore/fallback is ready, mode " + mode);
            check(candidate.findSignal("8A0E0001") != null && candidate.findSignal("8A0E0001-0001") != null, "Root and member indexes restored without DB parsing");
            check(GSON.toJson(candidate.getMachineData().get("signalWriters")).equals(expected), "Cached writer bindings match parser output");
            check(candidate.isCompiledProgramCacheDirty() == (mode != 0), "Only fallback caches require saving");
            check(candidate.beginSignalRead() == null, "Cache restore never reads CPU");
        }
        // A program-only publication must invalidate persistence even if the DB schema hash is unchanged.
        String hashBefore = original.schemaHash;
        original.markCompiledProgramsSaved(original.programNodes);
        original.updateProgramNodes(new ArrayList<>(original.programNodes));
        check(original.isCompiledProgramCacheDirty() && hashBefore.equals(original.schemaHash), "Program refresh independently invalidates persistent cache");
        Method save = SessionStore.class.getDeclaredMethod("saveDiscovery", Connection.class, Session.class);
        save.setAccessible(true);
        Map<Integer, Object> savedBindings = new HashMap<>();
        AtomicLong commits = new AtomicLong(), updates = new AtomicLong();
        ResultSet savedRows = proxy(ResultSet.class, (p, m, a) -> {
            if (m.getName().equals("next")) return true;
            if (m.getName().equals("getString")) return (Integer)a[0] == 1 ? original.schemaHash : original.rootObject.getDeviceDataRevision();
            if (m.getName().equals("getInt")) return SessionStore.COMPILED_PROGRAM_CACHE_VERSION;
            if (m.getName().equals("getBoolean")) return true;
            return null;
        });
        Connection writer = proxy(Connection.class, (p, m, a) -> {
            if (m.getName().equals("getAutoCommit")) return true;
            if (m.getName().equals("commit")) commits.incrementAndGet();
            if (m.getName().equals("prepareStatement")) {
                String sql = (String)a[0];
                return proxy(PreparedStatement.class, (statement, operation, args) -> {
                    if (operation.getName().equals("executeQuery")) return savedRows;
                    if (operation.getName().startsWith("set") && sql.startsWith("INSERT INTO session_discovery"))
                        savedBindings.put((Integer)args[0], args[1]);
                    if (operation.getName().equals("executeUpdate")) { updates.incrementAndGet(); return 1; }
                    return null;
                });
            }
            return null;
        });
        try (SessionStore store = new SessionStore(null, new SessionManager(null))) {
            save.invoke(store, writer, original);
            check(commits.get() == 1 && updates.get() == 2, "Session, discovery and compiled cache saved in one transaction");
            check(SessionStore.decompressPrograms((byte[])savedBindings.get(5)).size() == 1, "Program payload is persisted compressed");
            check(savedBindings.get(6).equals(SessionStore.COMPILED_PROGRAM_CACHE_VERSION), "Cache version persisted");
            check(!original.isCompiledProgramCacheDirty(), "Only committed generation is marked saved");
            save.invoke(store, writer, original);
            check(commits.get() == 1, "Unchanged cache is not written every persistence tick");
        }

    }

    private static void discoveryLayout() throws Exception {
        JsonArray fixtures=JsonParser.parseString(java.nio.file.Files.readString(java.nio.file.Path.of("electron/tests/fixtures/address-book-layouts.json"))).getAsJsonArray();
        class PeekSession extends Session {
            int programUpdates;
            @Override public synchronized void updateProgramNodes(ArrayList<ProgramNode> values) {
                programUpdates++; super.updateProgramNodes(values);
            }
        }
        PeekSession session=new PeekSession();session.ip="test-plc";session.rootObject=response();session.rootObject.addressBookFinished=true;
        session.rootObject.addressBookList=new ArrayList<>();
        Constructor<S7CommPlusPacket.BlobValue> blobConstructor=S7CommPlusPacket.BlobValue.class.getDeclaredConstructor(int.class,long.class,byte[].class,int.class,ArrayList.class);
        blobConstructor.setAccessible(true);
        for(JsonElement element:fixtures) {
            JsonObject fixture=element.getAsJsonObject();int db=fixture.get("db").getAsInt();long relation=0x8a0e0000L+db;
            S7CommPlusPacket.Struct envelope=new S7CommPlusPacket.Struct(0,1533L,0);
            envelope.add(3,new S7CommPlusPacket.BlobValue(0,new byte[fixture.get("standardBytes").getAsInt()]));
            envelope.add(4,new S7CommPlusPacket.BlobValue(0,new byte[fixture.get("legacyBytes").getAsInt()]));
            envelope.add(5,new S7CommPlusPacket.BlobValue(0,new byte[fixture.get("optimizedBytes").getAsInt()]));
            Boolean expected=fixture.get("optimized").isJsonNull()?null:fixture.get("optimized").getAsBoolean();
            check(Objects.equals(DataBlock.detectOptimizedLayout(envelope),expected),"Actual discovery section sizes classify DB"+db);
            S7AddressList item=new S7AddressList(new S7CommPlusPacket.S7Object(relation,2574,32,0));
            item.detailedObject=new S7CommPlusPacket.S7Object(relation,2574,32,0);
            item.detailedObject.add(new S7CommPlusPacket.Attribute(233,new S7CommPlusPacket.StringValue(fixture.get("name").getAsString())));
            item.detailedObject.add(new S7CommPlusPacket.Attribute(2521,new S7CommPlusPacket.UIntValue(db)));
            item.detailedObject.add(new S7CommPlusPacket.Attribute(2550,envelope));
            JsonNode xml=new ObjectMapper().readTree("{\"BlockInterface\":{\"Part\":{\"Payload\":{\"Root\":{\"Member\":{\"@Name\":\"Flag\",\"@LID\":\"1\",\"@RID\":\"0x02000001\",\"@StdO\":\"0\"},\"Offsets\":{\"o\":{\"@o\":\"32\"}}}}}}}");
            item.detailedObject.add(new S7CommPlusPacket.Attribute(2544,blobConstructor.newInstance(0,0L,new byte[0],0,new ArrayList<>(Arrays.asList(xml)))));
            session.rootObject.addressBookList.add(item);
        }
        SessionManager manager=new SessionManager(null);manager.sessions.put(session.ip,session);manager.cleanupDBList(false);
        check(session.rootObject.addressBookCompiled&&session.beginSignalRead()==null,"Address-book building identifies layouts without queuing PLC Peek reads");
        int discoveryProgramUpdates=session.programUpdates;
        ArrayList<ProgramNode> discoveredPrograms=session.programNodes;
        for(JsonElement element:fixtures) {
            JsonObject fixture=element.getAsJsonObject();int db=fixture.get("db").getAsInt();
            Boolean expected=fixture.get("optimized").isJsonNull()?null:fixture.get("optimized").getAsBoolean();
            DataBlock block=session.dbList.stream().filter(b->b.dbNumber==db).findFirst().get();
            DBValue root=session.findSignal(block.memAddress),member=block.values.get(0);
            check(Objects.equals(block.optimized,expected)&&Objects.equals(root.optimized,expected)&&Objects.equals(member.optimized,expected),"DB, indexed root and members share discovery layout for DB"+db);
            check(block.packedInspection==null,"Known startup layout does not require a previous inspection");
            check(member.offset.equals(Boolean.TRUE.equals(expected)?"ODB"+db+".DBX32":"DB"+db+".DBX0.0"),"Correct layout address is available before Peek for DB"+db);
            if(expected!=null) {
                S7AddressList item=session.rootObject.addressBookList.stream().filter(entry->entry.relationId==block.relationId).findFirst().get();
                S7CommPlusPacket capture=response();
                capture.rootObject.add(new S7CommPlusPacket.Attribute(1,item.detailedObject.attributes.stream().filter(attribute->attribute.getId()==2550).findFirst().get().value));
                session.capturePackedInspection(root,capture,false);
                check(block.packedInspection!=null,"First Peek still publishes its inspection for DB"+db);
                session.capturePackedInspection(root,capture,false);
                check(session.programUpdates==discoveryProgramUpdates&&session.programNodes==discoveredPrograms,"First and repeated Peek must not rebuild program bindings or writer indexes for DB"+db);
            }
        }
        DataBlock db79=session.dbList.stream().filter(b->b.dbNumber==79).findFirst().get();
        String knownHash=session.schemaHash;db79.optimized=null;session.updateDbList(new ArrayList<>(session.dbList));
        check(!knownHash.equals(session.schemaHash),"Layout metadata changes invalidate frontend schema caches even when standard offsets are unchanged");
        db79.optimized=false;session.updateDbList(new ArrayList<>(session.dbList));
        DataBlock db26=session.dbList.stream().filter(b->b.dbNumber==26).findFirst().get();DBValue root=session.findSignal(db26.memAddress);
        S7CommPlusPacket unknown=response();unknown.rootObject.add(new S7CommPlusPacket.Attribute(1,new S7CommPlusPacket.BlobValue(0,new byte[4])));
        session.capturePackedInspection(root,unknown,false);
        check(Boolean.TRUE.equals(db26.optimized),"An inconclusive Peek cannot erase known discovery layout");
        S7CommPlusPacket.Struct standard=new S7CommPlusPacket.Struct(0,1533L,0).add(3,new S7CommPlusPacket.BlobValue(0,new byte[2]));
        S7CommPlusPacket previous=response();previous.rootObject.add(new S7CommPlusPacket.Attribute(1,standard));
        session.capturePackedInspection(root,previous,false);
        check(Boolean.TRUE.equals(db26.optimized)&&db26.values.get(0).offset.equals("ODB26.DBX32"),"A conflicting Peek preserves discovery layout and addresses until address-book reread");
        check(Boolean.FALSE.equals(db26.packedInspection.get("optimized")),"Conflicting wire layout is still retained in the raw inspection");
        check(session.programUpdates==discoveryProgramUpdates&&session.programNodes==discoveredPrograms,"Inconclusive and conflicting Peeks do not rebuild program bindings or writer indexes");
        session.rootObject.addressBookCompiled=false;manager.cleanupDBList(false);
        db26=session.dbList.stream().filter(b->b.dbNumber==26).findFirst().get();
        check(Boolean.TRUE.equals(db26.optimized),"Fresh discovery takes precedence over an older contradictory cached inspection");
        S7AddressList missing=new S7AddressList(new S7CommPlusPacket.S7Object(0x8a0e0001L,2574,32,0));
        check(missing.fetchOptimizedLayout()==null,"Missing discovery metadata stays unknown");
    }

    private static void packedBatch() throws Exception {
        Session session = new Session(); session.connected = true; session.ip = "test-plc";
        DBValue root = new DBValue(); root.name = "DB99"; root.memAddress = "8A0E0063";
        root.type = DBValue.DBValueType.STRUCT; root.lid = new long[0]; root.relationId = 0x8a0e0063L;
        DBValue flag = new DBValue(); flag.name = "Enabled"; flag.memAddress = "flag";
        flag.type = DBValue.DBValueType.BOOL; flag.stdO = "0";
        DBValue real = new DBValue(); real.name = "Speed"; real.memAddress = "speed";
        real.type = DBValue.DBValueType.REAL; real.stdO = "32";
        root.children = new ArrayList<>(Arrays.asList(flag, real));
        DBValue scalar = new DBValue(); scalar.memAddress = "scalar"; scalar.type = DBValue.DBValueType.BOOL;
        scalar.lid = new long[]{1}; scalar.readable = true;
        HashMap<String, DBValue> index = new HashMap<>(); index.put(root.memAddress, root); index.put("scalar", scalar);
        session.updateHashMap(index);
        SessionManager manager = new SessionManager(null) {
            @Override public synchronized Session getSession(String ip) { return session; }
        };
        ApiServlet servlet = new ApiServlet(() -> manager);
        Exchange exchange = call(servlet, "/multiSignalTrace", "{\"ip\":\"test-plc\",\"memAddresses\":[\"8A0E0063\",\"scalar\"]}");
        check(session.beginSignalRead().equals(Arrays.asList(root, scalar)), "one entry per structure, mixed with scalar");
        byte[] bytes = new byte[]{1,0,0,0,0x41,0x48,0,0};
        S7CommPlusPacket packet = response();
        S7CommPlusPacket.BlobValue rootBlob = new S7CommPlusPacket.BlobValue(0, bytes); rootBlob.idNumber = 4;
        Constructor<S7CommPlusPacket.MultiVarStructValue> constructor = S7CommPlusPacket.MultiVarStructValue.class
            .getDeclaredConstructor(int.class, int.class, long.class, List.class, byte[].class);
        constructor.setAccessible(true);
        packet.rootObject.add(new S7CommPlusPacket.Attribute(1, constructor.newInstance(0, 1, 1533L, Arrays.asList(rootBlob), new byte[0])));
        packet.rootObject.add(new S7CommPlusPacket.Attribute(2, new S7CommPlusPacket.BoolValue(true)));
        session.finishSignalRead(packet, null);
        JsonObject readings = exchange.json().getAsJsonObject("readings");
        JsonObject packed = readings.getAsJsonObject(root.memAddress);
        check(packed.get("payloadHex").getAsString().equals("0100000041480000"), "root returns exact bytes");
        check(packed.get("byteLength").getAsInt() == 8, "raw payload retained alongside decoded members");
        JsonArray members = packed.getAsJsonArray("members");
        check(members.size() == 2, "all members returned");
        check(members.get(0).getAsJsonObject().get("actualValue").getAsString().equals("true"), "decoded BOOL");
        check(members.get(1).getAsJsonObject().get("actualValue").getAsFloat() == 12.5f, "decoded REAL");
        check(readings.getAsJsonObject("scalar").get("actualValue").getAsString().equals("true"), "scalar shape unchanged");
        root.lid = new long[]{12}; root.name = "Order";
        CompletableFuture<Object> nested = session.readSignals(new ArrayList<>(Arrays.asList(root)));
        session.beginSignalRead(); packet = response();
        packet.rootObject.add(new S7CommPlusPacket.Attribute(1, new S7CommPlusPacket.BlobValue(0, bytes)));
        session.finishSignalRead(packet, null);
        JsonObject nestedPayload = GSON.toJsonTree(nested.get()).getAsJsonObject().getAsJsonObject(root.memAddress);
        check(nestedPayload.get("payloadHex").getAsString().equals("0100000041480000"), "UDT returns unchanged blob bytes");
        check(nestedPayload.getAsJsonArray("members").get(1).getAsJsonObject().get("actualValue").getAsFloat() == 12.5f, "UDT members decoded");
        root.type = DBValue.DBValueType.ARRAY; root.children.clear();
        root.children.add(real); real.type = DBValue.DBValueType.REAL;
        CompletableFuture<Object> opaque = session.readSignals(new ArrayList<>(Arrays.asList(root)));
        session.beginSignalRead(); packet = response();
        packet.rootObject.add(new S7CommPlusPacket.Attribute(1, new S7CommPlusPacket.BlobValue(0, new byte[]{(byte)0xff, (byte)0x80, 0})));
        session.finishSignalRead(packet, null);
        JsonObject opaqueResult = GSON.toJsonTree(opaque.get()).getAsJsonObject().getAsJsonObject(root.memAddress);
        check(opaqueResult.get("payloadHex").getAsString().equals("FF8000"), "raw bytes survive member decoding failure");
        check(opaqueResult.has("decodingError") && opaqueResult.getAsJsonArray("members").get(0).getAsJsonObject().get("actualValue").isJsonNull(), "failed decode reports unknown instead of cached values");
        CompletableFuture<Object> malformed = session.readSignals(new ArrayList<>(Arrays.asList(root)));
        session.beginSignalRead(); packet = response();
        packet.rootObject.add(new S7CommPlusPacket.Attribute(1, new S7CommPlusPacket.BoolValue(true)));
        session.finishSignalRead(packet, null); check(malformed.isCompletedExceptionally(), "non-blob response fails instead of returning cached bytes");
    }

    private static void testDevices() throws Exception {
        check(!GSON.fromJson("{\"ip\":\"127.0.0.1\"}", AnalyzerFrontendRequest.class).readDeviceData,
            "older Read PLC requests default hardware discovery off");
        check(GSON.fromJson("{\"readDeviceData\":true}", AnalyzerFrontendRequest.class).readDeviceData,
            "Read PLC accepts hardware discovery flag");
        ObjectMapper mapper = new ObjectMapper();
        JsonNode document = mapper.readTree("{\"IdentContainer\":{\"Ident\":{\"@Name\":\"Drive_x002B_1_x007E_IODevice\",\"Access\":{\"Constant\":{\"@Type\":\"HW_DEVICE\",\"@ValueString\":\"1133\"}}}}}");
        LinkedHashMap<Integer, Device> devices = new LinkedHashMap<>();
        Device.collect(Arrays.asList(document, document), devices);
        check(devices.size() == 1, "hardware IDs are deduplicated across documents");
        check(devices.get(1133).name.equals("Drive+1~IODevice"), "device names are XML-decoded");
        Device.collect(Arrays.asList(mapper.readTree("{\"IdentContainer\":{\"Ident\":[{\"Access\":{\"Constant\":{\"@Type\":\"HW_DEVICE\",\"@ValueString\":\"invalid\"}}}]}}")), devices);
        check(devices.size() == 1, "invalid hardware IDs are ignored");
        Session session = new Session();
        session.devices = new ArrayList<>(devices.values());
        check(GSON.toJson(session.getMachineData()).contains("\"hardwareId\":1133"), "machine export includes devices");
        byte[] rawNetwork = readHexFixture("hardware-three-motors.hex");
        Session captureOwner = new Session();
        PLCS7PlusConn captureConnection = new PLCS7PlusConn(captureOwner, "test", "127.0.0.1", (short)5);
        captureConnection.connectionState = PLCS7PlusConn.ConnectionState.V3_READ_DEVICEDATA_SENT;
        Field expectedSequence = PLCS7PlusConn.class.getDeclaredField("deviceDataSequence");
        expectedSequence.setAccessible(true); expectedSequence.setInt(captureConnection, 5);
        Method capture = PLCS7PlusConn.class.getDeclaredMethod("captureDeviceData", byte[].class);
        capture.setAccessible(true);
        check(!(Boolean)capture.invoke(captureConnection, (Object)rawNetwork) && captureConnection.deviceData == null,
            "unrelated Explore response does not complete hardware capture");
        expectedSequence.setInt(captureConnection, 4);
        check((Boolean)capture.invoke(captureConnection, (Object)rawNetwork)
            && Arrays.equals(captureConnection.rawDeviceData, rawNetwork) && captureConnection.rawDeviceData != rawNetwork
            && captureConnection.deviceData.rootObject.getRelationId() == 2,
            "matching complete Explore response is retained independently of decoded contents");
        check(captureConnection.connectionState == PLCS7PlusConn.ConnectionState.V3_GETVARSUBSTREAMED_ESTABLISHED,
            "hardware capture resumes the original address-book flow");
        testHardware(rawNetwork);
    }

    private static void testHardware(byte[] raw) throws Exception {
        S7CommPlusPacket hardware = S7CommPlusPacket.parseTcpPayload(raw, error -> { throw error; });
        ArrayList<Device> devices = HardwareConfiguration.devices(hardware);
        int[] ids = {1133, 838, 1160}, starts = {5518, 5256, 5548}, inputs = {1144, 849, 1171}, outputs = {1142, 847, 1169};
        String[] ips = {"10.10.13.96", "10.10.13.78", "10.10.13.98"};
        for (int i = 0; i < ids.length; i++) {
            final int index = i;
            Device device = devices.stream().filter(value -> value.hardwareId == ids[index]).findFirst().get();
            check(ips[i].equals(device.ipAddress), "hardware tree associates each motor with its own IP");
            check(device.ioMappings.stream().anyMatch(value -> value.direction.equals("INPUT") && value.ioAddress == starts[index]
                && value.hwIo == inputs[index] && value.deviceId == ids[index]), "input ranges map to the recorded HW_IO and station");
            check(device.ioMappings.stream().anyMatch(value -> value.direction.equals("OUTPUT") && value.ioAddress == starts[index]
                && value.hwIo == outputs[index]), "input and output at the same address retain distinct hardware IDs");
        }
        S7CommPlusPacket discovery = response();
        discovery.saveDeviceData(hardware, raw, true);
        String revision = discovery.getDeviceDataRevision();
        S7CommPlusPacket restored = SessionStore.decompressDiscovery(SessionStore.compressDiscovery(discovery));
        check(restored.isDeviceDataRead() && revision.equals(restored.getDeviceDataRevision())
            && Arrays.equals(raw, restored.getRawDeviceData()), "compressed discovery retains deviceDataRead and the complete raw response");
        check(HardwareConfiguration.devices(restored.getDeviceData()).size() == devices.size(), "parsed hardware tree survives database serialization");
        Session session = new Session(); session.rootObject = restored; session.readDeviceData = true; session.devices = devices;
        PLCS7PlusConn connection = new PLCS7PlusConn(session, "restored", "127.0.0.1", (short)5);
        Field read = PLCS7PlusConn.class.getDeclaredField("deviceDataRead"); read.setAccessible(true);
        check(read.getBoolean(connection) && connection.deviceData == restored.getDeviceData(), "restored connection skips another hardware read");
        String status = GSON.toJson(session.createWebStatusSnapshot());
        check(status.contains("\"hasDeviceData\":true"), "restored session advertises hardware availability for the green badge");
        check(!status.contains("rawDeviceData") && !status.contains("StructuredBlobValue") && !status.contains("encodedPayloadHex"),
            "session WebSocket snapshot omits the full hardware packet");
        String api = GSON.toJson(session.getMachineData());
        check(api.contains("\"ioMappings\"") && !api.contains("rawDeviceData") && !api.contains("StructuredBlobValue"),
            "machine API exports address mappings without the raw hardware tree");
        if (raw.length < 100000) {
            Properties previous = djera.analyzer.helpers.PropUtils.properties;
            ProgramRawDump dump;
            try {
                djera.analyzer.helpers.PropUtils.properties = new Properties();
                djera.analyzer.helpers.PropUtils.properties.setProperty("dump-raw-program", "true");
                dump = new ProgramRawDump("hardware-test");
            } finally { djera.analyzer.helpers.PropUtils.properties = previous; }
            Field outputPath = ProgramRawDump.class.getDeclaredField("path"); outputPath.setAccessible(true);
            java.nio.file.Path path = (java.nio.file.Path)outputPath.get(dump);
            try {
                dump.writeDeviceData(hardware, raw); dump.close();
                String text = new String(java.nio.file.Files.readAllBytes(path), StandardCharsets.UTF_8);
                check(text.contains("HARDWARE CONFIGURATION 0x02 RESPONSE HEX BEGIN") && text.contains("HARDWARE CONFIGURATION OBJECT JSON BEGIN")
                    && text.contains("DEVICE ADDRESS BOOK JSON BEGIN") && text.contains("10.10.13.96"), "text dump includes raw bytes, parsed objects and decoded addresses");
            } finally { dump.close(); java.nio.file.Files.deleteIfExists(path); }
        }
        System.out.println("Hardware configuration: " + devices.size() + " devices; IP, IO mappings and compressed restoration passed");
    }

    private static List<Map<String,Object>> iecTimerCaptures() throws Exception {
        ArrayList<DBValue> fields=IecTimerInspection.members();
        DataBlock block=new DataBlock(126,"TON-test",fields,0x8a0e007eL);
        HashMap<String,DBValue> index=new HashMap<>();
        Method indexRoot=SessionManager.class.getDeclaredMethod("indexBlockRoot",DataBlock.class,HashMap.class);indexRoot.setAccessible(true);indexRoot.invoke(null,block,index);
        DBValue timer=index.get(block.memAddress);
        Session session=new Session();session.ip="test-plc";session.connected=true;session.dbList.add(block);session.updateHashMap(index);
        PLCS7PlusConn connection=new PLCS7PlusConn(session,"timer-captures","127.0.0.1",(short)5);
        Method process=PLCS7PlusConn.class.getDeclaredMethod("processV3",S7CommPlusPacket.class);process.setAccessible(true);
        List<Map<String,Object>> samples=new ArrayList<>();
        String[] files={"iec-ton-complete-response.hex","iec-ton-running-response.hex","iec-ton-complete-later-response.hex"};
        String[] elapsed={"5000","1880","5000"},outputs={"true","false","true"};
        for(int i=0;i<files.length;i++) {
            byte[] capture=readHexFixture(files[i]),original=capture.clone();
            int ipBytes=(capture[0]&15)*4,tcpBytes=((capture[ipBytes+12]&255)>>>4)*4;
            S7CommPlusPacket packet=S7CommPlusPacket.parseTcpPayload(Arrays.copyOfRange(capture,ipBytes+tcpBytes,capture.length));
            check(packet.getMultiVariableError()==null&&packet.rootObject.attributes.size()==1,"Timer capture parses as one successful read");
            S7CommPlusPacket.S7Value value=packet.rootObject.attributes.get(0).value;
            byte[] raw=DataBlock.packedData(value).getValue().clone();
            Map<String,Object> decoding=IecTimerInspection.decode(value);
            Map<?,?> values=(Map<?,?>)decoding.get("values"),layout=(Map<?,?>)decoding.get("layout");
            check(decoding.get("status").equals("OK")&&!GSON.toJson(decoding).toLowerCase(Locale.ROOT).contains("provisional"),"Verified layout has no provisional decoding labels");
            check(values.get("PT").equals("5000")&&values.get("ET").equals(elapsed[i])&&values.get("IN").equals("true")&&values.get("Q").equals(outputs[i]),"Captured timer TIME fields and actual Q bit agree with known PLC values: "+files[i]);
            check(layout.get("PT").equals(8)&&layout.get("ET").equals(12)&&layout.get("flagsByte").equals(16)&&layout.get("Q_bit").equals(2)&&layout.get("Q_source").equals("flags"),"Published layout uses offsets after the type header and the actual Q bit");
            session.peekItem=timer;session.activePeekItem=timer;connection.connectionState=PLCS7PlusConn.ConnectionState.V3_GET_MULTIVARIABLE_PEEK_SENT;process.invoke(connection,packet);
            check(session.lastException.isEmpty()&&session.peekItem==null&&session.activePeekItem==null,"Captured timer Peek completes normally");
            check(fields.get(0).actualValue.equals("true")&&fields.get(1).actualValue.equals("5000")&&fields.get(2).actualValue.equals(outputs[i])&&fields.get(3).actualValue.equals(elapsed[i]),"Peek display fields use the same capture decoding");
            check(fields.stream().allMatch(field->field.lastUpdateTime>0),"Peek publishes fresh display timestamps");
            CompletableFuture<Object> read=session.readSignals(new ArrayList<>(Arrays.asList(timer)));session.beginSignalRead();session.finishSignalRead(packet,null);
            @SuppressWarnings("unchecked") Map<String,Object> sample=(Map<String,Object>)((Map<?,?>)read.get()).get(timer.memAddress);
            check(sample.get("timerValues").equals(values),"Snapshot acquisition returns the captured Q independently from IN");
            check(!sample.containsKey("provisional"),"Timer API samples have no provisional flag");
            check(Arrays.equals(capture,original)&&Arrays.equals(raw,DataBlock.packedData(value).getValue()),"Decoding and Peek leave the original timer bytes unchanged");
            Map<String,Object> exported=new LinkedHashMap<>(sample);exported.put("capture",files[i]);samples.add(exported);
        }
        byte[] raw=java.util.HexFormat.of().parseHex("1f000002000000009dd9cd4c881300005807000003000000");
        raw[20]=4;
        Map<?,?> independent=(Map<?,?>)IecTimerInspection.decode(new S7CommPlusPacket.BlobValue(0,raw)).get("values");
        check(independent.get("IN").equals("false")&&independent.get("Q").equals("true"),"Q remains independent when IN is false");
        byte[] unsupported=raw.clone();unsupported[0]=0;
        check(IecTimerInspection.decode(new S7CommPlusPacket.BlobValue(0,unsupported)).get("status").equals("UNSUPPORTED"),"Unrecognized timer type remains unsupported");
        check(IecTimerInspection.decode(new S7CommPlusPacket.BlobValue(0,Arrays.copyOf(raw,23))).get("status").equals("UNSUPPORTED"),"Truncated timer image remains unsupported");
        return samples;
    }

    private static void timerInspection() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        ArrayList<JsonNode> nodes = new ArrayList<>();
        nodes.add(mapper.readTree("{\"BlockInterface\":{\"Part\":{\"@Kind\":\"Values\",\"Payload\":\"\",\"SubParts\":{\"Part\":{\"@Block\":\"IEC_TIMER\"}}}}}"));
        HashMap<String, DBValue> flat = new HashMap<>();
        ArrayList<DBValue> fields = SessionManager.parseFromJson(nodes, 127, 0x8a0e007fL, flat);
        check(fields.size() == 4 && fields.get(0).name.equals("IN") && fields.get(3).name.equals("ET"), "library-only timer exposes display fields");
        for (DBValue field : fields) check(field.packedOnly && !field.readable && field.missingLid && field.lid.length == 0 && field.offset.isEmpty(), "display fields have no invented addresses or offsets");
        check(flat.isEmpty(), "timer members are not indexed as readable signals");
        DataBlock block = new DataBlock(127, "Timer", fields, 0x8a0e007fL);
        check(block.systemDb, "standalone timer DB is classified as systemDb");
        check(block.optimized == null, "layout starts unknown before packed inspection");
        Method index = SessionManager.class.getDeclaredMethod("indexBlockRoot", DataBlock.class, HashMap.class);
        index.setAccessible(true); index.invoke(null, block, flat);
        DBValue timer = flat.get(block.memAddress);
        check(djera.analyzer.models.IecTimerInspection.isTimer(timer), "timer DB root can be inspected");
        Session session = new Session(); session.ip = "test-plc"; session.dbList.add(block); session.updateHashMap(flat);
        byte[] bytes = new byte[16]; for (int i = 0; i < bytes.length; i++) bytes[i] = (byte)i;
        S7CommPlusPacket packet = response();
        packet.rootObject.add(new S7CommPlusPacket.Attribute(7, new S7CommPlusPacket.BlobValue(31, bytes)));
        session.captureTimerInspection(timer, packet);
        String captured = GSON.toJson(block.packedInspection);
        check(captured.contains("00 01 02 03 04 05 06 07 08 09 0A 0B 0C 0D 0E 0F") && captured.contains("byteLength\":16"), "inspection preserves exact packed bytes");
        check(captured.contains("attributeId\":7"), "inspection preserves returned attribute ID");
        DataBlock rebuilt = new DataBlock(127, "Timer", fields, timer.relationId);
        session.restorePackedInspections(rebuilt, flat);
        check(rebuilt.packedInspection == block.packedInspection, "inspection survives address-book recompilation");
        DBValue nested = new DBValue(); nested.name = "timer"; nested.structName = "IEC_TIMER"; nested.type = DBValue.DBValueType.STRUCT;
        DBValue following = new DBValue(); following.type = DBValue.DBValueType.DINT;
        DBValue.assignOffsets(Arrays.asList(nested, following), 1);
        check(following.offset.equals("DB1.DBD16"), "timer reserves its full 16-byte storage");
        djera.analyzer.models.IecTimerInspection.addDisplayMembers(Arrays.asList(nested));
        check(nested.children.size() == 4 && nested.children.get(0).offset.isEmpty(), "nested timer fields remain display-only");
        nodes.clear();
        nodes.add(mapper.readTree("{\"BlockInterface\":{\"Part\":{\"Payload\":{\"Root\":{\"Member\":{\"@Name\":\"Delay\",\"@RID\":\"0x0200001F\",\"@LID\":\"17\"}}}}}}"));
        flat.clear();
        DBValue declared = SessionManager.parseFromJson(nodes, 1, 0x8a0e0001L, flat).get(0);
        check(declared.readable && declared.children.size() == 4 && flat.get(declared.memAddress) == declared, "nested timer uses its declared parent LID for packed inspection");
        check(flat.size() == 1, "no synthetic member LIDs enter the address index");
        check(!new DataBlock(1, "OrdinaryDB", new ArrayList<>(Arrays.asList(declared)), declared.relationId).systemDb, "ordinary DB containing a timer stays visible");
        // DB126 CPU capture: item 1, Struct(0x17), DB wrapper with optimized blob 5.
        String wire = "01 00 17 00 00 05 FD 01 00 12 02 00 40 1F 06 00 05 88 F0 ED 85 B6 C9 D4 A2 1C 03 00 14 00 00 04 00 14 00 00 05 00 14 00 18 1F 00 00 02 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00";
        wire += " 00"; // Struct item-list terminator, after the 24-byte blob.
        String[] hex = wire.split(" "); byte[] capturedBytes = new byte[hex.length];
        for (int i = 0; i < hex.length; i++) capturedBytes[i] = (byte)Integer.parseInt(hex[i], 16);
        S7CommPlusPacket.Cursor cursor = new S7CommPlusPacket.Cursor(capturedBytes);
        Method parse = S7CommPlusPacket.class.getDeclaredMethod("parseValueGetMultiVar", S7CommPlusPacket.Cursor.class, int.class);
        parse.setAccessible(true);
        S7CommPlusPacket.MultiVarStructValue parsed = (S7CommPlusPacket.MultiVarStructValue)parse.invoke(null, cursor, 3);
        check(cursor.remaining() == 0 && parsed.getInterfaceId() == 1533, "captured GetMultiVariables item is consumed exactly");
        check(parsed.getChildren().size() == 5, "DB wrapper preserves all returned fields");
        check(parsed.getChildren().get(0).inspection().get("value").equals(Long.toString(0x0200401fL)), "CPU returns timer type-information RID");
        check(parsed.getLargestBlob().idNumber == 5 && parsed.getLargestBlob().getValue().length == 24, "CPU returned 24-byte optimized blob, not a bare 16-byte timer");
        ProgramNode timerProgram = new ProgramNode();
        ProgramNode.Network timerNetwork = new ProgramNode.Network(); timerNetwork.refId = "timers";
        ProgramNode.Element timerGate = new ProgramNode.Element(); timerGate.id = "timer";
        timerGate.kind = ProgramNode.ElementKind.FUNCTION; timerGate.instruction = "TON"; timerGate.instanceDbNumber = 127;
        timerNetwork.elements.put(timerGate.id, timerGate); timerProgram.networks.add(timerNetwork);
        for (String member : Arrays.asList("IN", "PT", "Q", "ET")) {
            ProgramNode.Symbol symbol = new ProgramNode.Symbol(); symbol.refId = member;
            symbol.name = "\"" + block.name + "\"." + member; symbol.dbNumber = block.dbNumber;
            symbol.type = member.equals("IN") || member.equals("Q") ? "Bool" : "Time";
            timerProgram.symbols.put(member, symbol);
        }
        ProgramNodeParser.bindAddresses(timerProgram, flat.values(), Arrays.asList(block));
        check(timerGate.timerMemAddress.equals(block.memAddress) && timerGate.logicImplemented, "TON binds to its packed instance DB");
        for (String member : Arrays.asList("IN", "PT", "Q", "ET")) {
            ProgramNode.Symbol symbol = timerProgram.symbols.get(member);
            check(block.memAddress.equals(symbol.memAddress) && block.memAddress.equals(symbol.timerMemAddress)
                && member.equals(symbol.timerMember), "timer member exports packed DB root: " + member);
        }
        check(SignalExplorer.index(Arrays.asList(timerProgram)).get(block.memAddress).get(0).elementId.equals("timer"), "unwired IEC outputs resolve to timer instance writer");
        ProgramNode.Symbol timerOutput = new ProgramNode.Symbol(); timerOutput.memAddress = "target";
        timerProgram.symbols.put("out", timerOutput); timerGate.operandRefs.put("Q", "out"); timerGate.pinDirections.put("Q", "OUTPUT");
        check(djera.session.manager.SignalExplorer.dependencies(djera.session.manager.SignalExplorer.index(Arrays.asList(timerProgram)).get("target")).contains(block.memAddress), "timer packed instance is included in snapshot dependencies");
        session.connected = true;
        CompletableFuture<Object> timerRead = session.readSignals(new ArrayList<>(Arrays.asList(timer)));
        check(session.beginSignalRead().get(0) == timer, "timer root can be queued without invented member LIDs");
        S7CommPlusPacket timerResponse = response(); timerResponse.rootObject.add(new S7CommPlusPacket.Attribute(1, parsed));
        session.finishSignalRead(timerResponse, null);
        check(GSON.toJson(timerRead.get()).contains("timerValues"), "fresh packed reading exposes decoded timer fields to ladder snapshots");
        JsonObject timerSample = GSON.toJsonTree(timerRead.get()).getAsJsonObject()
            .getAsJsonObject(timer.memAddress);
        check(timerSample.get("rawResponse").equals(GSON.toJsonTree(parsed.inspection())), "Timer response retains all raw wrapper segments");
        byte[] unknownPayload = new byte[20]; unknownPayload[0] = 42; unknownPayload[19] = (byte)255;
        S7CommPlusPacket.BlobValue directTimer = new S7CommPlusPacket.BlobValue(0, unknownPayload);
        CompletableFuture<Object> unsupportedTimer = session.readSignals(new ArrayList<>(Arrays.asList(timer)));
        session.beginSignalRead();
        S7CommPlusPacket unsupportedResponse = response();
        unsupportedResponse.rootObject.add(new S7CommPlusPacket.Attribute(1, directTimer));
        session.finishSignalRead(unsupportedResponse, null);
        JsonObject unsupportedSample = GSON.toJsonTree(unsupportedTimer.get()).getAsJsonObject().getAsJsonObject(timer.memAddress);
        check(unsupportedSample.getAsJsonObject("timerDecoding").get("status").getAsString().equals("UNSUPPORTED"), "Unknown timer layout remains undecoded");
        check(unsupportedSample.getAsJsonObject("rawResponse").get("byteLength").getAsInt() == 20,
            "Unsupported timer exposes exact CPU blob length");
        check(unsupportedSample.get("rawResponse").equals(GSON.toJsonTree(directTimer.inspection())),
            "Unsupported timer exposes unchanged CPU bytes and encoding metadata");

        byte[] compactBytes = new byte[]{(byte)0xB7, 0x24, (byte)0xEA, 0x46, 0, 0, 0x0F, (byte)0xA0, 0, 0, 0, 0, 0};
        for (int flags : new int[]{0, 2, 4, 6}) {
            compactBytes[12] = (byte)flags;
            S7CommPlusPacket.BlobValue compactTimer = typedPacked(0, 3, 13, compactBytes);
            CompletableFuture<Object> compactRead = session.readSignals(new ArrayList<>(Arrays.asList(timer)));
            session.beginSignalRead();
            S7CommPlusPacket compactResponse = response(); compactResponse.rootObject.add(new S7CommPlusPacket.Attribute(1, compactTimer));
            session.finishSignalRead(compactResponse, null);
            JsonObject sample = GSON.toJsonTree(compactRead.get()).getAsJsonObject().getAsJsonObject(timer.memAddress);
            JsonObject decoded = sample.getAsJsonObject("timerDecoding"), values = sample.getAsJsonObject("timerValues");
            check(decoded.get("status").getAsString().equals("OK") && decoded.get("provisional").getAsBoolean(), "Compact layout is explicitly provisional");
            check(values.get("PT").getAsString().equals("4000") && values.get("ET").getAsString().equals("0"), "Compact time offsets use big-endian milliseconds");
            check(values.get("IN").getAsBoolean() == ((flags & 2) != 0) && values.get("Q").getAsBoolean() == ((flags & 4) != 0), "Provisional IN and Q bits remain independent");
            check(sample.get("rawResponse").equals(GSON.toJsonTree(compactTimer.inspection())), "Compact CPU bytes and metadata remain unchanged");
            check(decoded.getAsJsonObject("layout").get("flagsByte").getAsInt() == 12, "Compact offsets are exported for verification");
        }
        ByteBuffer.wrap(compactBytes).order(ByteOrder.BIG_ENDIAN).putInt(4, -1).putInt(8, 1880);
        Map<String, Object> compactValues = (Map<String, Object>)IecTimerInspection.decode(typedPacked(0, 3, 13, compactBytes)).get("values");
        check(compactValues.get("PT").equals("-1") && compactValues.get("ET").equals("1880"), "Compact TIME fields preserve signed and nonzero elapsed values");

        S7CommPlusPacket capturedPacket = response();
        capturedPacket.rootObject.add(new S7CommPlusPacket.Attribute(1, parsed));
        session.captureTimerInspection(timer, capturedPacket);
        check(Boolean.TRUE.equals(block.optimized), "optimized blob marks the inspected DB optimized");
        session.restorePackedInspections(rebuilt, flat);
        check(Boolean.TRUE.equals(rebuilt.optimized), "layout survives address-book rebuild");
        parsed.getLargestBlob().idNumber = 3;
        session.capturePackedInspection(timer, capturedPacket, false);
        check(Boolean.TRUE.equals(block.optimized), "Peek preserves the known DB layout until address-book reread");
        parsed.getLargestBlob().idNumber = 5;
        DBValue nestedInspection = new DBValue(); nestedInspection.lid = new long[] {17};
        check(Session.packedLayout(nestedInspection, parsed) == null, "nested packed responses cannot classify the containing DB");
        session.captureTimerInspection(timer, capturedPacket);
        check(fields.get(0).actualValue.equals("false") && fields.get(1).actualValue.equals("0"), "CPU zero capture receives decoded values");
        byte[] verified = new byte[] {31, 0, 0, 2, 0, 0, 0, 0, 77, 66, 55, 44, (byte)232, 3, 0, 0, (byte)250, 0, 0, 0, 6, 0, 0, 0};
        S7CommPlusPacket known = response();
        known.rootObject.add(new S7CommPlusPacket.Attribute(1, new S7CommPlusPacket.BlobValue(0, verified)));
        session.captureTimerInspection(timer, known);
        check(fields.get(0).actualValue.equals("true") && fields.get(2).actualValue.equals("true"), "verified IN and Q bit masks");
        check(fields.get(1).actualValue.equals("1000") && fields.get(3).actualValue.equals("250"), "verified little-endian TIME values in milliseconds");
        check(((Map<?,?>)block.packedInspection.get("decoding")).get("status").equals("OK"), "export identifies the verified layout");
        check(Arrays.equals(verified, ((S7CommPlusPacket.BlobValue)known.rootObject.attributes.get(0).value).getValue()), "decoding never changes raw bytes");
        verified[20] = 2;
        java.nio.ByteBuffer.wrap(verified).order(java.nio.ByteOrder.LITTLE_ENDIAN).putInt(12, -1000);
        known = response(); known.rootObject.add(new S7CommPlusPacket.Attribute(1, new S7CommPlusPacket.BlobValue(0, verified)));
        session.captureTimerInspection(timer, known);
        check(fields.get(0).actualValue.equals("true") && fields.get(2).actualValue.equals("false") && fields.get(1).actualValue.equals("-1000"), "Q is independent of IN and TIME remains signed");
        verified[20] = 4; // Q bit set while IN is clear.
        known = response(); known.rootObject.add(new S7CommPlusPacket.Attribute(1, new S7CommPlusPacket.BlobValue(0, verified)));
        session.captureTimerInspection(timer, known);
        check(fields.get(0).actualValue.equals("false") && fields.get(2).actualValue.equals("true"), "Captured Q stays true when IN is false");
        check(Arrays.equals(verified, ((S7CommPlusPacket.BlobValue)known.rootObject.attributes.get(0).value).getValue()), "Bit decoding preserves raw payload");
        session.captureTimerInspection(timer, packet);
        check(Boolean.TRUE.equals(block.optimized), "direct unclassified blob preserves the previously established DB layout");
        check(fields.get(0).actualValue.isEmpty() && fields.get(1).lastUpdateTime == 0, "unsupported payload clears stale readings and retains raw capture");
    }

    private static void optimizedDB123() throws Exception {
        DBValue[] fields;
        try (java.io.Reader file = new java.io.InputStreamReader(new java.io.FileInputStream("electron/tests/fixtures/db123-optimized-fields.json"), StandardCharsets.UTF_8)) {
            fields = GSON.fromJson(file, DBValue[].class);
        }
        String hex = new String(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get("electron/tests/fixtures/db123-optimized-payload.hex")), StandardCharsets.UTF_8).trim();
        String[] parts = hex.split("\\s+"); byte[] payload = new byte[parts.length];
        for (int i = 0; i < parts.length; i++) payload[i] = (byte)Integer.parseInt(parts[i], 16);
        check(payload.length == 140 && fields.length == 63, "captured DB123 fixture sizes");
        check(Session.optimizedDataOffset(payload, Arrays.asList(fields)) == 8, "DB123 zero-origin table excludes the eight-byte packed prefix");
        S7CommPlusPacket.BlobValue blob = new S7CommPlusPacket.BlobValue(0, payload); blob.idNumber = 5;
        java.lang.reflect.Constructor<S7CommPlusPacket.MultiVarStructValue> ctor = S7CommPlusPacket.MultiVarStructValue.class.getDeclaredConstructor(int.class, int.class, long.class, List.class, byte[].class);
        ctor.setAccessible(true);
        S7CommPlusPacket.MultiVarStructValue wrapper = ctor.newInstance(0, 1, 1533L, Arrays.asList(blob), new byte[0]);
        S7CommPlusPacket packet = response(); packet.rootObject.add(new S7CommPlusPacket.Attribute(1, wrapper));
        HashMap<String, DBValue> index = new HashMap<>(); Map<String, DBValue> named = new HashMap<>();
        for (DBValue field : fields) { index.put(field.memAddress, field); named.put(field.name, field); }
        Session session = new Session(); session.updateHashMap(index);
        session.updatePackedVariables(null, packet, new ArrayList<>(Arrays.asList(fields)));
        check(named.get("Set_pos").actualValue.equals("0.0"), "type prefix is not decoded as first REAL");
        check(named.get("Act_pos").actualValue.equals("167773.42") && named.get("Act_speed").actualValue.equals("10066.33"), "captured REAL values use corrected data origin");
        Set<String> enabled = new HashSet<>();
        for (DBValue field : fields) if (field.type == DBValue.DBValueType.BOOL && field.actualValue.equals("true")) enabled.add(field.name);
        check(enabled.equals(new HashSet<>(Arrays.asList("RelPos_TP", "Dig_1", "Dig_3"))), "BOOLs use the same corrected origin");
        check(Arrays.equals(payload, blob.getValue()), "raw packed bytes stay unchanged");
        ProgramNode program = new ProgramNode();
        DataBlock block = new DataBlock(123, "M_EA30+470+1+LIFT", new ArrayList<>(Arrays.asList(fields)), 0x8a0e007bL);
        for (DBValue field : fields) {
            ProgramNode.Symbol symbol = new ProgramNode.Symbol(); symbol.type = field.type.name();
            symbol.name = "\"" + block.name + "\"." + field.name;
            long bits = Long.parseLong(field.reportedOffset) + 64;
            symbol.address = "%DB123.DB" + (field.type == DBValue.DBValueType.BOOL ? "X" + bits / 8 + "." + bits % 8 : "D" + bits / 8);
            program.symbols.put(field.name, symbol);
            field.applyOptimizedLayout(true, 123);
        }
        ProgramNodeParser.bindAddresses(program, Arrays.asList(fields), Arrays.asList(block));
        for (DBValue field : fields) check(field.memAddress.equals(program.symbols.get(field.name).memAddress), "qualified name binding agrees with flat list for " + field.name);
        check(program.symbols.get("Switch_on").memAddress.equals("8A0E007B-0009"), "Switch_on must not bind to Auto_speed LID 17");
        check(named.get("Act_pos").offset.equals("ODB123.DBD448"), "optimized debug address uses decimal bit offset");
        check(program.symbols.get("Act_pos").address.equals("ODB123.DBD448"), "program export uses optimized debug address too");
        check(named.get("Switch_on").offset.equals("ODB123.DBX736"), "BOOL debug address does not convert bits to bytes");
        byte[] direct = Arrays.copyOfRange(payload, 8, payload.length);
        check(Session.optimizedDataOffset(direct, Arrays.asList(fields)) == 0, "headerless payload is not shifted");
        check(Session.optimizedDataOffset(Arrays.copyOf(payload, 139), Arrays.asList(fields)) == 0, "inexact layout does not trigger prefix inference");
        DBValue existing = new DBValue(); existing.type = DBValue.DBValueType.REAL; existing.reportedOffset = "32";
        check(Session.optimizedDataOffset(new byte[16], Arrays.asList(existing)) == 0, "existing offset tables already including a prefix are preserved");
    }

    private static S7CommPlusPacket.MultiVarStructValue instanceEnvelope(long typeRid, byte[] payload) throws Exception {
        S7CommPlusPacket.BlobValue blob=new S7CommPlusPacket.BlobValue(0,payload);blob.idNumber=5;
        Constructor<S7CommPlusPacket.MultiVarStructValue> constructor=S7CommPlusPacket.MultiVarStructValue.class.getDeclaredConstructor(int.class,int.class,long.class,List.class,byte[].class);
        constructor.setAccessible(true);
        return constructor.newInstance(0,1,1533L,Arrays.asList(new S7CommPlusPacket.RidValue(0,typeRid,1),blob),new byte[0]);
    }

    private static void optimizedInstancePrefix() throws Exception {
        byte[] captured=readHexFixture("xc-statistics-root-response.hex"),unchanged=captured.clone();
        S7CommPlusPacket packet=parseCapturedArray(captured);
        S7CommPlusPacket.MultiVarStructValue response=(S7CommPlusPacket.MultiVarStructValue)packet.rootObject.attributes.get(0).value;
        check(Boolean.TRUE.equals(DataBlock.detectOptimizedLayout(response)),"Captured whole DB is already classified optimized");
        S7CommPlusPacket.BlobValue blob=DataBlock.packedData(response);
        check(blob.idNumber==5&&blob.getValue().length==108332,"Whole-DB envelope selects its optimized section");
        ArrayList<JsonNode> documents=new ArrayList<>();
        new ObjectMapper().readTree(new File("electron/tests/fixtures/xc-statistics-interface.json")).forEach(documents::add);
        HashMap<String,DBValue> index=new HashMap<>();
        ArrayList<DBValue> fields=SessionManager.parseFromJson(documents,26,0x8a0e001aL,index);
        DBValue root=new DBValue();root.type=DBValue.DBValueType.STRUCT;root.children=fields;root.lid=new long[0];root.memAddress="8A0E001A";root.relationId=0x8a0e001aL;root.readable=true;index.put(root.memAddress,root);
        ArrayList<DBValue> flat=DBValue.flattenChildren(root);
        check(flat.stream().anyMatch(v->v.packedOnly),"Real layout retains timer placeholders without byte offsets");
        check(Session.optimizedDataOffset(response,flat)==4,"Instance type RID verifies the four-byte prefix even with incomplete timer ranges and trailing state");
        Session session=new Session();session.ip="test-plc";session.connected=true;session.updateHashMap(index);
        DataBlock block=new DataBlock(26,"XC_STATISTICS",fields,root.relationId);block.optimized=true;session.dbList.add(block);
        session.capturePackedInspection(root,packet,false);
        check(root.packedInspection.get("packedDataOffset").equals(4),"Inspection reports the same origin used by the decoder");
        session.updatePackedVariables(null,packet,flat);
        check(session.lastException.isEmpty(),"Whole-DB Peek completes without a packed decoding error");
        String epoch="1970-01-01T00:00:00.000000000";
        check(index.get("8A0E001A-000B-0000-0001-000A").actualValue.equals(epoch),"First board DTL starts after the four-byte header");
        check(index.get("8A0E001A-000B-0064-0001-000A").actualValue.equals(epoch),"Last board DTL uses the same origin and the declared array stride");
        check(index.get("8A0E001A-001B").actualValue.equals(epoch),"Standalone time uses the corrected origin");
        check(index.get("8A0E001A-001C").actualValue.equals("2012-09-12T02:14:14.116409186"),"Captured system_time decodes its calendar fields and nanoseconds correctly");
        byte[] changed=blob.getValue().clone();
        Map<String,String> sentinels=new LinkedHashMap<>();
        sentinels.put("8A0E001A-000B-0000-0001-000C-000A-0000-0001-000F","12.5");
        sentinels.put("8A0E001A-000B-0064-0001-000C-000A-005A-0001-000F","-7.25");
        sentinels.put("8A0E001A-0043-00FA","99.75");
        for(Map.Entry<String,String> entry:sentinels.entrySet()) {
            DBValue field=flat.stream().filter(v->v.memAddress.equals(entry.getKey())).findFirst().get();
            java.nio.ByteBuffer.wrap(changed).order(java.nio.ByteOrder.LITTLE_ENDIAN).putFloat(4+Integer.parseInt(field.reportedOffset)/8,Float.parseFloat(entry.getValue()));
        }
        S7CommPlusPacket modified=response();modified.rootObject.add(new S7CommPlusPacket.Attribute(1,replaceDataSections(response,Collections.singletonMap(5L,changed))));
        session.updatePackedVariables(null,modified,flat);
        for(Map.Entry<String,String> entry:sentinels.entrySet())check(index.get(entry.getKey()).actualValue.equals(entry.getValue()),"Numeric fields across the whole DB share the corrected origin: "+entry.getKey());
        CompletableFuture<Object> read=session.readSignals(new ArrayList<>(Arrays.asList(root)));session.beginSignalRead();session.finishSignalRead(packet,null);
        JsonObject reading=GSON.toJsonTree(read.get()).getAsJsonObject().getAsJsonObject(root.memAddress);
        check(!reading.has("decodingError"),"Multi-trace uses the same four-byte origin despite skipped timer internals");
        JsonObject date=null;for(JsonElement member:reading.getAsJsonArray("members"))if(member.getAsJsonObject().get("memAddress").getAsString().equals("8A0E001A-001C"))date=member.getAsJsonObject();
        check(date!=null&&date.get("actualValue").getAsString().equals("2012-09-12T02:14:14.116409186"),"Multi-trace system_time agrees with Peek");
        check(Arrays.equals(unchanged,captured),"Original whole-DB capture is unchanged");

        DBValue real=new DBValue();real.type=DBValue.DBValueType.REAL;real.reportedOffset="0";
        DBValue integer=new DBValue();integer.type=DBValue.DBValueType.INT;integer.reportedOffset="32";
        DBValue timer=new DBValue();timer.type=DBValue.DBValueType.BOOL;timer.packedOnly=true;
        ArrayList<DBValue> unrelated=new ArrayList<>(Arrays.asList(real,integer,timer));
        for(long typeRid:new long[]{0x93000001L,0x93012345L,0x9300abcdL}) {
            byte[] bytes=new byte[64];java.nio.ByteBuffer data=java.nio.ByteBuffer.wrap(bytes).order(java.nio.ByteOrder.LITTLE_ENDIAN);
            data.putInt(0,(int)(typeRid&0x0fffffffL));data.putFloat(4,12.5f);data.putShort(8,(short)-7);
            check(Session.optimizedDataOffset(instanceEnvelope(typeRid,bytes),unrelated)==4,"Unrelated FB type identifiers get the same generic header handling");
            check(Session.optimizedDataOffset(instanceEnvelope(typeRid+1,bytes),unrelated)==0,"Mismatched type RID does not shift the data");
            real.reportedOffset="32";check(Session.optimizedDataOffset(instanceEnvelope(typeRid,bytes),unrelated)==0,"Offsets already including a header are preserved");real.reportedOffset="0";
            check(Session.optimizedDataOffset(new S7CommPlusPacket.BlobValue(0,bytes),unrelated)==0,"Direct structure blobs never acquire a whole-DB prefix");
            S7CommPlusPacket.Struct standard=new S7CommPlusPacket.Struct(0,1533,0);S7CommPlusPacket.BlobValue standardData=new S7CommPlusPacket.BlobValue(0,bytes);standardData.idNumber=3;standard.add(1,new S7CommPlusPacket.RidValue(typeRid));standard.add(3,standardData);
            check(Session.optimizedDataOffset(standard,unrelated)==0,"Standard data never receives optimized prefix handling");
        }
        byte[] directBytes=java.nio.ByteBuffer.allocate(6).putFloat(12.5f).putShort((short)-7).array();
        S7CommPlusPacket direct=response();direct.rootObject.add(new S7CommPlusPacket.Attribute(1,typedPacked(0,2,6,directBytes)));
        Method decode=Session.class.getDeclaredMethod("decodePackedResponse",S7CommPlusPacket.S7Value.class,ArrayList.class);decode.setAccessible(true);
        check(decode.invoke(null,direct.rootObject.attributes.get(0).value,new ArrayList<>(Arrays.asList(real,integer))).equals(Arrays.asList("12.5","-7")),"Direct big-endian typed structures retain their zero prefix and numeric values");
        optimizedDB123();optimizedDB63(false);
    }

    private static void optimizedDB63() throws Exception {
        optimizedDB63(true);
    }

    private static S7CommPlusPacket.MultiVarStructValue replaceDataSections(S7CommPlusPacket.MultiVarStructValue original, Map<Long,byte[]> replacements) throws Exception {
        List<S7CommPlusPacket.S7Value> parts=new ArrayList<>();
        for(S7CommPlusPacket.S7Value value:original.getChildren()) {
            if(replacements.containsKey(value.idNumber)) {
                byte[] bytes=replacements.get(value.idNumber);if(bytes==null)continue;
                S7CommPlusPacket.BlobValue blob=new S7CommPlusPacket.BlobValue(0,bytes);blob.idNumber=value.idNumber;parts.add(blob);
            } else parts.add(value);
        }
        Constructor<S7CommPlusPacket.MultiVarStructValue> constructor=S7CommPlusPacket.MultiVarStructValue.class.getDeclaredConstructor(int.class,int.class,long.class,List.class,byte[].class);
        constructor.setAccessible(true);return constructor.newInstance(0,1,1533L,parts,new byte[0]);
    }

    private static void retainedDb() throws Exception {
        byte[] capture=readHexFixture("db97-master-response.hex"),unchanged=capture.clone();
        S7CommPlusPacket packet=S7CommPlusPacket.parseTcpPayload(Arrays.copyOfRange(capture,40,capture.length));
        S7CommPlusPacket.MultiVarStructValue envelope=(S7CommPlusPacket.MultiVarStructValue)packet.rootObject.attributes.get(0).value;
        ArrayList<JsonNode> documents=new ArrayList<>();new ObjectMapper().readTree(new File("electron/tests/fixtures/db97-master-interface.json")).forEach(documents::add);
        HashMap<String,DBValue> index=new HashMap<>();ArrayList<DBValue> fields=SessionManager.parseFromJson(documents,97,0x8a0e0061L,index);
        DBValue hw=index.get("8A0E0061-0009"),allow=index.get("8A0E0061-0034");
        check(DBValue.DBValueType.fromRid("0x02000095")==DBValue.DBValueType.WORD&&hw!=null&&hw.type==DBValue.DBValueType.WORD&&hw.readable,"HW_IO is discovered as an independently readable unsigned sixteen-bit hardware identifier");
        check(Boolean.TRUE.equals(hw.retained)&&Boolean.FALSE.equals(allow.retained),"Captured Remanence selects retained HW_IO and volatile Excenter-FeedAllw");
        DBValue root=new DBValue();root.type=DBValue.DBValueType.STRUCT;root.children=fields;root.memAddress="8A0E0061";root.lid=new long[0];root.relationId=0x8a0e0061L;root.readable=true;index.put(root.memAddress,root);
        ArrayList<DBValue> flat=DBValue.flattenChildren(root);
        check(flat.size()==48&&flat.stream().filter(v->Boolean.TRUE.equals(v.retained)).count()==47,"Flattened layout preserves the 47 retained fields and one volatile field");
        Session session=new Session();session.ip="test-plc";session.connected=true;session.updateHashMap(index);
        DataBlock block=new DataBlock(97,"M-Master",fields,root.relationId);block.optimized=true;session.updateDbList(new ArrayList<>(Arrays.asList(block)));
        session.peekItem=root;session.activePeekItem=root;
        PLCS7PlusConn connection=new PLCS7PlusConn(session,"db97-test","127.0.0.1",(short)5);connection.connectionState=PLCS7PlusConn.ConnectionState.V3_GET_MULTIVARIABLE_PEEK_SENT;
        Method process=PLCS7PlusConn.class.getDeclaredMethod("processV3",S7CommPlusPacket.class);process.setAccessible(true);process.invoke(connection,packet);
        check(session.lastException.isEmpty()&&session.peekItem==null&&hw.actualValue.equals("0")&&allow.actualValue.equals("false"),"Real DB97 Peek decodes both data sections without a payload bounds failure");
        check(flat.stream().allMatch(v->index.get(v.memAddress).lastUpdateTime>0),"All 48 DB97 fields receive fresh values");
        check(root.packedInspection.get("packedDataOffset").equals(0),"DB97 volatile offsets already account for their type header");

        Map<Long,byte[]> sections=new HashMap<>();
        for(S7CommPlusPacket.S7Value value:envelope.getChildren())if(value instanceof S7CommPlusPacket.BlobValue blob)sections.put(value.idNumber,blob.getValue().clone());
        check(sections.get(4L).length==108&&sections.get(5L).length==6,"Captured DB97 has distinct 108-byte retained and six-byte volatile images");
        java.nio.ByteBuffer retained=java.nio.ByteBuffer.wrap(sections.get(4L)).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        retained.putShort(Integer.parseInt(hw.reportedOffset)/8,(short)0xabcd);
        DBValue real=flat.stream().filter(v->v.type==DBValue.DBValueType.REAL&&v.reportedOffset.equals("0")).findFirst().get();
        retained.putFloat(0,12.5f);
        DBValue switchOn=index.get("8A0E0061-000A");sections.get(4L)[Integer.parseInt(switchOn.reportedOffset)/8]=1;
        sections.get(5L)[Integer.parseInt(allow.reportedOffset)/8]=1;
        S7CommPlusPacket modified=response();modified.rootObject.add(new S7CommPlusPacket.Attribute(1,replaceDataSections(envelope,sections)));
        session.updatePackedVariables(null,modified,flat);
        check(session.lastException.isEmpty()&&hw.actualValue.equals("43981")&&index.get(real.memAddress).actualValue.equals("12.5")&&switchOn.actualValue.equals("true")&&allow.actualValue.equals("true"),"Nonzero retained WORD/REAL/BOOL and volatile BOOL verify section selection, unsigned values and little-endian decoding");
        CompletableFuture<Object> read=session.readSignals(new ArrayList<>(Arrays.asList(root)));session.beginSignalRead();session.finishSignalRead(modified,null);
        JsonObject sample=GSON.toJsonTree(read.get()).getAsJsonObject().getAsJsonObject(root.memAddress);
        check(!sample.has("decodingError")&&sample.getAsJsonArray("members").size()==48,"Multi-trace uses the same mixed-section decoder");
        JsonObject hwSample=null;for(JsonElement member:sample.getAsJsonArray("members"))if(member.getAsJsonObject().get("memAddress").getAsString().equals(hw.memAddress))hwSample=member.getAsJsonObject();
        check(hwSample!=null&&hwSample.get("actualValue").getAsString().equals("43981"),"HW_IO API member reading agrees with Peek");

        Method decode=Session.class.getDeclaredMethod("decodePackedResponse",S7CommPlusPacket.S7Value.class,ArrayList.class);decode.setAccessible(true);
        Map<Long,byte[]> missing=new HashMap<>();missing.put(4L,null);
        try {decode.invoke(null,replaceDataSections(envelope,missing),flat);throw new AssertionError("Missing retained section accepted");}
        catch(InvocationTargetException expected) {check(expected.getCause().getMessage().contains("Retained DB data section is missing"),"Missing retained bytes do not fall back to volatile data");}

        ArrayList<DBValue> one=new ArrayList<>(Arrays.asList(hw));
        byte[] headerOnly=Arrays.copyOf(sections.get(5L),4);
        Map<Long,byte[]> retainedOnly=new HashMap<>();retainedOnly.put(5L,headerOnly);
        S7CommPlusPacket.MultiVarStructValue onlyRetained=replaceDataSections((S7CommPlusPacket.MultiVarStructValue)modified.rootObject.attributes.get(0).value,retainedOnly);
        check(Boolean.TRUE.equals(DataBlock.detectOptimizedLayout(onlyRetained))&&decode.invoke(null,onlyRetained,one).equals(Arrays.asList("43981")),"Optimized retained-only DBs remain optimized when volatile section contains only its header");

        DBValue directHw=new DBValue();directHw.type=DBValue.DBValueType.WORD;directHw.reportedOffset="0";directHw.retained=true;
        S7CommPlusPacket.BlobValue direct=typedPacked(0,2,2,new byte[]{(byte)0xab,(byte)0xcd});
        check(decode.invoke(null,direct,new ArrayList<>(Arrays.asList(directHw))).equals(Arrays.asList("43981")),"Direct typed structures decode their own payload rather than applying whole-DB retention routing");
        byte[] standard=new byte[82];java.nio.ByteBuffer.wrap(standard).putShort(0,(short)0x1234);
        Constructor<S7CommPlusPacket.MultiVarStructValue> ctor=S7CommPlusPacket.MultiVarStructValue.class.getDeclaredConstructor(int.class,int.class,long.class,List.class,byte[].class);ctor.setAccessible(true);
        S7CommPlusPacket.BlobValue standardBlob=new S7CommPlusPacket.BlobValue(0,standard);standardBlob.idNumber=3;
        List<S7CommPlusPacket.S7Value> standardParts=new ArrayList<>(envelope.getChildren());standardParts.removeIf(v->v.idNumber==3);standardParts.add(standardBlob);
        S7CommPlusPacket.MultiVarStructValue standardResponse=ctor.newInstance(0,1,1533L,standardParts,new byte[0]);
        check(Boolean.FALSE.equals(DataBlock.detectOptimizedLayout(standardResponse))&&decode.invoke(null,standardResponse,one).equals(Arrays.asList("4660")),"Standard section takes precedence and uses standard offsets and big-endian values even for retained declarations");

        String knownHash=session.schemaHash;session.updateObservingValues(one);String observingHash=session.observingHash;
        hw.retained=false;session.updateDbList(new ArrayList<>(session.dbList));session.updateObservingValues(one);
        check(!knownHash.equals(session.schemaHash)&&observingHash.equals(session.observingHash),"Retention metadata invalidates schema caches without changing the frontend observing-hash algorithm");hw.retained=true;
        String inherited="""
            {"BlockInterface":{"Part":{"Payload":{"Root":{"Member":[
              {"@Name":"retained-array","@LID":"1","@Type":"Array[0..1] of Int","@Remanence":"Retain","@StdO":"0"},
              {"@Name":"retained-struct","@LID":"2","@Remanence":"Retain","@StdO":"32","Member":[
                {"@Name":"inherited","@LID":"1","@RID":"0x02000095","@StdO":"0"},
                {"@Name":"override","@LID":"2","@RID":"0x02000001","@Remanence":"NonRetain","@StdO":"16"}]}
            ]}}}}}
            """;
        HashMap<String,DBValue> inheritedIndex=new HashMap<>();
        ArrayList<DBValue> nested=SessionManager.parseFromJson(new ArrayList<>(Arrays.asList(new ObjectMapper().readTree(inherited))),7,0x8a0e0007L,inheritedIndex);
        check(nested.get(0).children.stream().allMatch(v->Boolean.TRUE.equals(v.retained))&&Boolean.TRUE.equals(nested.get(1).children.get(0).retained)&&Boolean.FALSE.equals(nested.get(1).children.get(1).retained),"Arrays and nested structs inherit retention with explicit child overrides");
        check(Arrays.equals(capture,unchanged),"Captured packet remains unchanged by per-member routing");
    }

    private static void optimizedDB63(boolean includeFullResponseCaptures) throws Exception {
        DBValue root = new DBValue();
        try (java.io.Reader file = new java.io.InputStreamReader(new java.io.FileInputStream("electron/tests/fixtures/db63-optimized-fields.json"), StandardCharsets.UTF_8)) {
            root.children = new ArrayList<>(Arrays.asList(GSON.fromJson(file, DBValue[].class)));
        }
        String hex = new String(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get("electron/tests/fixtures/db63-optimized-payload.hex")), StandardCharsets.UTF_8).trim();
        String[] parts = hex.split("\\s+"); byte[] payload = new byte[parts.length];
        for (int i = 0; i < parts.length; i++) payload[i] = (byte)Integer.parseInt(parts[i], 16);
        ArrayList<DBValue> flat = DBValue.flattenChildren(root);
        check(payload.length == 100 && Session.optimizedDataOffset(payload, flat) == 8, "DB63 recognizes prefix despite trailing alignment padding");
        S7CommPlusPacket.BlobValue blob = new S7CommPlusPacket.BlobValue(0, payload); blob.idNumber = 5;
        java.lang.reflect.Constructor<S7CommPlusPacket.MultiVarStructValue> ctor = S7CommPlusPacket.MultiVarStructValue.class.getDeclaredConstructor(int.class, int.class, long.class, List.class, byte[].class);
        ctor.setAccessible(true);
        S7CommPlusPacket packet = response(); packet.rootObject.add(new S7CommPlusPacket.Attribute(1,
            ctor.newInstance(0, 1, 1533L, Arrays.asList(blob), new byte[0])));
        HashMap<String, DBValue> index = new HashMap<>();
        for (DBValue field : flat) index.put(field.memAddress, field);
        Session session = new Session(); session.updateHashMap(index);
        session.updatePackedVariables(null, packet, flat);
        check(flat.stream().allMatch(field -> field.lastUpdateTime > 0), "all packed DB63 values were published");
        int verified = 0;
        for (DBValue field : flat) {
            if (field.name.equals("ACC") && field.lid.length == 1) { check(field.actualValue.equals("1.0"), "ACC uses corrected byte origin"); verified++; }
            if (field.name.equals("DCC") && field.lid.length == 1) { check(field.actualValue.equals("2.0"), "DCC uses corrected byte origin"); verified++; }
            if (field.name.equals("Set_speed") && field.lid.length == 3) { check(field.actualValue.equals("10.0"), "nested mirror Set_speed includes parent offsets and prefix"); verified++; }
        }
        check(verified == 3, "all reference fields were found");
        // The committed schema/payload pair independently verifies the eight-byte
        // whole-DB format; older full-response replay also needs its extra captures.
        if (!includeFullResponseCaptures) return;
        S7CommPlusPacket fullRoot = S7CommPlusPacket.parseS7CommPlus(readHexFixture("db63-root-response.hex"));
        check(fullRoot.rootObject != null && fullRoot.rootObject.attributes.size() == 1, "full root response parses");
        S7CommPlusPacket.MultiVarStructValue rootValue = (S7CommPlusPacket.MultiVarStructValue)fullRoot.rootObject.attributes.get(0).value;
        check(Arrays.equals(rootValue.getLargestBlob().getValue(), payload), "full root response has the captured 100-byte data blob");
        session.updatePackedVariables(null, fullRoot, flat);
        DBValue mirror = root.children.get(root.children.size() - 1).children.get(3);
        Map<String, String> rootMirrorValues = new HashMap<>();
        for (DBValue field : DBValue.flattenChildren(mirror)) rootMirrorValues.put(field.memAddress, index.get(field.memAddress).actualValue);
        String mirrorHex = new String(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get("electron/tests/fixtures/db63-mirror-payload.hex")), StandardCharsets.UTF_8).trim();
        String[] mirrorParts = mirrorHex.split("\\s+"); byte[] mirrorBytes = new byte[mirrorParts.length];
        for (int i = 0; i < mirrorParts.length; i++) mirrorBytes[i] = (byte)Integer.parseInt(mirrorParts[i], 16);
        ByteArrayOutputStream wire = new ByteArrayOutputStream();
        wire.write(new byte[] {1, 0, 0x17, (byte)0x91, 0, 0, 2}); // item, datatype, type RID
        wire.write(new byte[8]); wire.write(2); wire.write(mirrorBytes.length); wire.write(mirrorBytes);
        Method parse = S7CommPlusPacket.class.getDeclaredMethod("parseValueGetMultiVar", S7CommPlusPacket.Cursor.class, int.class);
        parse.setAccessible(true);
        S7CommPlusPacket.Cursor cursor = new S7CommPlusPacket.Cursor(wire.toByteArray());
        S7CommPlusPacket.BlobValue direct = (S7CommPlusPacket.BlobValue)parse.invoke(null, cursor, 3);
        check(direct.isTypedStructure() && direct.getFlags() == 2 && cursor.remaining() == 0, "typed mirror response preserves its format marker");
        S7CommPlusPacket directPacket = S7CommPlusPacket.parseS7CommPlus(readHexFixture("db63-mirror-response.hex"));
        check(directPacket.rootObject != null && directPacket.rootObject.attributes.size() == 1, "full mirror response parses");
        direct = (S7CommPlusPacket.BlobValue)directPacket.rootObject.attributes.get(0).value;
        check(direct.isTypedStructure() && direct.getFlags() == 2 && direct.getValue().length == 23, "full mirror response identifies typed big-endian structure");
        session.updatePackedVariables(null, directPacket, DBValue.flattenChildren(mirror));
        check(rootMirrorValues.size() == 13, "captured mirror has thirteen fields");
        for (Map.Entry<String, String> entry : rootMirrorValues.entrySet())
            check(entry.getValue().equals(index.get(entry.getKey()).actualValue), "root and mirror peeks agree for " + entry.getKey());
        for (DBValue field : DBValue.flattenChildren(mirror)) {
            if (field.name.equals("Set_speed")) check(index.get(field.memAddress).actualValue.equals("10.0"), "direct mirror Set_speed is big-endian 10");
            if (field.name.equals("Error_code")) check(index.get(field.memAddress).actualValue.equals("32928"), "direct mirror UINT uses big-endian byte order");
        }
        check(Arrays.equals(mirrorBytes, direct.getValue()), "direct mirror raw bytes retained");
        for (DBValue field : root.children) field.applyOptimizedLayout(true, 63);
        DBValue mirrorSpeed = root.children.get(root.children.size() - 1).children.get(3).children.stream().filter(field -> field.name.equals("Actual-speed")).findFirst().get();
        check(mirrorSpeed.offset.equals("ODB63.DBD384"), "nested optimized debug address accumulates parent bit offsets");
        check(Arrays.equals(payload, blob.getValue()), "DB63 raw capture remains unchanged");
    }

    private static byte[] readHexFixture(String name) throws Exception {
        String hex = new String(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get("electron/tests/fixtures", name)), StandardCharsets.UTF_8).replaceAll("\\s+", "");
        byte[] bytes = new byte[hex.length() / 2];
        for (int i = 0; i < bytes.length; i++) bytes[i] = (byte)Integer.parseInt(hex.substring(i * 2, i * 2 + 2), 16);
        return bytes;
    }

    private static void gateAliases() throws Exception {
        String[] gates = { "Gt", "Lt", "RCoil", "SCoil", "Calc", "Or", "Not", "Ge", "Le" };
        String[] instructions = { "CMP >", "CMP <", "---( R )---", "---( S )---", "CALCULATE", "OR", "--|NOT|--", "CMP >=", "CMP <=" };
        ObjectMapper mapper = new ObjectMapper();
        for (int i = 0; i < gates.length; i++) {
            ObjectNode document = mapper.createObjectNode();
            ObjectNode network = document.putObject("Network");
            network.put("@RefID", "1"); network.put("@NetPos", 4); network.put("@Lang", "LAD_CLASSIC");
            ObjectNode part = network.putObject("FlgNet").putObject("Parts").putObject("Part");
            part.put("@Gate", gates[i]); part.put("@UId", "233");
            ObjectNode template = part.putObject("TemplateValue");
            template.put("@Name", "SrcType"); template.put("@Type", "Type"); template.put("#text", i == 5 ? "Word" : "Real");
            if (i == 4) {
                part.putArray("TemplateValue").add(template).add(mapper.createObjectNode().put("@Name", "Card").put("@Type", "Cardinality").put("#text", "6"));
                part.put("@DisableENO", "true");
                part.putObject("Equation").put("@Valid", "true").put("#text", "(SQRT(ABS(IN1+IN6-IN2)/IN3)*IN4)+IN5");
            }
            if (i == 5) part.putArray("TemplateValue").add(template).add(mapper.createObjectNode().put("@Name", "Card").put("#text", "3"));
            ProgramNode program = ProgramNodeParser.parse(Collections.singletonList(document), "FC221", 221, 221);
            ProgramNode.Element parsed = program.networks.get(0).elements.get("233");
            check(parsed.kind == (i == 6 ? ProgramNode.ElementKind.NOT : i < 2 || i >= 4 ? ProgramNode.ElementKind.FUNCTION : ProgramNode.ElementKind.COIL), gates[i] + " recognized");
            check(parsed.instruction.equals(instructions[i]) && parsed.logicImplemented, gates[i] + " maps to existing implementation");
            check(ElementRegistry.create(gates[i]).instruction.equals(instructions[i]), gates[i] + " runtime alias");
            if (i < 4 || i >= 6) check(parsed.powerInputs.contains("in") && parsed.powerOutputs.contains("out"), gates[i] + " ladder power pins");
            if (i < 2 || i >= 7) {
                check(parsed.pinAliases.get("pre").equals("in"), gates[i] + " power input alias");
                check(parsed.pinAliases.get("in1").equals("<Operand1>"), gates[i] + " data pin alias");
            } else if (i < 4) check(parsed.pinAliases.get("<Operand>").equals("operand"), gates[i] + " coil operand alias");
            else if (i == 4) {
                check(parsed.pinDirections.containsKey("IN6") && parsed.pinDirections.containsKey("ENO") && parsed.disableENO, "Calc cardinality and disabled ENO flag");
                check(parsed.equationValid && parsed.equation.contains("IN6"), "Calc equation retained");
                djera.analyzer.program.elements.Element runtime = djera.analyzer.program.elements.ProgramElementFactory.create(parsed);
                runtime.setInput("EN", true);
                double[] values = { 20, 9, 4, 3, 1, 5 };
                for (int index = 0; index < values.length; index++) runtime.setInput("IN" + (index + 1), values[index]);
                check(runtime.tick().status == djera.analyzer.program.elements.TickResult.Status.OK && ((Number) runtime.getOutput("OUT")).doubleValue() == 7, "Calc runtime formula result");
                runtime.setInput("IN3", 0);
                check(runtime.tick().status == djera.analyzer.program.elements.TickResult.Status.INVALID_INPUT && runtime.getOutput("OUT") == djera.analyzer.program.elements.Element.Unknown.VALUE, "Calc runtime catches invalid calculation");
            }
            else if (i == 5) {
                djera.analyzer.program.elements.Element runtime = djera.analyzer.program.elements.ProgramElementFactory.create(parsed);
                runtime.setInput("EN", true); runtime.setInput("IN1", "16#00F0"); runtime.setInput("IN2", "16#000F"); runtime.setInput("IN3", "16#0100");
                check(runtime.tick().status == djera.analyzer.program.elements.TickResult.Status.OK, "typed OR runtime");
                check(runtime.getOutput("OUT").toString().equals("511") && "WORD".equals(runtime.outputs.get("OUT").type), "typed OR returns selected type");
            }
            else if (i == 6) {
                djera.analyzer.program.elements.Element runtime = ElementRegistry.create("Not"); runtime.setInput("in", true); runtime.tick();
                check(Boolean.FALSE.equals(runtime.getOutput("out")), "NOT negates incoming rung signal");
            }
        }
        ObjectNode pDocument = mapper.createObjectNode();
        ObjectNode pNetwork = pDocument.putObject("Network"); pNetwork.put("@Lang", "LAD_CLASSIC");
        pNetwork.putObject("FlgNet").putObject("Parts").putObject("Part").put("@Gate", "PContact").put("@UId", "p");
        ProgramNode.Element pContact = ProgramNodeParser.parse(Collections.singletonList(pDocument), "PContact", 1, 1).networks.get(0).elements.get("p");
        check(pContact.kind == ProgramNode.ElementKind.CONTACT && "--|P|--".equals(pContact.instruction), "PContact contact alias");
        djera.analyzer.program.elements.Element pRuntime = ElementRegistry.create("PContact");
        pRuntime.setInput("in", true); pRuntime.tick(); check(Boolean.TRUE.equals(pRuntime.getOutput("out")), "PContact temporary ON pass-through");
        pRuntime.setInput("in", false); pRuntime.tick(); check(Boolean.FALSE.equals(pRuntime.getOutput("out")), "PContact temporary OFF pass-through");
        for (String name : new String[] { "---| |---", "---| / |---" }) {
            djera.analyzer.program.elements.Element contact = ElementRegistry.create(name); contact.setInput("in", true);
            check(contact.tick().status == djera.analyzer.program.elements.TickResult.Status.OK, "Unknown operand defaults to false at runtime");
            check(Boolean.valueOf(name.equals("---| / |---")).equals(contact.getOutput("out")), "Contact default is applied before negation");
        }
    }

    private static ArrayList<DBValue> batchValues(int count) {
        ArrayList<DBValue> values=new ArrayList<>();
        for(int i=0;i<count;i++) {DBValue v=value("batch-"+i,i+1,"DB19.DBX"+i+".0");v.name="Signal"+i;values.add(v);}
        return values;
    }

    private static S7CommPlusPacket batchResponse(int offset,int size) {
        boolean[] values=new boolean[size];for(int i=0;i<size;i++)values[i]=(offset+i)%2==0;return response(values);
    }

    private static void pollingTimings() throws Exception {
        Session session = new Session(); session.connected = true; session.ip = "test-plc";
        ArrayList<DBValue> values = batchValues(1);
        HashMap<String,DBValue> index = new HashMap<>(); index.put(values.get(0).memAddress, values.get(0)); session.updateHashMap(index);
        SessionManager manager = new SessionManager(null); manager.sessions.put(session.ip,session);
        ApiServlet servlet = new ApiServlet(() -> manager);
        String body = "{\"ip\":\"test-plc\",\"memAddresses\":[\"batch-0\"]}";
        Exchange exchange = call(servlet, "/multiSignalTrace", body, Collections.singletonMap("request-id", "timing-test-1"));
        check("timing-test-1".equals(exchange.headers.get("X-Request-ID")), "request ID echoed");
        check(session.beginSignalRead().size() == 1, "read starts");
        session.finishSignalRead(response(true),null);
        JsonObject timings = JsonParser.parseString(exchange.headers.get("X-Poll-Timings")).getAsJsonObject();
        for (String key : Arrays.asList("server_ms", "queue_ms", "plc_read_ms", "decode_ms", "format_ms"))
            check(timings.get(key).getAsDouble() >= 0, "nonnegative " + key);
        check(timings.get("batches").getAsInt() == 1, "batch count");
        check("done".equals(timings.get("phase").getAsString()), "completed phase");
        check(exchange.json().getAsJsonObject("readings").has("batch-0"), "values unchanged");
        Exchange timeout = call(servlet, "/multiSignalTrace", body, Collections.singletonMap("request-id", "unsafe\r\nID"));
        check(!timeout.headers.get("X-Request-ID").contains("\r"), "unsafe ID replaced");
        timeout.listener.onTimeout(null);
        JsonObject failed = JsonParser.parseString(timeout.headers.get("X-Poll-Timings")).getAsJsonObject();
        check("timeout".equals(failed.get("outcome").getAsString()), "timeout timings");
        check("queue".equals(failed.get("phase").getAsString()), "timeout identifies queue phase");
        check(timeout.status == 504 && session.beginSignalRead() == null, "queued timeout cancels read");
        CompletableFuture<Object> read = session.readSignals(values);
        Session.TimedSignalRead timed = (Session.TimedSignalRead)read;
        check("queue".equals(timed.timings().get("phase")), "initial queue phase");
        session.beginSignalRead();
        check("plc".equals(timed.timings().get("phase")), "active PLC phase");
        session.finishSignalRead(null,new IllegalStateException("test failure"));
        check(read.isCompletedExceptionally() && "done".equals(timed.timings().get("phase")), "failed read timings completed");
    }

    private static void batchedMultiTrace() throws Exception {
        int limit=Session.MAX_SIGNAL_REQUESTS;
        check(limit>0,"The per-PLC-request limit must be positive");
        for(int count:new int[]{limit,limit+1,2*limit,2*limit+1}) {
            Session session=new Session();session.connected=true;ArrayList<DBValue> values=batchValues(count);
            CompletableFuture<Object> result=session.readSignals(values);int offset=0;
            while(offset<count) {
                ArrayList<DBValue> batch=session.beginSignalRead();int size=Math.min(limit,count-offset);
                check(batch.equals(values.subList(offset,offset+size)),"Each batch retains its own input order and respects the configured limit");
                check(!result.isDone()&&session.beginSignalRead()==null,"No partial completion or second in-flight PLC read");
                session.finishSignalRead(batchResponse(offset,size),null);offset+=size;
                check(result.isDone()==(offset==count),"Logical request completes only after its final batch");
            }
            JsonObject readings=GSON.toJsonTree(result.get()).getAsJsonObject();
            check(readings.size()==count&&session.beginSignalRead()==null,"Every batch is merged without residual work");
            for(int i=0;i<count;i++)check(readings.getAsJsonObject("batch-"+i).get("actualValue").getAsString().equals(i%2==0?"true":"false"),"Batch response stays tied to its original signal");
        }
        for(boolean byName:new boolean[]{false,true}) {
            Session session=new Session();session.connected=true;session.ip="test-plc";ArrayList<DBValue> values=batchValues(2*limit+1);
            DBValue bad=value("unreadable",999,"DB19.DBX999.0");bad.name="Bad";bad.readable=false;
            ArrayList<DBValue> members=new ArrayList<>(values);members.add(bad);
            session.dbList.add(new DataBlock(19,"OP_XC",members,19));
            HashMap<String,DBValue> index=new HashMap<>();for(DBValue v:members)index.put(v.memAddress,v);session.updateHashMap(index);
            SessionManager manager=new SessionManager(null);manager.sessions.put(session.ip,session);ApiServlet servlet=new ApiServlet(()->manager);
            JsonObject body=new JsonObject();body.addProperty("ip",session.ip);JsonArray requested=new JsonArray();
            for(DBValue v:values)requested.add(byName?"\"OP_XC\"."+v.name:v.memAddress);
            requested.add(byName?"\"OP_XC\".Missing":"missing");requested.add(byName?"\"OP_XC\".Bad":"unreadable");
            requested.add("");requested.add(7);requested.add(JsonNull.INSTANCE);requested.add(requested.get(0));body.add("memAddresses",requested);
            Map<String,String> query=Collections.singletonMap("names",Boolean.toString(byName));
            Exchange exchange=call(servlet,"/multiSignalTrace",GSON.toJson(body),query);
            check(exchange.status==200&&!exchange.completed&&exchange.timeoutMillis==30000,"HTTP waits for all three batches with a scaled timeout");
            for(int offset=0;offset<values.size();offset+=limit) {
                ArrayList<DBValue> batch=session.beginSignalRead();check(batch.size()==Math.min(limit,values.size()-offset),"API sends bounded batches");
                session.finishSignalRead(batchResponse(offset,batch.size()),null);
                check(exchange.completed==(offset+batch.size()==values.size()),"HTTP response is withheld until all batches finish");
            }
            JsonObject result=exchange.json(),readings=result.getAsJsonObject("readings");JsonArray errors=result.getAsJsonArray("errors");
            check(readings.size()==values.size()&&errors.size()==5,"All known signals plus every invalid input are returned");
            check(errors.get(0).getAsJsonObject().get("signal").getAsString().equals(byName?"\"OP_XC\".Missing":"missing"),"Errors retain the submitted name/address");
            for(int i=0;i<values.size();i++) {
                String key=byName?"\"OP_XC\".Signal"+i:"batch-"+i;
                check(readings.getAsJsonObject(key).get("actualValue").getAsString().equals(i%2==0?"true":"false"),"Named and address batch maps retain every result");
            }
            Exchange unknown=call(servlet,"/multiSignalTrace",namedBody(byName?"OP_XC.Unknown":"unknown"),query);
            check(unknown.status==200&&unknown.json().getAsJsonObject("readings").size()==0&&unknown.json().getAsJsonArray("errors").size()==1&&session.beginSignalRead()==null,"All-unknown requests return an empty result and errors without PLC work");
            Exchange timeout=call(servlet,"/multiSignalTrace",GSON.toJson(body),query);
            session.beginSignalRead();session.finishSignalRead(batchResponse(0,limit),null);
            timeout.listener.onTimeout(new AsyncEvent(timeout.async));
            check(timeout.status==504&&timeout.completed&&session.beginSignalRead()==null,"Timeout between batches cancels all remaining work");
        }
        Session session=new Session();session.connected=true;ArrayList<DBValue> values=batchValues(2*limit+1);
        CompletableFuture<Object> cancelled=session.readSignals(values);session.beginSignalRead();cancelled.cancel(false);
        CompletableFuture<Object> following=session.readSignal(values.get(0));
        check(session.beginSignalRead()==null,"An active cancelled packet is drained before another request starts");
        session.finishSignalRead(batchResponse(0,limit),null);
        check(session.beginSignalRead().size()==1,"Cancellation discards remaining chunks without consuming another request");session.finishSignalRead(response(true),null);
        check(following.isDone()&&session.beginSignalRead()==null,"A following request still completes");
        CompletableFuture<Object> failed=session.readSignals(values);session.beginSignalRead();session.finishSignalRead(batchResponse(0,limit),null);session.beginSignalRead();
        session.finishSignalRead(null,new IOException("PLC read failed"));
        check(failed.isCompletedExceptionally()&&session.beginSignalRead()==null,"A failed batch terminates its aggregate without orphaned chunks");
        CompletableFuture<Object> disconnected=session.readSignals(values);session.beginSignalRead();session.finishSignalRead(batchResponse(0,limit),null);session.failSignalReads("Disconnected");
        check(disconnected.isCompletedExceptionally()&&session.beginSignalRead()==null,"Disconnect clears an aggregate queued between batches");
    }

    private static DBValue container(String name, DBValue... children) {
        DBValue value=new DBValue();value.name=name;value.type=DBValue.DBValueType.STRUCT;
        value.children=new ArrayList<>(Arrays.asList(children));return value;
    }

    private static String namedBody(String... names) {
        JsonObject body=new JsonObject();body.addProperty("ip","test-plc");JsonArray entries=new JsonArray();
        for(String name:names)entries.add(name);body.add("memAddresses",entries);return GSON.toJson(body);
    }

    private static void dtlReadings() throws Exception {
        String definition="""
            {"BlockInterface":{"Part":{"Payload":{"Root":{"Member":[
              {"@Name":"time","@LID":"27","@RID":"0x02000043","@StdO":"0","@SubPartIndex":"0","@Type":"DTL"},
              {"@Name":"system_time","@LID":"28","@RID":"0x02000043","@StdO":"96","@SubPartIndex":"0","@Type":"DTL"},
              {"@Name":"enabled","@LID":"29","@RID":"0x02000001","@StdO":"192"},
              {"@Name":"dates","@LID":"30","@StdO":"208","@Type":"Array[0..1] of DTL"}
            ]}},"SubParts":{"Part":{"@Block":"DTL","@LibElement":"e1abdd20-c0b2-41a8-b93b-3eb5dce20d6b:DTL:1.0.2"}}}}}
            """;
        HashMap<String,DBValue> index=new HashMap<>();
        ArrayList<DBValue> fields=SessionManager.parseFromJson(new ArrayList<>(Arrays.asList(new ObjectMapper().readTree(definition))),26,0x8a0e001aL,index);
        Session session=new Session();session.ip="test-plc";session.connected=true;
        session.dbList.add(new DataBlock(26,"XC_STATISTICS",fields,0x8a0e001aL));session.updateHashMap(index);
        String timeName="\"XC_STATISTICS\".time",systemName="\"XC_STATISTICS\".system_time",enabledName="\"XC_STATISTICS\".enabled";
        DBValue time=SignalNameResolver.resolve(session,timeName),system=SignalNameResolver.resolve(session,systemName);
        check(time!=null&&system!=null&&time.type==DBValue.DBValueType.DTL,"Native DTL library references become readable values through RID 0x02000043");
        check(time.children.isEmpty()&&Arrays.equals(time.lid,new long[]{27}),"DTL reads use the declared value LID without invented member identities");
        check(time.storageSizeInBytes()==12&&fields.get(2).offset.equals("DB26.DBX24.0"),"Native DTL reserves its full twelve bytes before following fields");
        check(time.offset.equals("DB26.DBU0")&&system.offset.equals("DB26.DBU12"),"DTL offsets retain the standard CPU byte positions");
        DBValue paddedDate=new DBValue();paddedDate.type=DBValue.DBValueType.DTL;paddedDate.stdO="0";
        DBValue afterPadding=new DBValue();afterPadding.type=DBValue.DBValueType.DINT;afterPadding.stdO="128";
        check(DBValue.assignOffsets(Arrays.asList(paddedDate,afterPadding),26)==20&&afterPadding.offset.equals("DB26.DBD16"),"CPU-declared padding to byte 16 takes precedence over the DTL payload size");
        check(SignalNameResolver.resolve(session,"XC_STATISTICS.dates[1]").type==DBValue.DBValueType.DTL,"An explicitly declared native DTL array retains its element type");
        byte[] bytes={7,(byte)234,11,26,5,14,30,45,7,91,(byte)205,21};
        String date="2026-11-26T14:30:45.123456789";
        check(DtlValue.format(bytes,false).equals(date),"Calendar fields preserve every nanosecond digit");
        byte[] little=bytes.clone();little[0]=bytes[1];little[1]=bytes[0];
        for(int i=0;i<4;i++)little[8+i]=bytes[11-i];
        DBValue packed=new DBValue();packed.name="time";packed.type=DBValue.DBValueType.DTL;packed.stdO="0";packed.reportedOffset="0";
        check(Session.decodePackedValues(new S7CommPlusPacket.Cursor(bytes),Arrays.asList(packed)).get(0).equals(date),"Standard packed DBs return DTL strings");
        check(Session.decodePackedValues(new S7CommPlusPacket.Cursor(little),Arrays.asList(packed),Session.DBType.OPTIMIZED).get(0).equals(date),"Optimized DTL reverses the year and nanoseconds individually");
        check(Session.decodePackedValues(new S7CommPlusPacket.Cursor(bytes),Arrays.asList(packed),Session.DBType.REPORTED_BIG_ENDIAN).get(0).equals(date),"Typed structure layout uses big-endian DTL calendar fields");
        byte[] leap={7,(byte)232,2,29,5,23,59,59,0,0,0,1};
        check(DtlValue.format(leap,false).equals("2024-02-29T23:59:59.000000001"),"Leap dates and leading fractional zeroes survive");
        byte[] invalid=bytes.clone();invalid[2]=2;invalid[3]=30;
        check(DtlValue.format(invalid,false).equals("UNKNOWN"),"Invalid calendar dates stay unknown");
        byte[] invalidNanos=bytes.clone();Arrays.fill(invalidNanos,8,12,(byte)255);
        check(DtlValue.format(invalidNanos,false).equals("UNKNOWN")&&DtlValue.format(new byte[11],false).equals("UNKNOWN"),"Invalid fractions and truncated payloads stay unknown");
        ByteArrayOutputStream wire=new ByteArrayOutputStream();wire.write(new byte[]{1,0,0x17,2,0,0,0x43});wire.write(new byte[8]);wire.write(2);wire.write(12);wire.write(bytes);
        Method parse=S7CommPlusPacket.class.getDeclaredMethod("parseValueGetMultiVar",S7CommPlusPacket.Cursor.class,int.class);parse.setAccessible(true);
        S7CommPlusPacket.Cursor cursor=new S7CommPlusPacket.Cursor(wire.toByteArray());
        S7CommPlusPacket.S7Value typed=(S7CommPlusPacket.S7Value)parse.invoke(null,cursor,3);
        check(cursor.remaining()==0&&DtlValue.decode(typed).equals(date),"A native typed GetMultiVariables DTL response decodes to a date string");
        SessionManager manager=new SessionManager(null);manager.sessions.put(session.ip,session);ApiServlet servlet=new ApiServlet(()->manager);
        Exchange exchange=call(servlet,"/multiSignalTrace",namedBody(timeName,systemName,enabledName),Collections.singletonMap("names","true"));
        check(!exchange.completed&&session.beginSignalRead().size()==3,"DTL values share one-shot acquisition with ordinary values");
        S7CommPlusPacket packet=response();packet.rootObject.add(new S7CommPlusPacket.Attribute(1,typed));
        packet.rootObject.add(new S7CommPlusPacket.Attribute(2,new S7CommPlusPacket.BlobValue(0,invalid)));
        packet.rootObject.add(new S7CommPlusPacket.Attribute(3,new S7CommPlusPacket.BoolValue(true)));
        session.finishSignalRead(packet,null);JsonObject result=exchange.json(),readings=result.getAsJsonObject("readings");
        check(exchange.completed&&exchange.status==200&&readings.getAsJsonObject(timeName).get("actualValue").getAsString().equals(date),"API actualValue is a nanosecond date string");
        check(readings.getAsJsonObject(systemName).get("actualValue").getAsString().equals("UNKNOWN")&&result.getAsJsonArray("errors").size()==1,"Invalid DTL returns UNKNOWN and a per-signal error alongside known values");
        check(readings.getAsJsonObject(enabledName).get("actualValue").getAsString().equals("true"),"Invalid dates do not discard other readings");
        packet=response();packet.rootObject.add(new S7CommPlusPacket.Attribute(1,typed));
        CompletableFuture<Object> single=session.readSignal(time);session.beginSignalRead();session.finishSignalRead(packet,null);
        check(GSON.toJsonTree(single.get()).getAsJsonObject().get("value").getAsString().equals(date),"Single signal reads return the same date format");
        session.updateScalarPeek(packet,system);check(system.actualValue.equals(date),"Scalar UI peeks use the same DTL decoder");
    }

    private static void usintArray() throws Exception {
        // Reduced CPU definition: display_DTL is a custom two-byte structure, not Siemens DTL.
        String definition = """
            {"BlockInterface":{"Part":{
              "Payload":{"Root":{"Member":{
                "@ID":"59","@LID":"16","@Name":"display_DTL","@RID":"0x9B030000",
                "@StdO":"812544","@SubPartIndex":"10","@Type":"Array[0..10] of Struct"
              }}},
              "SubParts":{"Part":{"@Index":"10","@Kind":"Structure","@StdSize":"16",
                "Payload":{"Member":{"@ParentId":"59","Member":[
                  {"@ID":"51","@LID":"9","@Name":"DAY","@RID":"0x02000034","@StdO":"0"},
                  {"@ID":"52","@LID":"10","@Name":"MONTH","@RID":"0x02000034","@StdO":"8"}
                ]}}
              }}
            }}}
            """;
        HashMap<String,DBValue> index = new HashMap<>();
        ArrayList<JsonNode> documents = new ArrayList<>(Arrays.asList(new ObjectMapper().readTree(definition)));
        ArrayList<DBValue> fields = SessionManager.parseFromJson(documents,26,0x8a0e001aL,index);
        Session session = new Session(); session.ip="test-plc"; session.connected=true;
        session.dbList.add(new DataBlock(26,"XC_STATISTICS",fields,0x8a0e001aL)); session.updateHashMap(index);
        String dayName="\"XC_STATISTICS\".display_DTL[0].DAY", monthName="\"XC_STATISTICS\".display_DTL[10].MONTH";
        DBValue day=SignalNameResolver.resolve(session,dayName),month=SignalNameResolver.resolve(session,monthName);
        check(day!=null&&month!=null,"USINT fields of structure arrays must enter the flat list");
        check(day.type==DBValue.DBValueType.USINT&&month.type==DBValue.DBValueType.USINT,"RID 0x02000034 identifies USINT");
        check(Arrays.equals(day.lid,new long[]{16,0,1,9}),"DAY retains the exact declared array member LID");
        check(Arrays.equals(month.lid,new long[]{16,10,1,10}),"Upper array bound retains its exact member LID");
        check(day.memAddress.equals("8A0E001A-0010-0000-0001-0009"),"DAY uses its real symbolic memory identity");
        check(index.size()==34,"Array root, eleven elements and all twenty-two USINT fields are indexed");
        check(SignalNameResolver.resolve(session,"XC_STATISTICS.display_DTL[11].DAY")==null,"Out of bounds lookup stays unresolved");
        check(SignalNameResolver.resolve(session,"XC_STATISTICS.display_DTL[0].YEAR")==null,"Custom display structure does not acquire invented DTL fields");
        SessionManager manager=new SessionManager(null);manager.sessions.put(session.ip,session);
        Exchange exchange=call(new ApiServlet(()->manager),"/multiSignalTrace",namedBody(dayName,monthName),Collections.singletonMap("names","true"));
        check(!exchange.completed&&session.beginSignalRead().equals(Arrays.asList(day,month)),"Named USINT reads wait for fresh PLC acquisition");
        S7CommPlusPacket packet=response();
        packet.rootObject.add(new S7CommPlusPacket.Attribute(1,new S7CommPlusPacket.USIntValue(0)));
        packet.rootObject.add(new S7CommPlusPacket.Attribute(2,new S7CommPlusPacket.USIntValue(255)));
        session.finishSignalRead(packet,null);
        JsonObject result=exchange.json();
        check(exchange.completed&&exchange.status==200&&result.getAsJsonArray("errors").isEmpty(),"USINT names return without lookup errors");
        check(result.getAsJsonObject("readings").getAsJsonObject(dayName).get("actualValue").getAsString().equals("0"),"USINT zero is returned");
        check(result.getAsJsonObject("readings").getAsJsonObject(monthName).get("actualValue").getAsString().equals("255"),"USINT upper byte value stays unsigned");
        check(day.lastUpdateTime>0&&month.lastUpdateTime==day.lastUpdateTime,"USINT readings receive fresh acquisition timestamps");
    }

    private static void escapedAndGlobalNames() throws Exception {
        Session session=new Session();session.ip="test-plc";session.connected=true;
        HashMap<String,DBValue> index=new HashMap<>();
        String ident="""
            {"IdentContainer":{"Ident":{"@Name":"h-Waste-ON","@LID":"635","SimpleType":"Bool",
              "Access":{"SimpleAccess":{"@Range":"Output","@ByteNumber":"601","@BitNumber":"5","@Width":"Bit"}}
            }}}
            """;
        ArrayList<DBValue> globals=SessionManager.parseFromJson(new ArrayList<>(Arrays.asList(new ObjectMapper().readTree(ident))),0,81,index);
        session.dbList.add(new DataBlock(0,"Output",globals,81));DBValue global=globals.get(0);
        DBValue infeed=value("infeed",11,"DB47.DBW0");infeed.name="infeed_board_nr";infeed.type=DBValue.DBValueType.INT;
        DBValue counter=value("counter",24,"DB79.DBW0");counter.name="Counter";counter.type=DBValue.DBValueType.INT;
        session.dbList.add(new DataBlock(47,"0_Data",new ArrayList<>(Arrays.asList(infeed)),47));
        session.dbList.add(new DataBlock(79,"Com XC -> PC",new ArrayList<>(Arrays.asList(container("HmiEvent",counter))),79));
        DBValue slash=value("slash",1,"DB80.DBX0.0");slash.name="Flag";
        session.dbList.add(new DataBlock(80,"Trailing\\",new ArrayList<>(Arrays.asList(slash)),80));
        for(DBValue value:Arrays.asList(infeed,counter,slash))index.put(value.memAddress,value);session.updateHashMap(index);
        String first="\"0_Data\".infeed_board_nr",second="\"Com XC -> PC\".HmiEvent.Counter";
        String escaped=first.replace("\"","\\\""),doubleEscaped=first.replace("\"","\\\\\"");
        String escapedSecond=second.replace("\"","\\\""),quotedGlobal="\"h-Waste-ON\"",escapedGlobal=quotedGlobal.replace("\"","\\\"");
        check(SignalNameResolver.resolve(session,escaped)==infeed&&SignalNameResolver.resolve(session,doubleEscaped)==infeed,"Extra escaping around identifier quotes is accepted");
        check(SignalNameResolver.resolve(session,escapedSecond)==counter,"Escaped DB names with spaces and arrows retain nested member lookup");
        check(SignalNameResolver.resolve(session,"h-Waste-ON")==global&&SignalNameResolver.resolve(session,escapedGlobal)==global,"Quoted, unquoted and escaped global names use the real controller-area value");
        check(global.controllerArea&&global.memAddress.equals("00000051-027B"),"Global output identity is preserved without inventing a DB address");
        check(SignalNameResolver.resolve(session,"\"Trailing\\\".Flag")==slash,"Already-valid PLC names retain literal backslashes");
        check(SignalNameResolver.resolve(session,"Counter")==null,"Unqualified names do not accidentally match DB members");
        check(SignalNameResolver.resolve(session,"h-waste-on")==null,"Global names preserve identifier case");
        SessionManager manager=new SessionManager(null);manager.sessions.put(session.ip,session);
        Exchange exchange=call(new ApiServlet(()->manager),"/multiSignalTrace",namedBody(first,escaped,doubleEscaped,escapedSecond,"h-Waste-ON",quotedGlobal,escapedGlobal),Collections.singletonMap("names","true"));
        check(session.beginSignalRead().equals(Arrays.asList(infeed,counter,global)),"Escaped aliases and global aliases share one physical read");
        S7CommPlusPacket packet=response();packet.rootObject.add(new S7CommPlusPacket.Attribute(1,new S7CommPlusPacket.UIntValue(9)));
        packet.rootObject.add(new S7CommPlusPacket.Attribute(2,new S7CommPlusPacket.UIntValue(7)));
        packet.rootObject.add(new S7CommPlusPacket.Attribute(3,new S7CommPlusPacket.BoolValue(true)));
        session.finishSignalRead(packet,null);JsonObject result=exchange.json(),readings=result.getAsJsonObject("readings");
        check(exchange.completed&&readings.size()==7&&result.getAsJsonArray("errors").isEmpty(),"Every submitted spelling receives a named reading without lookup errors");
        check(readings.get(first).equals(readings.get(escaped))&&readings.get(first).equals(readings.get(doubleEscaped)),"Response keys retain submitted escaped spellings with identical readings");
        check(readings.getAsJsonObject(escapedSecond).get("actualValue").getAsString().equals("7")&&readings.getAsJsonObject(escapedGlobal).get("actualValue").getAsString().equals("true"),"Nested and global values stay tied to their correct input names");
        DBValue duplicate=value("other-global",2,"601.5");duplicate.name=global.name;duplicate.controllerArea=true;index.put(duplicate.memAddress,duplicate);
        session.updateHashMap(index);session.dbList.add(new DataBlock(0,"Other area",new ArrayList<>(Arrays.asList(duplicate)),82));
        try { SignalNameResolver.resolve(session,quotedGlobal);throw new AssertionError("Ambiguous globals must not be guessed"); }
        catch(IllegalArgumentException expected) { check(expected.getMessage().contains("Ambiguous"),"Ambiguous globals are reported"); }
    }

    private static void namedBatch() throws Exception {
        escapedAndGlobalNames();
        Session session=new Session();session.ip="test-plc";session.connected=true;
        DBValue mode=value("mode-address",1,"DB19.DBX0.0"),online=value("online-address",2,"DB19.DBX0.1");
        mode.name="LUT_Mode";online.name="PC_data_on";
        DBValue ready=value("ready-address",3,"DB19.DBX1.0");ready.name="Ready";
        DBValue array=container("Rows",container("[0]",ready));array.type=DBValue.DBValueType.ARRAY;
        DBValue dot=value("dot-address",4,"DB20.DBX0.0");dot.name="alpha.beta";
        DBValue temp=value("temp-address",5,"DB19.DBX2.0");temp.name="Scratch";
        DataBlock block=new DataBlock(19,"OP_XC",new ArrayList<>(Arrays.asList(container("Static",mode,online,array),container("Temp",temp))),19);
        session.dbList.add(block);session.dbList.add(new DataBlock(20,"Odd.DB",new ArrayList<>(Arrays.asList(dot)),20));
        HashMap<String,DBValue> index=new HashMap<>();for(DBValue v:Arrays.asList(mode,online,ready,dot,temp))index.put(v.memAddress,v);session.updateHashMap(index);
        check(SignalNameResolver.resolve(session,"\"OP_XC\".LUT_Mode")==mode,"Quoted DB name resolves its actual flat-list member");
        check(SignalNameResolver.resolve(session,"OP_XC.\"PC_data_on\"")==online,"Quoted member resolves");
        check(SignalNameResolver.resolve(session,"OP_XC.lut_mode")==null,"Name lookup preserves PLC identifier case");
        check(SignalNameResolver.resolve(session,"OP_XC.Rows[0].Ready")==ready,"Nested array member resolves");
        check(SignalNameResolver.resolve(session,"\"Odd.DB\".\"alpha.beta\"")==dot,"Quoted dots are part of identifiers");
        check(SignalNameResolver.resolve(session,"Odd.DB.alpha.beta")==null,"Unquoted dots must not alias quoted identifiers");
        check(SignalNameResolver.resolve(session,"OP_XC.Scratch")==null,"Temp members cannot alias instance storage");
        for(String invalid:new String[]{"OP_XC.","\"OP_XC.LUT_Mode","OP_XC.Rows[#i].Ready","OP_XC..LUT_Mode"}) {
            try{SignalNameResolver.resolve(session,invalid);throw new AssertionError("Invalid name accepted: "+invalid);}catch(IllegalArgumentException expected){}
        }
        SessionManager manager=new SessionManager(null);manager.sessions.put(session.ip,session);ApiServlet servlet=new ApiServlet(()->manager);
        Map<String,String> names=Collections.singletonMap("names","true");
        String first="\"OP_XC\".LUT_Mode",second="\"OP_XC\".PC_data_on",alias="OP_XC.\"LUT_Mode\"";
        Exchange exchange=call(servlet,"/multiSignalTrace",namedBody(first,second,alias,first),names);
        check(exchange.status==200&&!exchange.completed,"Named batch waits for fresh acquisition");
        check(session.beginSignalRead().equals(Arrays.asList(mode,online)),"Aliases and duplicates share one physical read");
        session.finishSignalRead(response(true,false),null);
        JsonObject readings=exchange.json().getAsJsonObject("readings");
        check(exchange.completed&&readings.size()==3,"Each unique requested name gets a result");
        check(readings.getAsJsonObject(first).get("actualValue").getAsString().equals("true"),"Named BOOL value returned");
        check(readings.getAsJsonObject(second).get("actualValue").getAsString().equals("false"),"Second name is tied to the correct value");
        check(readings.get(first).equals(readings.get(alias)),"Aliases share identical value and capture time");
        check(!readings.has(mode.memAddress),"Named-mode result keys do not require internal addresses");
        Exchange addresses=call(servlet,"/multiSignalTrace",namedBody(mode.memAddress,online.memAddress),Collections.singletonMap("names","false"));
        check(session.beginSignalRead().equals(Arrays.asList(mode,online)),"Default address batch remains unchanged");
        session.finishSignalRead(response(false,true),null);
        check(addresses.json().getAsJsonObject("readings").has(mode.memAddress),"Default result is keyed by memory addresses");
        Exchange wrongMode=call(servlet,"/multiSignalTrace",namedBody(first));
        check(wrongMode.status==200&&wrongMode.json().getAsJsonArray("errors").size()==1&&session.beginSignalRead()==null,"Names require the query flag and invalid addresses are listed as errors");
        Exchange partial=call(servlet,"/multiSignalTrace",namedBody(first,"OP_XC.missing"),names);
        check(session.beginSignalRead().equals(Arrays.asList(mode)),"Known names are read even when another name is missing");
        session.finishSignalRead(response(true),null);
        check(partial.status==200&&partial.json().getAsJsonObject("readings").has(first)&&partial.json().getAsJsonArray("errors").size()==1,"Known readings and name errors are returned together");
        check(call(servlet,"/multiSignalTrace",namedBody(first),Collections.singletonMap("names","invalid")).status==400,"Invalid query option rejected");
        DBValue duplicate=value("other-mode",6,"DB21.DBX0.0");duplicate.name="LUT_Mode";index.put(duplicate.memAddress,duplicate);session.updateHashMap(index);
        DataBlock duplicateDb=new DataBlock(21,"OP_XC",new ArrayList<>(Arrays.asList(duplicate)),21);session.dbList.add(duplicateDb);
        Exchange ambiguous=call(servlet,"/multiSignalTrace",namedBody(first),names);
        check(ambiguous.status==200&&ambiguous.json().getAsJsonArray("errors").size()==1&&ambiguous.body.toString().contains("Ambiguous signal name"),"Ambiguous DB names are listed as errors, never guessed");
        session.dbList.remove(duplicateDb);
        Exchange timeout=call(servlet,"/multiSignalTrace",namedBody(first),names);
        timeout.listener.onTimeout(new AsyncEvent(timeout.async));
        check(timeout.status==504&&timeout.completed&&session.beginSignalRead()==null,"Named HTTP timeout cancels the original queued read");
        session.connected=false;
        check(call(servlet,"/multiSignalTrace",namedBody(first),names).status==503,"Named batches respect PLC connection state");
    }

    private static DBValue value(String address, long lid, String offset) {
        DBValue result = new DBValue(); result.name = address; result.memAddress = address;
        result.lid = new long[] { lid }; result.relationId = 17; result.type = DBValue.DBValueType.BOOL;
        result.readable = true; result.offset = offset; result.reportedOffset = "40"; return result;
    }

    private static void apiAndQueue() throws Exception {
        Session session = new Session(); session.ip = "test-plc"; session.connected = true;
        DBValue signal = value("target", 1, "DB17.DBX5.0"), second = value("second", 2, "DB17.DBX6.0");
        second.reportedOffset = "48";
        HashMap<String, DBValue> flat = new HashMap<>(); flat.put(signal.memAddress, signal); flat.put(second.memAddress, second);
        session.updateHashMap(flat);
        session.dbList.add(new DataBlock(17, "DB17", new ArrayList<>(Arrays.asList(signal, second)), 17));
        ProgramNode program = new ProgramNode(); program.name = "FC1"; program.relationId = 100;
        ProgramNode.Symbol symbol = new ProgramNode.Symbol(); symbol.memAddress = "target"; symbol.name = "out";
        program.symbols.put("ref", symbol);
        ProgramNode.Symbol input = new ProgramNode.Symbol(); input.memAddress = "second"; input.name = "in";
        program.symbols.put("input", input);
        for (int i = 0; i < 2; i++) {
            ProgramNode.Network network = new ProgramNode.Network(); network.refId = "n" + i; network.position = i;
            ProgramNode.Element contact = new ProgramNode.Element(); contact.id = "contact";
            contact.kind = ProgramNode.ElementKind.CONTACT; contact.gate = "Contact";
            contact.operandRefs.put("operand", "input"); network.elements.put(contact.id, contact);
            for (int j = 0; j < 2; j++) {
                ProgramNode.Element element = new ProgramNode.Element(); element.id = "coil" + j;
                element.kind = ProgramNode.ElementKind.COIL; element.gate = "Coil"; element.operandRefs.put("operand", "ref");
                ProgramNode.Connection edge = new ProgramNode.Connection("wire" + j, contact.id, "out", element.id, "in");
                element.incoming.add(edge); contact.outgoing.add(edge);
                network.elements.put(element.id, element);
                ProgramNode.Rung rung = new ProgramNode.Rung(); rung.elementIds.add(element.id); network.rungs.add(rung);
            }
            program.networks.add(network);
        }
        ProgramNode.Symbol local = new ProgramNode.Symbol(); local.name = "#smb";
        program.symbols.put("tmp", local);
        ProgramNode.Network firstNetwork = program.networks.get(0);
        firstNetwork.elements.get("contact").operandRefs.put("operand", "tmp");
        ProgramNode.Element source = new ProgramNode.Element(); source.id = "source";
        source.kind = ProgramNode.ElementKind.CONTACT; source.gate = "Contact"; source.operandRefs.put("operand", "input");
        ProgramNode.Element localCoil = new ProgramNode.Element(); localCoil.id = "localCoil";
        localCoil.kind = ProgramNode.ElementKind.COIL; localCoil.gate = "Coil"; localCoil.operandRefs.put("operand", "tmp");
        ProgramNode.Connection localEdge = new ProgramNode.Connection("localWire", source.id, "out", localCoil.id, "in");
        localCoil.incoming.add(localEdge); source.outgoing.add(localEdge);
        firstNetwork.elements.put(source.id, source); firstNetwork.elements.put(localCoil.id, localCoil);
        firstNetwork.executionOrder.addAll(Arrays.asList("source", "localCoil", "contact", "coil0", "coil1"));
        session.updateProgramNodes(new ArrayList<>(Collections.singletonList(program)));
        check(SignalExplorer.index(session.programNodes).get("target").size() == 4, "all writer locations indexed");
        check(SignalExplorer.dependencies(Collections.singletonList(SignalExplorer.index(session.programNodes).get("target").get(0))).contains("second"),
            "acquisition includes earlier local-writer branch inputs");
        SessionManager manager = new SessionManager(null) {
            @Override public synchronized Session getSession(String ip) { return "test-plc".equals(ip) ? session : null; }
        };
        ApiServlet servlet = new ApiServlet(() -> manager);
        Exchange module = new Exchange("/ladder-renderer", "");
        Method getModule = ApiServlet.class.getDeclaredMethod("doGet", HttpServletRequest.class, HttpServletResponse.class);
        getModule.setAccessible(true);
        getModule.invoke(new ApiServlet(() -> null), module.request, module.response);
        check(module.status == 200 && module.body.toString().contains("export function renderSvg("), "renderer module is available without a PLC session");
        check(module.body.toString().contains("export function captureSnapshot("), "renderer module includes execution logic");
        String offsets = "{\"plc_signal\":{\"ip\":\"test-plc\",\"db\":17,\"type\":\"BOOL\",\"offset\":5,\"bit\":0}}";
        Exchange explored = call(servlet, "/exploreSignal", offsets);
        check(!explored.completed && explored.body.toString().isEmpty(), "explore waits for fresh values");
        ArrayList<DBValue> snapshotRead = session.beginSignalRead();
        check(snapshotRead.size() == 2 && snapshotRead.get(0) == signal && snapshotRead.get(1) == second,
            "target and upstream inputs deduplicated across all networks into one read");
        session.finishSignalRead(response(true, false), null);
        check(explored.status == 200 && explored.completed, "explore route completes");
        JsonArray images = explored.json().getAsJsonArray("images");
        check(images.size() == 2, "one image per network");
        check(images.get(0).getAsJsonObject().getAsJsonArray("writers").size() == 2, "same-network writers grouped");
        check(images.get(0).getAsJsonObject().get("svg").getAsString().startsWith("<svg"), "Java returns SVG without JS runtime");
        JsonObject snapshot = images.get(0).getAsJsonObject().getAsJsonObject("snapshot");
        check(snapshot.getAsJsonObject("samples").getAsJsonObject("input").get("value").getAsString().equals("false"), "snapshot contains freshly read input");
        check(snapshot.getAsJsonObject("samples").getAsJsonObject("input").get("lastUpdateTime").getAsLong() > 0, "fresh timestamp captured");

        Exchange traced = call(servlet, "/traceSignal", offsets);
        check(!traced.completed && traced.body.toString().isEmpty(), "trace waits instead of returning cached value");
        check(session.beginSignalRead().get(0) == signal, "offsets resolved to original DBValue");
        check(session.beginSignalRead() == null, "in-flight read cannot be overwritten");
        session.finishSignalRead(response(true), null);
        check(traced.completed && traced.json().getAsJsonObject("trace").get("value").getAsString().equals("true"), "fresh response completes HTTP trace");

        String batchBody = "{\"ip\":\"test-plc\",\"memAddresses\":[\"target\",\"second\",\"target\"]}";
        second.type = DBValue.DBValueType.REAL;
        Exchange batch = call(servlet, "/multiSignalTrace", batchBody);
        check(!batch.completed, "batch waits for fresh readings");
        check(session.beginSignalRead().equals(Arrays.asList(signal, second)), "batch deduplicates and queues both signals together");
        S7CommPlusPacket mixed = response(true);
        mixed.rootObject.add(new S7CommPlusPacket.Attribute(0, new S7CommPlusPacket.RealValue(125.5f)));
        session.finishSignalRead(mixed, null);
        JsonObject readings = batch.json().getAsJsonObject("readings");
        check(batch.completed && readings.size() == 2, "batch returns both readings");
        check(readings.getAsJsonObject("target").get("actualValue").getAsString().equals("true"), "batch BOOL value");
        check(readings.getAsJsonObject("second").get("actualValue").getAsFloat() == 125.5f, "batch REAL value");
        second.type = DBValue.DBValueType.BOOL;
        check(call(servlet, "/multiSignalTrace", "{\"ip\":\"test-plc\",\"memAddresses\":[]}").status == 400, "empty batch rejected");
        Exchange missingBatch=call(servlet, "/multiSignalTrace", "{\"ip\":\"test-plc\",\"memAddresses\":[\"missing\"]}");
        check(missingBatch.status==200&&missingBatch.json().getAsJsonArray("errors").size()==1,"Unknown batch address is returned as a per-signal error");
        check(session.beginSignalRead() == null, "invalid batches enqueue no reads");
        Exchange batchTimeout = call(servlet, "/multiSignalTrace", batchBody);
        batchTimeout.listener.onTimeout(new AsyncEvent(batchTimeout.async));
        check(batchTimeout.status == 504 && session.beginSignalRead() == null, "batch timeout cancels queued read");

        CompletableFuture<Object> cancelled = session.readSignal(signal); cancelled.cancel(false);
        CompletableFuture<Object> first = session.readSignal(signal), next = session.readSignal(second);
        check(session.beginSignalRead().get(0) == signal, "cancelled queued request skipped");
        session.finishSignalRead(response(false), null);
        check(first.isDone() && !next.isDone(), "only corresponding read completed");
        check(session.beginSignalRead().get(0) == second, "next request preserved");
        session.failSignalReads("disconnect");
        check(next.isCompletedExceptionally(), "disconnect fails pending read");

        Exchange timeout = call(servlet, "/traceSignal", offsets);
        timeout.listener.onTimeout(new AsyncEvent(timeout.async));
        check(timeout.status == 504 && timeout.completed, "timeout returns 504");
        check(session.beginSignalRead() == null, "timed-out queued request skipped");
        Exchange snapshotTimeout = call(servlet, "/exploreSignal", offsets);
        snapshotTimeout.listener.onTimeout(new AsyncEvent(snapshotTimeout.async));
        check(snapshotTimeout.status == 504 && snapshotTimeout.completed, "snapshot timeout returns 504");
        check(session.beginSignalRead() == null, "snapshot timeout cancels underlying read");
        Exchange failedSnapshot = call(servlet, "/exploreSignal", offsets);
        session.beginSignalRead(); session.finishSignalRead(response(true), null);
        check(failedSnapshot.status == 503 && failedSnapshot.completed, "partial snapshot response fails instead of using cached values");
        Exchange invalid = call(servlet, "/exploreSignal", "{}");
        check(invalid.status == 400, "invalid body returns 400");
        check(call(servlet, "/exploreSignal", "{\"ip\":\"test-plc\",\"memAddress\":\"missing\"}").status == 404, "missing signal returns 404");
        check(call(servlet, "/traceSignal", "{\"plc_signal\":[{\"ip\":\"test-plc\",\"memAddress\":\"target\"}]}").status == 200, "singleton array accepted");
        session.failSignalReads("end test");
        session.connected = false;
        check(call(servlet, "/traceSignal", offsets).status == 503, "disconnected trace returns 503");
        check(call(servlet, "/exploreSignal", offsets).status == 503, "disconnected snapshot returns 503");
    }

    private static S7CommPlusPacket response(boolean... values) {
        S7CommPlusPacket.S7Object root = new S7CommPlusPacket.S7Object(0, 0, 0, 0);
        for (boolean value : values) root.add(new S7CommPlusPacket.Attribute(0, new S7CommPlusPacket.BoolValue(value)));
        S7CommPlusPacket response = new S7CommPlusPacket(null, null, 0, 0, 0, 0, null, 0, root, new byte[0]);
        response.rootObject = root; return response;
    }

    private static Exchange call(ApiServlet servlet, String path, String body) throws Exception {
        return call(servlet,path,body,Collections.emptyMap());
    }

    private static Exchange call(ApiServlet servlet, String path, String body, Map<String,String> query) throws Exception {
        Exchange exchange = new Exchange(path, body, query);
        Method method = ApiServlet.class.getDeclaredMethod("doPost", HttpServletRequest.class, HttpServletResponse.class);
        method.setAccessible(true); method.invoke(servlet, exchange.request, exchange.response); return exchange;
    }

    private static final class Exchange {
        final StringWriter body = new StringWriter();
        final Map<String,String> headers = new LinkedHashMap<>();
        int status = 200; boolean completed; AsyncListener listener; long timeoutMillis;
        final AsyncContext async;
        final HttpServletRequest request;
        final HttpServletResponse response;
        Exchange(String path, String input) {
            this(path,input,Collections.emptyMap());
        }
        Exchange(String path, String input, Map<String,String> query) {
            async = proxy(AsyncContext.class, (p, method, args) -> {
                switch (method.getName()) {
                    case "start": ((Runnable) args[0]).run(); break;
                    case "complete": completed = true; break;
                    case "addListener": listener = (AsyncListener) args[0]; break;
                    case "setTimeout": timeoutMillis = (Long)args[0]; break;
                }
                return null;
            });
            request = proxy(HttpServletRequest.class, (p, method, args) -> {
                switch (method.getName()) {
                    case "getPathInfo": return path;
                    case "getHeader": return "X-Request-ID".equals(args[0]) ? query.get("request-id") : null;
                    case "getParameter": return query.get((String)args[0]);
                    case "getReader": return new BufferedReader(new StringReader(input));
                    case "startAsync": return async;
                }
                return null;
            });
            response = proxy(HttpServletResponse.class, (p, method, args) -> {
                if (method.getName().equals("getWriter")) return new PrintWriter(body);
                if (method.getName().equals("setStatus")) status = (Integer) args[0];
                if (method.getName().equals("setHeader")) headers.put((String)args[0], (String)args[1]);
                return null;
            });
        }
        JsonObject json() { return JsonParser.parseString(body.toString()).getAsJsonObject(); }
    }
    private static <T> T proxy(Class<T> type, InvocationHandler handler) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] { type }, handler));
    }
}
