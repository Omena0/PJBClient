package com.pyjavabridge.client.integration;

public class SessionIntegrationTest extends IntegrationTest {

    public SessionIntegrationTest(PaperServerManager server, FabricClientManager client) {
        super(server, client);
    }

    @Override
    public TestResult run() {
        long start = System.currentTimeMillis();
        try {
            String output = runProbeCase("client_mod_command_metrics", "session_metrics");
            long duration = System.currentTimeMillis() - start;

            boolean passed = output.contains("\"metrics\"");
            return new TestResult("SessionIntegrationTest", passed,
                    passed ? "Session commands verified" : "Session test failed: " + output.trim(),
                    duration);
        } catch (Exception e) {
            long duration = System.currentTimeMillis() - start;
            return new TestResult("SessionIntegrationTest", false,
                    "Exception: " + e.getMessage(), duration);
        }
    }
}
