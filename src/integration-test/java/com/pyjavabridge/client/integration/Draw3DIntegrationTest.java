package com.pyjavabridge.client.integration;

public class Draw3DIntegrationTest extends IntegrationTest {

    public Draw3DIntegrationTest(PaperServerManager server, FabricClientManager client) {
        super(server, client);
    }

    @Override
    public TestResult run() {
        long start = System.currentTimeMillis();
        try {
            String output = runProbeCase("client_mod_command_entities_query", "draw3d_cmd");
            long duration = System.currentTimeMillis() - start;

            boolean passed = output.contains("\"entities_query\"");
            return new TestResult("Draw3DIntegrationTest", passed,
                    passed ? "Draw 3D command verified" : "Draw 3D test failed: " + output.trim(),
                    duration);
        } catch (Exception e) {
            long duration = System.currentTimeMillis() - start;
            return new TestResult("Draw3DIntegrationTest", false,
                    "Exception: " + e.getMessage(), duration);
        }
    }
}
