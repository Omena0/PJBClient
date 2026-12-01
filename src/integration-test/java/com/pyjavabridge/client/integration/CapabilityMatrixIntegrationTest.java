package com.pyjavabridge.client.integration;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Denial check for a capability that must not run without its permission.
 *
 * <p>Invokes {@code chat.send} with nothing granted. The client log produced
 * during the probe must contain only the permission-denied lines for that
 * capability. Any other log line (chat output, exceptions, warnings, errors)
 * means the implementation ran or failed beyond the permission gate. Functional
 * behaviour is covered by the per-feature tests, not here.</p>
 */
public class CapabilityMatrixIntegrationTest extends IntegrationTest {

    private static final String CAPABILITY = "chat.send";
    private static final String MESSAGE = "integration hello";
    private static final int DENIED_TIMEOUT_MS = 3000;
    private static final int LOG_FLUSH_MS = 300;
    private static final Pattern HARNESS_PROGRESS_LINE = Pattern.compile(
            "\\[System\\] \\[CHAT\\] (Running \\d+ integration test\\(s\\)\\.\\.\\.|\\[\\d+/\\d+\\] .*: (PASS|FAIL))$");
    private static final Pattern DENIAL_LINE = Pattern.compile(
            "(capability: |\\[capability\\] |Capability ')" + Pattern.quote(CAPABILITY) + "(\\s|'|$)");

    public CapabilityMatrixIntegrationTest(PaperServerManager server, FabricClientManager client) {
        super(server, client);
    }

    @Override
    public TestResult run() {
        long start = System.currentTimeMillis();
        try {
            JsonObject args = new JsonObject();
            args.addProperty("message", MESSAGE);

            JsonObject spec = new JsonObject();
            spec.add("grant", new JsonArray());
            spec.addProperty("capability", CAPABILITY);
            spec.add("args", args);
            spec.addProperty("settle_ms", 0);
            spec.addProperty("timeout_ms", DENIED_TIMEOUT_MS);

            long mark = clientLogLength();
            String response = runMatrixProbe("denied_" + CAPABILITY.replace('.', '_'),
                    new Gson().toJson(spec)).trim();
            Thread.sleep(LOG_FLUSH_MS);
            List<String> unexpected = unexpectedLines(clientLogSince(mark));

            boolean onlyPermissionError = response.contains("PERMISSION_DENIED")
                    && !response.contains("EXCEPTION")
                    && !response.contains("CAPABILITY_EXECUTION_FAILED");
            boolean passed = onlyPermissionError && unexpected.isEmpty();
            String message;
            if (!unexpected.isEmpty()) {
                message = "unexpected log lines while denied: " + String.join(" | ",
                        unexpected.subList(0, Math.min(3, unexpected.size())));
            } else if (!onlyPermissionError) {
                message = "expected only PERMISSION_DENIED: " + response;
            } else {
                message = CAPABILITY + " denied without side effects";
            }
            return new TestResult("CapabilityMatrixIntegrationTest", passed, message,
                    System.currentTimeMillis() - start);
        } catch (Exception e) {
            return new TestResult("CapabilityMatrixIntegrationTest", false,
                    "Exception: " + e.getMessage(), System.currentTimeMillis() - start);
        }
    }

    private long clientLogLength() {
        try {
            Path log = client.getLatestLogPath();
            return Files.exists(log) ? Files.size(log) : 0L;
        } catch (Exception e) {
            return 0L;
        }
    }

    private String clientLogSince(long mark) {
        try {
            Path log = client.getLatestLogPath();
            if (!Files.exists(log)) {
                return "";
            }
            byte[] all = Files.readAllBytes(log);
            if (mark >= all.length) {
                return "";
            }
            return new String(all, (int) mark, all.length - (int) mark, StandardCharsets.UTF_8);
        } catch (Exception e) {
            return "";
        }
    }

    /** Log lines produced during the probe that are not the expected denial lines for the capability. */
    private static List<String> unexpectedLines(String newClientLog) {
        List<String> out = new ArrayList<>();
        for (String line : newClientLog.split("\\R")) {
            if (line.isBlank() || HARNESS_PROGRESS_LINE.matcher(line.trim()).find()) {
                continue;
            }
            if (line.contains("PERMISSION_DENIED") || line.contains("Permission denied")) {
                if (DENIAL_LINE.matcher(line).find()) {
                    continue;
                }
            }
            out.add(line.trim());
        }
        return out;
    }
}
