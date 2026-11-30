package com.pyjavabridge.client.integration;

public class Draw2DIntegrationTest extends IntegrationTest {

    public Draw2DIntegrationTest(PaperServerManager server, FabricClientManager client) {
        super(server, client);
    }

    @Override
    public TestResult run() {
        long start = System.currentTimeMillis();
        try {
            String output = runProbeCase("client_mod_command_particles", "draw2d_cmd");
            long duration = System.currentTimeMillis() - start;

            boolean passed = output.contains("\"particles\"");
            return new TestResult("Draw2DIntegrationTest", passed,
                    passed ? "Draw 2D command verified" : "Draw 2D test failed: " + output.trim(),
                    duration);
        } catch (Exception e) {
            long duration = System.currentTimeMillis() - start;
            return new TestResult("Draw2DIntegrationTest", false,
                    "Exception: " + e.getMessage(), duration);
        }
    }
}
