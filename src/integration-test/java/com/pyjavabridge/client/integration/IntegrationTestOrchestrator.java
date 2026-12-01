package com.pyjavabridge.client.integration;

import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.io.PrintWriter;
import java.util.concurrent.TimeUnit;

public class IntegrationTestOrchestrator {
    private static final long SERVER_READY_TIMEOUT_MS = 180_000;
    // Time allowed for the Fabric client to actually JOIN Paper and register the
    // PJB session (HELLO_ACK received server-side). This is a real connection
    // gate, not a proxy for "the mod initialised".
    private static final long CLIENT_JOIN_TIMEOUT_MS = 150_000;

    private static PrintWriter logFile;
    private static int statusSeq = 0;

    public static void main(String[] args) {
        TestArgs testArgs = parseArgs(args);
        TestResultCollection results = new TestResultCollection();

        File serverDir = new File(testArgs.serverDir);
        File clientModDir = new File(testArgs.clientDir);
        File logsDir = new File(testArgs.logsDir);
        logsDir.mkdirs();

        File logFilePath = new File(logsDir, "orchestrator.log");
        try {
            logFile = new PrintWriter(new FileWriter(logFilePath, true), true);
        } catch (IOException e) {
            System.err.println("Cannot open log file: " + e.getMessage());
        }

        log("=== PJBClient Integration Test Orchestrator ===");
        log("Server dir: " + serverDir.getAbsolutePath());
        log("Client mod dir: " + clientModDir.getAbsolutePath());
        log("Logs dir: " + logsDir.getAbsolutePath());

        PaperServerManager server = null;
        FabricClientManager client = null;
        Process xvfb = null;
        boolean success = false;

        try {
            int serverPort;
            try (java.net.ServerSocket socket = new java.net.ServerSocket(0)) {
                serverPort = socket.getLocalPort();
            }
            log("Using port: " + serverPort);

            if (testArgs.headless) {
                String display = ":" + freeDisplayNumber();
                log("Starting private Xvfb on " + display + " (no window appears on your screen)...");
                xvfb = new ProcessBuilder("Xvfb", display, "-screen", "0", "1280x720x24", "-nolisten", "tcp")
                        .redirectErrorStream(true)
                        .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                        .start();
                waitForDisplay(display);
                FabricClientManager.setVirtualDisplay(display);
                log("Xvfb started.");
            } else {
                FabricClientManager.setVirtualDisplay(null);
            }

            // ---- Paper ----
            log("Starting Paper server...");
            server = new PaperServerManager(serverDir, new File(testArgs.paperJar),
                    new File(testArgs.serverPluginJar), serverPort, logsDir);
            server.prepare();
            server.start();
            if (!server.waitForReady(SERVER_READY_TIMEOUT_MS)) {
                throw new IllegalStateException("stage=server-start: Paper did not become ready in "
                        + SERVER_READY_TIMEOUT_MS + "ms");
            }
            log("Paper server is ready.");

            // ---- Fabric client ----
            log("Starting Fabric client...");
            client = new FabricClientManager(clientModDir, new File(testArgs.modJar),
                    new File(testArgs.fabricLoaderJar), serverPort, logsDir, testArgs.headless);
            client.prepare();
            client.start();
            log("Fabric client process started.");

            // ---- Real connection + handshake gate (server-authoritative) ----
            // Poll the server for a registered client-mod session; require the
            // player to be online AND isClientAvailable()==true (HELLO_ACK seen).
            long joinDeadline = System.currentTimeMillis() + CLIENT_JOIN_TIMEOUT_MS;
            boolean registered = false;
            String lastStatus = "(none)";
            while (System.currentTimeMillis() < joinDeadline) {
                if (!client.isRunning()) {
                    throw new IllegalStateException(
                            "stage=client-join: client process exited before joining (last server status="
                                    + lastStatus + ")");
                }
                String st = runStatusProbe(server);
                if (st != null) {
                    lastStatus = st;
                    if (st.contains("\"available\":true")) {
                        registered = true;
                        break;
                    }
                }
                Thread.sleep(1000);
            }
            if (!registered) {
                throw new IllegalStateException(
                        "stage=client-handshake: client did not join Paper / register PJB session within "
                                + CLIENT_JOIN_TIMEOUT_MS + "ms (last server status=" + lastStatus + ")");
            }
            log("Client joined Paper and PJB session registered (server confirmed HELLO_ACK). status=" + lastStatus);

            log("Running integration tests...");
            log("");

            final String only = System.getProperty("pjb.test.only", "");
            final java.util.List<IntegrationTest> tests = new java.util.ArrayList<>();

            tests.add(new ConnectionIntegrationTest(server, client));
            tests.add(new LifecycleIntegrationTest(server, client));

            tests.add(new CapabilitiesIntegrationTest(server, client));
            tests.add(new CommandIntegrationTest(server, client));
            tests.add(new SessionIntegrationTest(server, client));

            tests.add(new PermissionIntegrationTest(server, client));

            tests.add(new ScriptIntegrationTest(server, client));
            tests.add(new WasmIntegrationTest(server, client));
            tests.add(new ScriptControlIntegrationTest(server, client));

            tests.add(new CustomDataIntegrationTest(server, client));
            tests.add(new RequestDataIntegrationTest(server, client));

            tests.add(new ClientPrefIntegrationTest(server, client));
            tests.add(new UIIntegrationTest(server, client));

            tests.add(new RaycastIntegrationTest(server, client));
            tests.add(new EntitiesIntegrationTest(server, client));
            tests.add(new ParticlesIntegrationTest(server, client));
            tests.add(new MetricsIntegrationTest(server, client));

            tests.add(new NetworkIntegrationTest(server, client));
            tests.add(new ChatIntegrationTest(server, client));
            tests.add(new CommandsIntegrationTest(server, client));

            tests.add(new KeybindsIntegrationTest(server, client));

            tests.add(new AudioIntegrationTest(server, client));
            tests.add(new MicrophoneIntegrationTest(server, client));

            tests.add(new Draw2DIntegrationTest(server, client));
            tests.add(new Draw3DIntegrationTest(server, client));

            tests.add(new TextureIntegrationTest(server, client));
            tests.add(new AnimateIntegrationTest(server, client));
            tests.add(new VoiceIntegrationTest(server, client));
            tests.add(new HUDIntegrationTest(server, client));

            tests.add(new PlayerIntegrationTest(server, client));
            tests.add(new InventoryIntegrationTest(server, client));
            tests.add(new StorageIntegrationTest(server, client));
            tests.add(new LoggingIntegrationTest(server, client));

            tests.add(new TimersIntegrationTest(server, client));
            tests.add(new EventsIntegrationTest(server, client));

            tests.add(new ProtocolRobustnessIntegrationTest(server, client));
            tests.add(new PermissionRevocationIntegrationTest(server, client));
            tests.add(new ServerListIntegrationTest(server, client));
            tests.add(new CapabilityMatrixIntegrationTest(server, client));

            int total = 0;
            for (IntegrationTest t : tests) {
                String nm = t.getClass().getSimpleName();
                if (only == null || only.isEmpty() || nm.contains(only)) total++;
            }
            sendChat(server, "Running " + total + " integration test(s)...", "yellow");

            int idx = 0;
            for (IntegrationTest t : tests) {
                String nm = t.getClass().getSimpleName();
                if (!(only == null || only.isEmpty() || nm.contains(only))) continue;
                idx++;
                TestResult r = runWithTiming(t);
                results.add(r);
                sendChat(server, String.format("[%d/%d] %s: %s", idx, total, nm,
                        r.isPassed() ? "PASS" : "FAIL"), r.isPassed() ? "green" : "red");
            }

            log("");
            log("=== Integration Test Results ===");
            log(results.toString());
            success = results.allPassed();
            if (!success) {
                log("Some integration tests FAILED.");
            } else {
                log("All tests passed!");
            }

        } catch (Throwable e) {
            log("FATAL: " + e.getMessage());
            e.printStackTrace(new PrintWriter(logFile));
            dumpDiagnostics(client, server);
        } finally {
            // Always stop child processes and threads, regardless of outcome.
            if (client != null) {
                try { client.close(); } catch (Throwable ignored) {}
            }
            if (server != null) {
                try { server.close(); } catch (Throwable ignored) {}
            }
            if (xvfb != null) {
                xvfb.destroy();
                try { xvfb.waitFor(5, TimeUnit.SECONDS); } catch (InterruptedException ignored) {}
                if (xvfb.isAlive()) xvfb.destroyForcibly();
            }
            if (logFile != null) {
                logFile.flush();
                logFile.close();
            }
        }

        System.exit(success ? 0 : 1);
    }

