package com.pyjavabridge.client.integration;

public class CommandsIntegrationTest extends IntegrationTest {

    public CommandsIntegrationTest(PaperServerManager server, FabricClientManager client) {
        super(server, client);
    }

    @Override
    public TestResult run() {
        long start = System.currentTimeMillis();
        try {
            String output = runProbeCase("client_mod_command_raycast", "commands_cmd");
            long duration = System.currentTimeMillis() - start;

            boolean passed = output.contains("\"raycast\"");
            return new TestResult("CommandsIntegrationTest", passed,
                    passed ? "Commands verified" : "Commands test failed: " + output.trim(),
                    duration);
        } catch (Exception e) {
            long duration = System.currentTimeMillis() - start;
            return new TestResult("CommandsIntegrationTest", false,
                    "Exception: " + e.getMessage(), duration);
        }
    }
}
