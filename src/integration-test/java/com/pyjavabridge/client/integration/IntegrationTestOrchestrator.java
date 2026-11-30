package com.pyjavabridge.client.integration;

import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.io.PrintWriter;
import java.util.concurrent.TimeUnit;

public class IntegrationTestOrchestrator {
    private static final long SERVER_READY_TIMEOUT_MS = 300_000;
    private static final long CLIENT_CONNECT_TIMEOUT_MS = 300_000;

    private static PrintWriter logFile;

    public static void main(String[] args) {
        TestArgs testArgs = parseArgs(args);
        TestResultCollection results = new TestResultCollection();

        File serverDir = new File(testArgs.serverDir);
        File clientModDir = new File(testArgs.clientDir);
        File logsDir = new File(testArgs.logsDir);
        logsDir.mkdirs();

        // Open log file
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

        // Find an available port
        int serverPort;
        try (java.net.ServerSocket socket = new java.net.ServerSocket(0)) {
            serverPort = socket.getLocalPort();
        } catch (IOException e) {
            log("FATAL: Cannot find available port: " + e.getMessage());
            System.exit(1);
            return;
        }
        log("Using port: " + serverPort);

        PaperServerManager server = null;
        FabricClientManager client = null;
        Process xvfb = null;

        try {
            // Start virtual display for headless client, unless one is already
            // provided (e.g. CI sets DISPLAY=:99 with its own Xvfb).
            String presetDisplay = System.getenv("DISPLAY");
            if (testArgs.headless && (presetDisplay == null || presetDisplay.isBlank())) {
                log("Starting Xvfb...");
                xvfb = new ProcessBuilder("Xvfb", ":99", "-screen", "0", "1024x768x24")
                        .redirectErrorStream(true)
                        .start();
                try { Thread.sleep(1500); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
                log("Xvfb started.");
            }

            log("Starting Paper server...");
            server = new PaperServerManager(
                    serverDir,
                    new File(testArgs.paperJar),
                    new File(testArgs.serverPluginJar),
                    serverPort,
                    logsDir);
            server.prepare();
            server.start();

            boolean serverReady = server.waitForReady(SERVER_READY_TIMEOUT_MS);
            if (!serverReady) {
                log("FATAL: Paper server did not become ready in time");
                log("--- STDOUT ---");
                log(server.getStdoutLog());
                log("--- STDERR ---");
                log(server.getStderrLog());
                System.exit(1);
            }
            log("Paper server is ready.");

            log("Starting Fabric client...");
            client = new FabricClientManager(
                    clientModDir,
                    new File(testArgs.modJar),
                    new File(testArgs.fabricLoaderJar),
                    serverPort,
                    logsDir,
                    testArgs.headless);
            client.prepare();
            client.start();

            boolean clientConnected = client.waitForConnected(CLIENT_CONNECT_TIMEOUT_MS);
            if (!clientConnected) {
                log("FATAL: Fabric client did not connect in time");
                log("--- CLIENT STDOUT ---");
                log(client.getStdoutLog());
                log("--- CLIENT STDERR ---");
                log(client.getStderrLog());
                System.exit(1);
            }
            log("Fabric client connected.");

            // Wait for the actual client_mod channel handshake (HELLO_ACK) so
            // the first probes don't race the session registration.
            if (!client.waitForReady(CLIENT_CONNECT_TIMEOUT_MS)) {
                log("FATAL: Fabric client did not complete the client_mod handshake in time");
                System.exit(1);
            }
            log("Client-mod handshake completed (HELLO_ACK observed).");

            log("Running integration tests...");
            log("");

            final String only = System.getProperty("pjb.test.only", "");

            // Connection & lifecycle
            addTest(results, only, new ConnectionIntegrationTest(server, client));
            // Server-side Python API functional self-test (run early: fresh handles)
            addTest(results, only, new PythonApiIntegrationTest(server, client));
            addTest(results, only, new LifecycleIntegrationTest(server, client));

            // Core API
            addTest(results, only, new CapabilitiesIntegrationTest(server, client));
            addTest(results, only, new CommandIntegrationTest(server, client));
            addTest(results, only, new SessionIntegrationTest(server, client));

            // Permissions
            addTest(results, only, new PermissionIntegrationTest(server, client));

            // Scripts
            addTest(results, only, new ScriptIntegrationTest(server, client));
            addTest(results, only, new WasmIntegrationTest(server, client));
            addTest(results, only, new ScriptControlIntegrationTest(server, client));

            // Data
            addTest(results, only, new CustomDataIntegrationTest(server, client));
            addTest(results, only, new RequestDataIntegrationTest(server, client));

            // Client prefs & UI
            addTest(results, only, new ClientPrefIntegrationTest(server, client));
            addTest(results, only, new UIIntegrationTest(server, client));

            // World/Gameplay
            addTest(results, only, new RaycastIntegrationTest(server, client));
            addTest(results, only, new EntitiesIntegrationTest(server, client));
            addTest(results, only, new ParticlesIntegrationTest(server, client));
            addTest(results, only, new MetricsIntegrationTest(server, client));

            // Network, Chat, Commands
            addTest(results, only, new NetworkIntegrationTest(server, client));
            addTest(results, only, new ChatIntegrationTest(server, client));
            addTest(results, only, new CommandsIntegrationTest(server, client));

            // Input
            addTest(results, only, new KeybindsIntegrationTest(server, client));

            // Media
            addTest(results, only, new AudioIntegrationTest(server, client));
            addTest(results, only, new MicrophoneIntegrationTest(server, client));

            // Drawing
            addTest(results, only, new Draw2DIntegrationTest(server, client));
            addTest(results, only, new Draw3DIntegrationTest(server, client));

            // Texture, Animate, Voice, HUD
            addTest(results, only, new TextureIntegrationTest(server, client));
            addTest(results, only, new AnimateIntegrationTest(server, client));
            addTest(results, only, new VoiceIntegrationTest(server, client));
            addTest(results, only, new HUDIntegrationTest(server, client));

            // Player, Inventory, Storage, Logger
            addTest(results, only, new PlayerIntegrationTest(server, client));
            addTest(results, only, new InventoryIntegrationTest(server, client));
            addTest(results, only, new StorageIntegrationTest(server, client));
            addTest(results, only, new LoggingIntegrationTest(server, client));

            // Timers & Events
            addTest(results, only, new TimersIntegrationTest(server, client));
            addTest(results, only, new EventsIntegrationTest(server, client));

            // Protocol robustness
            addTest(results, only, new ProtocolRobustnessIntegrationTest(server, client));

            // Permission revocation: grant -> invoke -> revoke -> denied
            addTest(results, only, new PermissionRevocationIntegrationTest(server, client));

            // Exhaustive capability matrix: every registered capability, denied + granted
            addTest(results, only, new CapabilityMatrixIntegrationTest(server, client));

            log("");
            log("=== Integration Test Results ===");
            log(results.toString());

            if (!results.allPassed()) {
                System.exit(1);
            }
            log("All tests passed!");

        } catch (Exception e) {
            log("FATAL: Integration test failed with exception: " + e.getMessage());
            e.printStackTrace(new java.io.PrintWriter(logFile));
            System.exit(1);
        } finally {
            if (client != null) {
                try { client.close(); } catch (Exception ignored) {}
            }
            if (server != null) {
                try { server.close(); } catch (Exception ignored) {}
            }
            if (xvfb != null) {
                xvfb.destroy();
                try { xvfb.waitFor(5, TimeUnit.SECONDS); } catch (InterruptedException ignored) {}
            }
            if (logFile != null) {
                logFile.close();
            }
        }
    }

    private static void addTest(TestResultCollection results, String only, IntegrationTest test) {
        String name = test.getClass().getSimpleName();
        if (only == null || only.isEmpty() || name.contains(only)) {
            results.add(runWithTiming(test));
        }
    }

    private static TestResult runWithTiming(IntegrationTest test) {
        long start = System.currentTimeMillis();
        TestResult result = test.run();
        long duration = System.currentTimeMillis() - start;
        // Override duration with actual measured time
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
        // Read from system properties (set via -P in Gradle)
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
}
