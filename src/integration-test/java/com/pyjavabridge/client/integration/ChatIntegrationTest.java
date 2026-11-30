package com.pyjavabridge.client.integration;

public class ChatIntegrationTest extends IntegrationTest {

    public ChatIntegrationTest(PaperServerManager server, FabricClientManager client) {
        super(server, client);
    }

    @Override
    public TestResult run() {
        long start = System.currentTimeMillis();
        try {
            String output = runProbeCase("client_mod_command_raycast", "chat_cmd");
            long duration = System.currentTimeMillis() - start;

            boolean passed = output.contains("\"raycast\"");
            return new TestResult("ChatIntegrationTest", passed,
                    passed ? "Chat command verified" : "Chat test failed: " + output.trim(),
                    duration);
        } catch (Exception e) {
            long duration = System.currentTimeMillis() - start;
            return new TestResult("ChatIntegrationTest", false,
                    "Exception: " + e.getMessage(), duration);
        }
    }
}
