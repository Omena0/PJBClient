package com.pyjavabridge.client.integration;

public class NetworkIntegrationTest extends IntegrationTest {

    public NetworkIntegrationTest(PaperServerManager server, FabricClientManager client) {
        super(server, client);
    }

    @Override
    public TestResult run() {
        long start = System.currentTimeMillis();
        try {
            String output = runProbeCase("client_mod_custom_data_send", "network_data");
            long duration = System.currentTimeMillis() - start;

            boolean passed = output.contains("\"custom_data\"");
            return new TestResult("NetworkIntegrationTest", passed,
                    passed ? "Network custom data verified" : "Network test failed: " + output.trim(),
                    duration);
        } catch (Exception e) {
            long duration = System.currentTimeMillis() - start;
            return new TestResult("NetworkIntegrationTest", false,
                    "Exception: " + e.getMessage(), duration);
        }
    }
}
