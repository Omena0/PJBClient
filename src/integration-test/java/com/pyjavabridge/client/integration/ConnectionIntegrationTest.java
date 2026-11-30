package com.pyjavabridge.client.integration;

public class ConnectionIntegrationTest extends IntegrationTest {

    public ConnectionIntegrationTest(PaperServerManager server, FabricClientManager client) {
        super(server, client);
    }

    @Override
    public TestResult run() {
        long start = System.currentTimeMillis();
        try {
            // Retry the first probe a few times - client may need a moment
            // after connection to register the client_mod channel
            String output = null;
            Exception lastException = null;
            for (int attempt = 0; attempt < 3; attempt++) {
                try {
                    output = runProbeCase("client_mod_available", "conn_avail");
                    break;
                } catch (Exception e) {
                    lastException = e;
                    Thread.sleep(2000);
                }
            }
            if (output == null) {
                throw lastException != null ? lastException : new Exception("All retries failed");
            }
            long duration = System.currentTimeMillis() - start;

            boolean passed = output.contains("\"available\":true");
            return new TestResult("ConnectionIntegrationTest", passed,
                    passed ? "Client mod available" : "Client mod not available: " + output.trim(),
                    duration);
        } catch (Exception e) {
            long duration = System.currentTimeMillis() - start;
            return new TestResult("ConnectionIntegrationTest", false,
                    "Exception: " + e.getMessage(), duration);
        }
    }
}
