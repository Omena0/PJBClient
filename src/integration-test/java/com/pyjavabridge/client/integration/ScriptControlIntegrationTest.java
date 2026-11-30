package com.pyjavabridge.client.integration;

public class ScriptControlIntegrationTest extends IntegrationTest {

    public ScriptControlIntegrationTest(PaperServerManager server, FabricClientManager client) {
        super(server, client);
    }

    @Override
    public TestResult run() {
        long start = System.currentTimeMillis();
        try {
            String output = runProbeCase("client_mod_script_control", "script_control");
            long duration = System.currentTimeMillis() - start;

            boolean passed = output.contains("\"register\"") && output.contains("\"start\"")
                    && output.contains("\"stop\"");
            return new TestResult("ScriptControlIntegrationTest", passed,
                    passed ? "Script control verified" : "Script control test failed: " + output.trim(),
                    duration);
        } catch (Exception e) {
            long duration = System.currentTimeMillis() - start;
            return new TestResult("ScriptControlIntegrationTest", false,
                    "Exception: " + e.getMessage(), duration);
        }
    }
}