    /**
     * Server-authoritative join/handshake check. Writes a {@code status} request
     * that the plugin answers with whether a player is online and whether a
     * client-mod session is registered (HELLO_ACK received). Returns the raw
     * JSON or null if the probe itself failed.
     */
    private static String runStatusProbe(PaperServerManager server) {
        try {
            File reqDir = new File(server.getServerDir(), "plugins/PyJavaBridge/test-requests");
            File resDir = new File(server.getServerDir(), "plugins/PyJavaBridge/test-results");
            reqDir.mkdirs();
            resDir.mkdirs();
            String id = "status_" + (statusSeq++);
            File res = new File(resDir, "matrix-" + id + ".json");
            res.delete();
            java.nio.file.Files.writeString(new File(reqDir, id + ".request").toPath(), "{}");
            long deadline = System.currentTimeMillis() + 8000;
            while (System.currentTimeMillis() < deadline) {
                if (res.exists() && res.length() > 0) {
                    return java.nio.file.Files.readString(res.toPath());
                }
                if (!server.isRunning()) {
                    return null;
                }
                Thread.sleep(150);
            }
            return null;
        } catch (Exception e) {
            return null;
        }
    }

    private static void dumpDiagnostics(FabricClientManager client, PaperServerManager server) {
        try {
            if (client != null) {
                log("--- client process running: " + client.isRunning() + " ---");
                log("--- client latest.log (tail) ---");
                log(tailOf(client.getLatestLog(), 40));
                log("--- client stdout (tail) ---");
                log(lastLines(client.getStdoutLog(), 30));
                log("--- client stderr (tail) ---");
                log(lastLines(client.getStderrLog(), 30));
            }
            if (server != null) {
                log("--- paper stdout (tail) ---");
                log(lastLines(server.getStdoutLog(), 30));
            }
        } catch (Throwable ignored) {
        }
    }

