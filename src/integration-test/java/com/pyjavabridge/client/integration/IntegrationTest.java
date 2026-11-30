package com.pyjavabridge.client.integration;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.concurrent.TimeUnit;

public abstract class IntegrationTest {
    protected final PaperServerManager server;
    protected final FabricClientManager client;

    protected IntegrationTest(PaperServerManager server, FabricClientManager client) {
        this.server = server;
        this.client = client;
    }

    public abstract TestResult run();

    /**
     * Runs a probe case on the server by sending /pjbtest via stdin,
     * then waits for the result JSON file.
     */
    protected String runProbeCase(String caseName, String requestId)
            throws IOException, InterruptedException {
        String requestFile = String.format("%s-%s.json", caseName, requestId);
        File resultFile = new File(server.getServerDir(),
                "plugins/PyJavaBridge/test-results/" + requestFile);

        // Remove any stale result
        resultFile.delete();

        // Send the probe command to the server's stdin
        server.sendCommand("/pjbtest " + caseName + " " + requestId);

        // Wait for result file (bounded timeout - async writing may take a few seconds)
        long deadline = System.currentTimeMillis() + 60_000;
        while (System.currentTimeMillis() < deadline) {
            if (resultFile.exists()) {
                break;
            }
            if (!server.isRunning()) {
                throw new IOException("Paper server stopped while waiting for result");
            }
            Thread.sleep(200);
        }

        if (!resultFile.exists()) {
            throw new IOException("No result file for probe case: " + caseName);
        }

        return Files.readString(resultFile.toPath(), StandardCharsets.UTF_8);
    }

    protected TestResult makeResult(String name, boolean passed, String message) {
        return new TestResult(name, passed, message, 0);
    }

    protected TestResult makeResult(String name, boolean passed, String message, long durationMs) {
        return new TestResult(name, passed, message, durationMs);
    }

    /**
     * Directory where the plugin reads data-driven probe request specs.
     */
    protected File requestDir() {
        return new File(server.getServerDir(), "plugins/PyJavaBridge/test-requests");
    }

    /**
     * Directory where the plugin writes probe results.
     */
    protected File resultDir() {
        return new File(server.getServerDir(), "plugins/PyJavaBridge/test-results");
    }

    /**
     * Runs a data-driven matrix probe. Writes {@code specJson} to
     * {@code test-requests/<id>.json} plus a {@code <id>.request} trigger file
     * that the (test-mode) server plugin polls for, then waits for
     * {@code test-results/matrix-<id>.json}.
     */
    protected String runMatrixProbe(String id, String specJson) throws IOException, InterruptedException {
        File reqDir = requestDir();
        reqDir.mkdirs();
        File spec = new File(reqDir, id + ".json");
        Files.writeString(spec.toPath(), specJson, StandardCharsets.UTF_8);

        File resFile = new File(resultDir(), "matrix-" + id + ".json");
        resFile.delete();

        // Drop the trigger file last so the spec is fully written first.
        File trigger = new File(reqDir, id + ".request");
        Files.writeString(trigger.toPath(), "{}", StandardCharsets.UTF_8);

        long deadline = System.currentTimeMillis() + 12_000;
        while (System.currentTimeMillis() < deadline) {
            if (resFile.exists() && resFile.length() > 0) {
                break;
            }
            if (!server.isRunning()) {
                throw new IOException("Paper server stopped while waiting for matrix result: " + id);
            }
            Thread.sleep(50);
        }
        if (!resFile.exists() || resFile.length() == 0) {
            throw new IOException("No matrix result for: " + id);
        }
        return Files.readString(resFile.toPath(), StandardCharsets.UTF_8);
    }
}
