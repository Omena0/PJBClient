package com.pyjavabridge.client.integration;

public class LifecycleIntegrationTest extends IntegrationTest {

    public LifecycleIntegrationTest(PaperServerManager server, FabricClientManager client) {
        super(server, client);
    }

    @Override
    public TestResult run() {
        long start = System.currentTimeMillis();
        try {
            String output = runProbeCase("client_mod_handshake", "lifecycle_handshake");
            long duration = System.currentTimeMillis() - start;

            boolean passed = output.contains("\"available\":true");
            return new TestResult("LifecycleIntegrationTest", passed,
                    passed ? "Full handshake verified" : "Handshake failed: " + output.trim(),
                    duration);
        } catch (Exception e) {
            long duration = System.currentTimeMillis() - start;
            return new TestResult("LifecycleIntegrationTest", false,
                    "Exception: " + e.getMessage(), duration);
        }
    }
}
