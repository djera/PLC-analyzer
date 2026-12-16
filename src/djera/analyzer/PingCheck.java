package djera.analyzer;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * Whether a host answers ICMP echo at all, independent of any identification protocol - shells
 * out to the system 'ping' rather than Java's InetAddress.isReachable(), since that one often
 * needs raw-socket privileges for real ICMP and silently falls back to a TCP/7 probe otherwise,
 * which can misreport a host as unreachable even when plain 'ping' from the same box succeeds.
 */
public final class PingCheck {
    private PingCheck() { }

    private static final int PACKET_COUNT = 3;

    public static Map<String, Object> check(String ip, int timeoutSeconds) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("ip", ip);
        try {
            Process process = new ProcessBuilder("ping", "-c", String.valueOf(PACKET_COUNT), "-W", String.valueOf(timeoutSeconds), ip)
                .redirectErrorStream(true)
                .start();
            boolean finished = process.waitFor((timeoutSeconds * (long) PACKET_COUNT) + 2L, TimeUnit.SECONDS);
            if (!finished) {
                process.destroyForcibly();
                result.put("ok", true);
                result.put("online", false);
                return result;
            }
            result.put("ok", true);
            result.put("online", process.exitValue() == 0);
        } catch (IOException | InterruptedException e) {
            if (e instanceof InterruptedException) Thread.currentThread().interrupt();
            result.put("ok", false);
            result.put("error", e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
        }
        return result;
    }
}
