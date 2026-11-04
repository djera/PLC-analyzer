package djera.session.manager;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import com.google.gson.*;
import djera.analyzer.models.*;

public final class SignalExplorer {
    public static final class Reference {
        public final ProgramNode program;
        public final ProgramNode.Network network;
        public final String elementId;
        public final String pin;
        Reference(ProgramNode program, ProgramNode.Network network, String elementId, String pin) {
            this.program = program; this.network = network; this.elementId = elementId; this.pin = pin;
        }
    }

    public static Map<String, List<Reference>> index(List<ProgramNode> programs) {
        Map<String, List<Reference>> result = new LinkedHashMap<>();
        for (ProgramNode program : programs) for (ProgramNode.Network network : program.networks)
            for (ProgramNode.Element element : network.elements.values())
                for (Map.Entry<String, String> operand : element.operandRefs.entrySet()) {
                    ProgramNode.Symbol symbol = program.symbols.get(operand.getValue());
                    String direction = element.pinDirections.get(operand.getKey());
                    if (direction == null) {
                        for (Map.Entry<String, String> pin : element.pinDirections.entrySet())
                            if (pin.getKey().equalsIgnoreCase(operand.getKey())) direction = pin.getValue();
                    }
                    if (direction == null && operand.getKey().matches("(?i)out[0-9]+"))
                        direction = element.pinDirections.get("OUT1");
                    if (symbol == null || symbol.memAddress == null) continue;
                    boolean coil = element.kind == ProgramNode.ElementKind.COIL && "operand".equals(operand.getKey());
                    if (coil || "OUTPUT".equals(direction) || "IN_OUT".equals(direction) || "RETURN".equals(direction))
                        result.computeIfAbsent(symbol.memAddress, key -> new ArrayList<>())
                            .add(new Reference(program, network, element.id, operand.getKey()));
                }
        return result;
    }

    public static JsonElement render(Map<String, Object> payload) throws IOException {
        String executable = System.getenv("EXPLORE_SIGNAL_NODE");
        if (executable == null || executable.isEmpty()) executable = "node";
        String script = System.getenv("EXPLORE_SIGNAL_RENDERER");
        if (script == null || script.isEmpty()) script = "electron/renderer/exploreSignal.cjs";
        if (!Files.isRegularFile(Paths.get(script))) throw new IOException("Explore renderer missing; build the Electron renderer first");
        ProcessBuilder builder = new ProcessBuilder(executable, script);
        builder.environment().put("ELECTRON_RUN_AS_NODE", "1");
        Process process = builder.start();
        CompletableFuture<String> output = CompletableFuture.supplyAsync(() -> read(process.getInputStream()));
        CompletableFuture<String> errors = CompletableFuture.supplyAsync(() -> read(process.getErrorStream()));
        try {
            try (Writer writer = new OutputStreamWriter(process.getOutputStream(), StandardCharsets.UTF_8)) {
                new Gson().toJson(payload, writer);
            }
            if (!process.waitFor(15, TimeUnit.SECONDS)) throw new IOException("Explore renderer timed out");
            String json = output.get(2, TimeUnit.SECONDS);
            if (process.exitValue() != 0) throw new IOException("Explore renderer failed: " + errors.get(2, TimeUnit.SECONDS));
            return JsonParser.parseString(json);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt(); throw new IOException("Explore interrupted", e);
        } catch (ExecutionException | TimeoutException e) {
            throw new IOException("Explore renderer failed", e);
        } finally { process.destroyForcibly(); }
    }

    private static String read(InputStream input) {
        try (Reader reader = new InputStreamReader(input, StandardCharsets.UTF_8)) {
            StringBuilder result = new StringBuilder(); char[] buffer = new char[4096]; int count;
            while ((count = reader.read(buffer)) != -1) result.append(buffer, 0, count);
            return result.toString();
        } catch (IOException e) { throw new CompletionException(e); }
    }
}
