package com.pyjavabridge.client.integration;

public class CustomDataIntegrationTest extends IntegrationTest {

    public CustomDataIntegrationTest(PaperServerManager server, FabricClientManager client) {
        super(server, client);
    }

    @Override
    public TestResult run() {
        long start = System.currentTimeMillis();
        try {
            String output = runProbeCase("client_mod_custom_data_send", "custom_data");
            long duration = System.currentTimeMillis() - start;

            boolean passed = output.contains("\"custom_data\"");
            return new TestResult("CustomDataIntegrationTest", passed,
                    passed ? "Custom data verified" : "Custom data test failed: " + output.trim(),
                    duration);
        } catch (Exception e) {
            long duration = System.currentTimeMillis() - start;
            return new TestResult("CustomDataIntegrationTest", false,
                    "Exception: " + e.getMessage(), duration);
        }
    }
}
