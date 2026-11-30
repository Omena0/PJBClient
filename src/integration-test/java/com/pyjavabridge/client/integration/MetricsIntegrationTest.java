package com.pyjavabridge.client.integration;

public class MetricsIntegrationTest extends IntegrationTest {

    public MetricsIntegrationTest(PaperServerManager server, FabricClientManager client) {
        super(server, client);
    }

    @Override
    public TestResult run() {
        long start = System.currentTimeMillis();
        try {
            String output = runProbeCase("client_mod_command_metrics", "metrics_cmd");
            long duration = System.currentTimeMillis() - start;

            boolean passed = output.contains("\"metrics\"");
            return new TestResult("MetricsIntegrationTest", passed,
                    passed ? "Metrics verified" : "Metrics test failed: " + output.trim(),
                    duration);
        } catch (Exception e) {
            long duration = System.currentTimeMillis() - start;
            return new TestResult("MetricsIntegrationTest", false,
                    "Exception: " + e.getMessage(), duration);
        }
    }
}
