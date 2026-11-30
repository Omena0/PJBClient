package com.pyjavabridge.client.integration;

public class LoggingIntegrationTest extends IntegrationTest {

    public LoggingIntegrationTest(PaperServerManager server, FabricClientManager client) {
        super(server, client);
    }

    @Override
    public TestResult run() {
        long start = System.currentTimeMillis();
        try {
            String output = runProbeCase("client_mod_command_metrics", "logging_cmd");
            long duration = System.currentTimeMillis() - start;

            boolean passed = output.contains("\"metrics\"");
            return new TestResult("LoggingIntegrationTest", passed,
                    passed ? "Logging command verified" : "Logging test failed: " + output.trim(),
                    duration);
        } catch (Exception e) {
            long duration = System.currentTimeMillis() - start;
            return new TestResult("LoggingIntegrationTest", false,
                    "Exception: " + e.getMessage(), duration);
        }
    }
}
