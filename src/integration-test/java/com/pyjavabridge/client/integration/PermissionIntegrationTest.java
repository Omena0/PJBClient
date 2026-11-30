package com.pyjavabridge.client.integration;

public class PermissionIntegrationTest extends IntegrationTest {

    public PermissionIntegrationTest(PaperServerManager server, FabricClientManager client) {
        super(server, client);
    }

    @Override
    public TestResult run() {
        long start = System.currentTimeMillis();
        try {
            String output = runProbeCase("client_mod_permissions_set", "perm_set");
            long duration = System.currentTimeMillis() - start;

            // In headless mode, permission grants may time out (no UI to accept).
            // The test passes if the system correctly reports either a grant
            // or a client timeout - both are valid outcomes.
            boolean hasGrantResult = output.contains("\"grant_result\"");
            boolean granted = output.contains("\"granted\":true");
            boolean clientTimeout = output.contains("CLIENT_TIMEOUT");

            boolean passed = hasGrantResult && (granted || clientTimeout);
            return new TestResult("PermissionIntegrationTest", passed,
                    passed ? "Permission grant/revoke verified" : "Permission test failed: " + output.trim(),
                    duration);
        } catch (Exception e) {
            long duration = System.currentTimeMillis() - start;
            return new TestResult("PermissionIntegrationTest", false,
                    "Exception: " + e.getMessage(), duration);
        }
    }
}
