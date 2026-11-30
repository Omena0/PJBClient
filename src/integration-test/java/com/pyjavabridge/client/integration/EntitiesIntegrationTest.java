package com.pyjavabridge.client.integration;

public class EntitiesIntegrationTest extends IntegrationTest {

    public EntitiesIntegrationTest(PaperServerManager server, FabricClientManager client) {
        super(server, client);
    }

    @Override
    public TestResult run() {
        long start = System.currentTimeMillis();
        try {
            String output = runProbeCase("client_mod_command_entities_list", "entities_list");
            long duration = System.currentTimeMillis() - start;

            boolean passed = output.contains("\"entities_list\"");
            return new TestResult("EntitiesIntegrationTest", passed,
                    passed ? "Entities verified" : "Entities test failed: " + output.trim(),
                    duration);
        } catch (Exception e) {
            long duration = System.currentTimeMillis() - start;
            return new TestResult("EntitiesIntegrationTest", false,
                    "Exception: " + e.getMessage(), duration);
        }
    }
}
