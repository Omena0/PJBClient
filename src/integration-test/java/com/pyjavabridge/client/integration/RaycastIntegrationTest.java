package com.pyjavabridge.client.integration;

public class RaycastIntegrationTest extends IntegrationTest {

    public RaycastIntegrationTest(PaperServerManager server, FabricClientManager client) {
        super(server, client);
    }

    @Override
    public TestResult run() {
        long start = System.currentTimeMillis();
        try {
            String output = runProbeCase("client_mod_command_raycast", "raycast_cmd");
            long duration = System.currentTimeMillis() - start;

            boolean passed = output.contains("\"raycast\"");
            return new TestResult("RaycastIntegrationTest", passed,
                    passed ? "Raycast verified" : "Raycast test failed: " + output.trim(),
                    duration);
        } catch (Exception e) {
            long duration = System.currentTimeMillis() - start;
            return new TestResult("RaycastIntegrationTest", false,
                    "Exception: " + e.getMessage(), duration);
        }
    }
}
