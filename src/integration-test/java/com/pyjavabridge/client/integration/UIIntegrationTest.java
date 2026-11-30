package com.pyjavabridge.client.integration;

public class UIIntegrationTest extends IntegrationTest {

    public UIIntegrationTest(PaperServerManager server, FabricClientManager client) {
        super(server, client);
    }

    @Override
    public TestResult run() {
        long start = System.currentTimeMillis();
        try {
            String output = runProbeCase("client_mod_ui_prompt_confirm", "ui_prompt");
            long duration = System.currentTimeMillis() - start;

            boolean passed = output.contains("\"prompt\"");
            return new TestResult("UIIntegrationTest", passed,
                    passed ? "UI prompt verified" : "UI test failed: " + output.trim(),
                    duration);
        } catch (Exception e) {
            long duration = System.currentTimeMillis() - start;
            return new TestResult("UIIntegrationTest", false,
                    "Exception: " + e.getMessage(), duration);
        }
    }
}
