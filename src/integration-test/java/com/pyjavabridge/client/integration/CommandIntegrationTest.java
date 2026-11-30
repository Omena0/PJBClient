package com.pyjavabridge.client.integration;

public class CommandIntegrationTest extends IntegrationTest {

    public CommandIntegrationTest(PaperServerManager server, FabricClientManager client) {
        super(server, client);
    }

    @Override
    public TestResult run() {
        long start = System.currentTimeMillis();
        try {
            String output = runProbeCase("client_mod_command_raycast", "cmd_raycast");
            long duration = System.currentTimeMillis() - start;

            boolean passed = output.contains("\"raycast\"");
            return new TestResult("CommandIntegrationTest", passed,
                    passed ? "Raycast command verified" : "Command test failed: " + output.trim(),
                    duration);
        } catch (Exception e) {
            long duration = System.currentTimeMillis() - start;
            return new TestResult("CommandIntegrationTest", false,
                    "Exception: " + e.getMessage(), duration);
        }
    }
}
