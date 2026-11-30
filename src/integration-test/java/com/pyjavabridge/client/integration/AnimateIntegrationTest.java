package com.pyjavabridge.client.integration;

public class AnimateIntegrationTest extends IntegrationTest {

    public AnimateIntegrationTest(PaperServerManager server, FabricClientManager client) {
        super(server, client);
    }

    @Override
    public TestResult run() {
        long start = System.currentTimeMillis();
        try {
            String output = runProbeCase("client_mod_script_control", "animate_cmd");
            long duration = System.currentTimeMillis() - start;

            boolean passed = output.contains("\"register\"") && output.contains("\"start\"");
            return new TestResult("AnimateIntegrationTest", passed,
                    passed ? "Script control verified" : "Script control test failed: " + output.trim(),
                    duration);
        } catch (Exception e) {
            long duration = System.currentTimeMillis() - start;
            return new TestResult("AnimateIntegrationTest", false,
                    "Exception: " + e.getMessage(), duration);
        }
    }
}
