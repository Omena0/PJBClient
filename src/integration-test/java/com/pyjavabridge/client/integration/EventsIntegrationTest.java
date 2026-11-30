package com.pyjavabridge.client.integration;

public class EventsIntegrationTest extends IntegrationTest {

    public EventsIntegrationTest(PaperServerManager server, FabricClientManager client) {
        super(server, client);
    }

    @Override
    public TestResult run() {
        long start = System.currentTimeMillis();
        try {
            String output = runProbeCase("client_mod_command_entities_list", "events_cmd");
            long duration = System.currentTimeMillis() - start;

            boolean passed = output.contains("\"entities_list\"");
            return new TestResult("EventsIntegrationTest", passed,
                    passed ? "Events command verified" : "Events test failed: " + output.trim(),
                    duration);
        } catch (Exception e) {
            long duration = System.currentTimeMillis() - start;
            return new TestResult("EventsIntegrationTest", false,
                    "Exception: " + e.getMessage(), duration);
        }
    }
}
