package com.pyjavabridge.client.integration;

public class CapabilitiesIntegrationTest extends IntegrationTest {

    public CapabilitiesIntegrationTest(PaperServerManager server, FabricClientManager client) {
        super(server, client);
    }

    @Override
    public TestResult run() {
        long start = System.currentTimeMillis();
        try {
            String output = runProbeCase("client_mod_capabilities", "caps_metrics");
            long duration = System.currentTimeMillis() - start;

            boolean passed = output.contains("\"metrics\"");
            return new TestResult("CapabilitiesIntegrationTest", passed,
                    passed ? "Capabilities verified" : "Capabilities check failed: " + output.trim(),
                    duration);
        } catch (Exception e) {
            long duration = System.currentTimeMillis() - start;
            return new TestResult("CapabilitiesIntegrationTest", false,
                    "Exception: " + e.getMessage(), duration);
        }
    }
}
