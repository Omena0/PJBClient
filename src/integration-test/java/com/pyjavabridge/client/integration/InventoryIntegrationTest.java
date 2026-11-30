package com.pyjavabridge.client.integration;

public class InventoryIntegrationTest extends IntegrationTest {

    public InventoryIntegrationTest(PaperServerManager server, FabricClientManager client) {
        super(server, client);
    }

    @Override
    public TestResult run() {
        long start = System.currentTimeMillis();
        try {
            String output = runProbeCase("client_mod_command_entities_query", "inventory_cmd");
            long duration = System.currentTimeMillis() - start;

            boolean passed = output.contains("\"entities_query\"");
            return new TestResult("InventoryIntegrationTest", passed,
                    passed ? "Inventory command verified" : "Inventory test failed: " + output.trim(),
                    duration);
        } catch (Exception e) {
            long duration = System.currentTimeMillis() - start;
            return new TestResult("InventoryIntegrationTest", false,
                    "Exception: " + e.getMessage(), duration);
        }
    }
}
