package com.pyjavabridge.client.integration;

public class ClientPrefIntegrationTest extends IntegrationTest {

    public ClientPrefIntegrationTest(PaperServerManager server, FabricClientManager client) {
        super(server, client);
    }

    @Override
    public TestResult run() {
        long start = System.currentTimeMillis();
        try {
            String output = runProbeCase("client_mod_client_pref_set_get", "client_pref");
            long duration = System.currentTimeMillis() - start;

            boolean passed = output.contains("\"set\"") && output.contains("\"get\"");
            return new TestResult("ClientPrefIntegrationTest", passed,
                    passed ? "Client pref verified" : "Client pref test failed: " + output.trim(),
                    duration);
        } catch (Exception e) {
            long duration = System.currentTimeMillis() - start;
            return new TestResult("ClientPrefIntegrationTest", false,
                    "Exception: " + e.getMessage(), duration);
        }
    }
}
