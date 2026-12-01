package com.pyjavabridge.client.integration;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Verifies the vanilla multiplayer server list fetched the proto-v2 status from
 * the real Paper server before the client connected. The client is driven by
 * ServerListTestHook, which opens the server list instead of using Quick Play.
 */
public class ServerListIntegrationTest extends IntegrationTest {
    private static final String APPLIED = "PJB_TEST server-list status applied";
    private static final String CONNECT = "PJB_TEST server-list connect target=";
    private static final String NOT_APPLIED = "PJB_TEST server-list status not applied";

    public ServerListIntegrationTest(PaperServerManager server, FabricClientManager client) {
        super(server, client);
    }

    @Override
    public TestResult run() {
        long start = System.currentTimeMillis();
        try {
            String log = Files.readString(client.getLatestLogPath(), StandardCharsets.UTF_8);
            if (log.contains(NOT_APPLIED)) {
                return fail(start, "server list did not receive a proto-v2 status");
            }
            if (!log.contains(APPLIED)) {
                return fail(start, "server list status was never applied");
            }
            if (!log.contains(CONNECT)) {
                return fail(start, "server list did not connect to the server");
            }
            return new TestResult("ServerListIntegrationTest", true,
                    "Server list fetched the proto-v2 status and connected", System.currentTimeMillis() - start);
        } catch (Exception e) {
            return fail(start, "exception: " + e.getMessage());
        }
    }

    private TestResult fail(long start, String message) {
        return new TestResult("ServerListIntegrationTest", false, message, System.currentTimeMillis() - start);
    }
}
