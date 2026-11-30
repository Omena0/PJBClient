package com.pyjavabridge.client.integration;

public class PlayerIntegrationTest extends IntegrationTest {

    public PlayerIntegrationTest(PaperServerManager server, FabricClientManager client) {
        super(server, client);
    }

    @Override
    public TestResult run() {
        long start = System.currentTimeMillis();
        try {
            String output = runProbeCase("client_mod_command_entities_list", "player_cmd");
            long duration = System.currentTimeMillis() - start;

            boolean passed = output.contains("\"entities_list\"");
            return new TestResult("PlayerIntegrationTest", passed,
                    passed ? "Player command verified" : "Player test failed: " + output.trim(),
                    duration);
        } catch (Exception e) {
            long duration = System.currentTimeMillis() - start;
            return new TestResult("PlayerIntegrationTest", false,
                    "Exception: " + e.getMessage(), duration);
        }
    }
}
