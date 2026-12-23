package djera.analyzer;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/**
 * Finds kiosk terminals on the server's own LAN without a hostname guess: every terminal
 * provisioned by the ansible-terminal "kiosk" role runs x0vncserver on TCP/5900
 * (kiosk/templates/new_vnc.service) and sshd on TCP/22. Neither port alone is unique to a
 * terminal (VMware consoles and other RFB-speaking appliances also answer on 5900), so both
 * must be open before a device counts as a terminal. Reading the RFB greeting and checking the
 * SSH port is open does not attempt to authenticate on either.
 */
public final class TerminalDiscovery {
    private TerminalDiscovery() { }

    private static final int VNC_PORT = 5900;
    private static final int SSH_PORT = 22;
    private static final int CONNECT_TIMEOUT_MS = 400;
    private static final int READ_TIMEOUT_MS = 500;
    private static final int CONCURRENCY = 40;

    public static Map<String, Object> sweep() {
        Map<String, Object> result = new LinkedHashMap<>();
        String localIp;
        try {
            localIp = localIpv4();
        } catch (IOException | InterruptedException e) {
            if (e instanceof InterruptedException) Thread.currentThread().interrupt();
            result.put("ok", false);
            result.put("error", e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
            return result;
        }
        String networkPrefix = localIp.substring(0, localIp.lastIndexOf('.') + 1);

        List<String> candidates = new ArrayList<>();
        for (int host = 1; host <= 254; host++) {
            String ip = networkPrefix + host;
            if (!ip.equals(localIp)) candidates.add(ip);
        }

        ExecutorService pool = Executors.newFixedThreadPool(CONCURRENCY);
        try {
            List<Future<Map<String, String>>> futures = new ArrayList<>();
            for (String ip : candidates) {
                Callable<Map<String, String>> task = () -> probe(ip);
                futures.add(pool.submit(task));
            }
            List<Map<String, String>> devices = new ArrayList<>();
            for (Future<Map<String, String>> future : futures) {
                try {
                    Map<String, String> device = future.get();
                    if (device != null) devices.add(device);
                } catch (Exception ignored) { }
            }
            result.put("ok", true);
            result.put("network", networkPrefix + "0/24");
            result.put("devices", devices);
        } finally {
            pool.shutdown();
        }
        return result;
    }

    private static Map<String, String> probe(String ip) {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(ip, VNC_PORT), CONNECT_TIMEOUT_MS);
            socket.setSoTimeout(READ_TIMEOUT_MS);
            InputStream in = socket.getInputStream();
            byte[] buffer = new byte[12];
            int read = 0;
            while (read < buffer.length) {
                int count = in.read(buffer, read, buffer.length - read);
                if (count < 0) break;
                read += count;
            }
            String banner = new String(buffer, 0, read, StandardCharsets.US_ASCII);
            if (!banner.startsWith("RFB ")) return null;
            if (!isOpen(ip, SSH_PORT)) return null;
            Map<String, String> device = new LinkedHashMap<>();
            device.put("ip", ip);
            device.put("rfbVersion", banner.substring(4).trim());
            return device;
        } catch (IOException e) {
            return null;
        }
    }

    private static boolean isOpen(String ip, int port) {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(ip, port), CONNECT_TIMEOUT_MS);
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    private static String localIpv4() throws IOException, InterruptedException {
        String routeLine = shell("ip", "-o", "-4", "route", "show", "default");
        String iface = fieldAfter(routeLine, "dev");
        if (iface == null) throw new IOException("Could not determine default network interface");
        String addrLine = shell("ip", "-o", "-4", "addr", "show", iface);
        String inetField = fieldAfter(addrLine, "inet");
        if (inetField == null) throw new IOException("Could not determine local IPv4 address on " + iface);
        return inetField.split("/")[0];
    }

    private static String fieldAfter(String line, String key) {
        String[] tokens = line.trim().split("\\s+");
        for (int i = 0; i < tokens.length - 1; i++) {
            if (tokens[i].equals(key)) return tokens[i + 1];
        }
        return null;
    }

    private static String shell(String... command) throws IOException, InterruptedException {
        Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
        StringBuilder output = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) output.append(line).append('\n');
        }
        if (!process.waitFor(5, TimeUnit.SECONDS)) {
            process.destroyForcibly();
            throw new IOException(String.join(" ", command) + " timed out");
        }
        if (process.exitValue() != 0) throw new IOException(String.join(" ", command) + " failed: " + output);
        return output.toString();
    }
}
