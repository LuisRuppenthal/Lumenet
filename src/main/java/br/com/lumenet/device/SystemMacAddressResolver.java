package br.com.lumenet.device;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class SystemMacAddressResolver implements MacAddressResolver {

    private static final Pattern MAC_PATTERN =
            Pattern.compile("(?i)([0-9a-f]{2}([:-][0-9a-f]{2}){5})");

    @Override
    public String resolve(String host) {
        if (host == null || host.isBlank()) {
            return null;
        }
        Path procArp = Path.of("/proc/net/arp");
        if (Files.isRegularFile(procArp)) {
            String mac = resolveFromProcArp(procArp, host);
            if (mac != null) {
                return mac;
            }
        }
        return resolveFromArpCommand(host);
    }

    private String resolveFromProcArp(Path procArp, String host) {
        try (BufferedReader reader = Files.newBufferedReader(
                procArp,
                StandardCharsets.UTF_8
        )) {
            reader.readLine();
            String line;
            while ((line = reader.readLine()) != null) {
                String[] fields = line.trim().split("\\s+");
                if (fields.length >= 4
                        && fields[0].equals(host)
                        && !fields[3].equals("00:00:00:00:00:00")) {
                    return normalize(fields[3]);
                }
            }
        } catch (IOException ignored) {
            return null;
        }
        return null;
    }

    private String resolveFromArpCommand(String host) {
        try {
            Process process = new ProcessBuilder(
                    isWindows() ? "arp" : "arp",
                    isWindows() ? "-a" : "-an"
            ).redirectErrorStream(true).start();
            try (BufferedReader reader = new BufferedReader(
                    new java.io.InputStreamReader(
                            process.getInputStream(),
                            StandardCharsets.UTF_8
                    )
            )) {
                String line;
                while ((line = reader.readLine()) != null) {
                    if (!isHostEntry(line, host)) {
                        continue;
                    }
                    Matcher matcher = MAC_PATTERN.matcher(line);
                    if (matcher.find()) {
                        return normalize(matcher.group(1));
                    }
                }
            }
            process.waitFor();
        } catch (IOException | InterruptedException exception) {
            if (exception instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
        }
        return null;
    }

    static boolean isHostEntry(String line, String host) {
        String[] fields = line.trim().split("\\s+");
        if (fields.length < 2) {
            return false;
        }
        String entryHost = fields[0];
        if (entryHost.startsWith("(") && entryHost.endsWith(")")) {
            entryHost = entryHost.substring(1, entryHost.length() - 1);
        }
        return entryHost.equals(host);
    }

    private boolean isWindows() {
        return System.getProperty("os.name", "")
                .toLowerCase(Locale.ROOT)
                .contains("windows");
    }

    private String normalize(String mac) {
        String value = mac.replace('-', ':').toUpperCase(Locale.ROOT);
        return MAC_PATTERN.matcher(value).matches() ? value : null;
    }
}

@FunctionalInterface
interface MacAddressResolver {
    String resolve(String host);
}
