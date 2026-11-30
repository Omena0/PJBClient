package com.pyjavabridge.client.integration;

public class HUDIntegrationTest extends IntegrationTest {

    public HUDIntegrationTest(PaperServerManager server, FabricClientManager client) {
        super(server, client);
    }

    @Override
    public TestResult run() {
        long start = System.currentTimeMillis();
        try {
            String output = runProbeCase("client_mod_script_control", "hud_cmd");
            long duration = System.currentTimeMillis() - start;

            boolean passed = output.contains("\"register\"");
            return new TestResult("HUDIntegrationTest", passed,
                    passed ? "HUD command verified" : "HUD test failed: " + output.trim(),
                    duration);
        } catch (Exception e) {
            long duration = System.currentTimeMillis() - start;
            return new TestResult("HUDIntegrationTest", false,
                    "Exception: " + e.getMessage(), duration);
        }
    }
}