    private static String tailOf(java.nio.file.Path path, int lines) {
        try {
            if (path != null && java.nio.file.Files.exists(path)) {
                return lastLines(java.nio.file.Files.readString(path), lines);
            }
        } catch (Exception ignored) {
        }
        return "(unavailable)";
    }

    private static String lastLines(String s, int n) {
        if (s == null || s.isEmpty()) {
            return "(empty)";
        }
        String[] parts = s.split("\n");
        StringBuilder sb = new StringBuilder();
        int start = Math.max(0, parts.length - n);
        for (int i = start; i < parts.length; i++) {
            sb.append(parts[i]).append('\n');
        }
        return sb.toString();
    }

    private static void sendChat(PaperServerManager server, String message, String color) {
        try {
            java.io.File dir = new java.io.File(server.getServerDir(), "plugins/PyJavaBridge/test-requests");
            dir.mkdirs();
            String id = "chat_" + System.nanoTime();
            String msgEsc = message.replace("\\", "\\\\").replace("\"", "\\\"");
            String json = "{\"message\":\"" + msgEsc + "\",\"color\":\"" + color + "\"}";
            java.nio.file.Files.writeString(new java.io.File(dir, id + ".json").toPath(), json);
            java.nio.file.Files.writeString(new java.io.File(dir, id + ".request").toPath(), "{}");
        } catch (Exception ignored) {
        }
    }

    private static TestResult runWithTiming(IntegrationTest test) {
        long start = System.currentTimeMillis();
        TestResult result = test.run();
        long duration = System.currentTimeMillis() - start;
        return new TestResult(result.getName(), result.isPassed(), result.getMessage(), duration);
    }

    private static void log(String message) {
        System.out.println(message);
        if (logFile != null) {
            logFile.println(message);
            logFile.flush();
        }
    }

    private static TestArgs parseArgs(String[] args) {
        TestArgs testArgs = new TestArgs();
        String clientModDirProp = System.getProperty("clientModDir");
        if (clientModDirProp != null && !clientModDirProp.isEmpty()) {
            testArgs.clientDir = clientModDirProp;
        }
        for (int i = 0; i < args.length; i++) {
            switch (args[i]) {
                case "--server-port" -> testArgs.serverPort = Integer.parseInt(args[++i]);
                case "--server-dir" -> testArgs.serverDir = args[++i];
                case "--client-dir" -> testArgs.clientDir = args[++i];
                case "--logs-dir" -> testArgs.logsDir = args[++i];
                case "--mod-jar" -> testArgs.modJar = args[++i];
                case "--server-plugin-jar" -> testArgs.serverPluginJar = args[++i];
                case "--paper-jar" -> testArgs.paperJar = args[++i];
                case "--fabric-loader-jar" -> testArgs.fabricLoaderJar = args[++i];
                case "--headless" -> testArgs.headless = true;
                case "--show-window" -> testArgs.headless = false;
                default -> System.err.println("Unknown argument: " + args[i]);
            }
        }
        return testArgs;
    }

    private static class TestArgs {
        int serverPort = 25565;
        String serverDir = "build/integration-test/server";
        String clientDir = "build/integration-test/client-mod";
        String logsDir = "build/integration-test/logs";
        String modJar = "";
        String serverPluginJar = "";
        String paperJar = "";
        String fabricLoaderJar = "";
        boolean headless = true;
    }

    private static int freeDisplayNumber() throws java.io.IOException {
        for (int n = 99; n < 200; n++) {
            if (!java.nio.file.Files.exists(java.nio.file.Path.of("/tmp/.X11-unix/X" + n))) {
                return n;
            }
        }
        throw new java.io.IOException("no free X display between :99 and :199");
    }

    private static void waitForDisplay(String display) throws InterruptedException, java.io.IOException {
        java.nio.file.Path socket = java.nio.file.Path.of("/tmp/.X11-unix/X" + display.substring(1));
        for (int i = 0; i < 100; i++) {
            if (java.nio.file.Files.exists(socket)) {
                return;
            }
            Thread.sleep(100);
        }
        throw new java.io.IOException("Xvfb did not open " + display + " within 10s");
    }
}
