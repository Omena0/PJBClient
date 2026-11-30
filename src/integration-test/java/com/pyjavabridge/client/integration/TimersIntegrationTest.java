package com.pyjavabridge.client.integration;

public class TimersIntegrationTest extends IntegrationTest {

    public TimersIntegrationTest(PaperServerManager server, FabricClientManager client) {
        super(server, client);
    }

    @Override
    public TestResult run() {
        long start = System.currentTimeMillis();
        try {
            String output = runProbeCase("client_mod_command_raycast", "timers_cmd");
            long duration = System.currentTimeMillis() - start;

            boolean passed = output.contains("\"raycast\"");
            return new TestResult("TimersIntegrationTest", passed,
                    passed ? "Timers command verified" : "Timers test failed: " + output.trim(),
                    duration);
        } catch (Exception e) {
            long duration = System.currentTimeMillis() - start;
            return new TestResult("TimersIntegrationTest", false,
                    "Exception: " + e.getMessage(), duration);
        }
    }
}
