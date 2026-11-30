package com.pyjavabridge.client.integration;

public class StorageIntegrationTest extends IntegrationTest {

    public StorageIntegrationTest(PaperServerManager server, FabricClientManager client) {
        super(server, client);
    }

    @Override
    public TestResult run() {
        long start = System.currentTimeMillis();
        try {
            String output = runProbeCase("client_mod_command_raycast", "storage_cmd");
            long duration = System.currentTimeMillis() - start;

            boolean passed = output.contains("\"raycast\"");
            return new TestResult("StorageIntegrationTest", passed,
                    passed ? "Storage command verified" : "Storage test failed: " + output.trim(),
                    duration);
        } catch (Exception e) {
            long duration = System.currentTimeMillis() - start;
            return new TestResult("StorageIntegrationTest", false,
                    "Exception: " + e.getMessage(), duration);
        }
    }
}
