package com.pyjavabridge.client.integration;

public class ScriptIntegrationTest extends IntegrationTest {

    public ScriptIntegrationTest(PaperServerManager server, FabricClientManager client) {
        super(server, client);
    }

    @Override
    public TestResult run() {
        long start = System.currentTimeMillis();
        try {
            String output = runProbeCase("client_mod_script_register_js", "script_js");
            long duration = System.currentTimeMillis() - start;

            boolean passed = output.contains("\"register_js\"");
            return new TestResult("ScriptIntegrationTest", passed,
                    passed ? "JS script registration verified" : "Script test failed: " + output.trim(),
                    duration);
        } catch (Exception e) {
            long duration = System.currentTimeMillis() - start;
            return new TestResult("ScriptIntegrationTest", false,
                    "Exception: " + e.getMessage(), duration);
        }
    }
}
