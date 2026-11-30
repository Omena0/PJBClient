package com.pyjavabridge.client.integration;

public class RequestDataIntegrationTest extends IntegrationTest {

    public RequestDataIntegrationTest(PaperServerManager server, FabricClientManager client) {
        super(server, client);
    }

    @Override
    public TestResult run() {
        long start = System.currentTimeMillis();
        try {
            String output = runProbeCase("client_mod_custom_data_request_key", "request_key");
            long duration = System.currentTimeMillis() - start;

            boolean passed = output.contains("\"request_key_data\"");
            return new TestResult("RequestDataIntegrationTest", passed,
                    passed ? "Request data verified" : "Request data test failed: " + output.trim(),
                    duration);
        } catch (Exception e) {
            long duration = System.currentTimeMillis() - start;
            return new TestResult("RequestDataIntegrationTest", false,
                    "Exception: " + e.getMessage(), duration);
        }
    }
}
