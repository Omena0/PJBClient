package com.pyjavabridge.client.integration;

public class KeybindsIntegrationTest extends IntegrationTest {

    public KeybindsIntegrationTest(PaperServerManager server, FabricClientManager client) {
        super(server, client);
    }

    @Override
    public TestResult run() {
        long start = System.currentTimeMillis();
        try {
            String output = runProbeCase("client_mod_command_raycast", "keybind_cmd");
            long duration = System.currentTimeMillis() - start;

            boolean passed = output.contains("\"raycast\"");
            return new TestResult("KeybindsIntegrationTest", passed,
                    passed ? "Keybinds verified" : "Keybinds test failed: " + output.trim(),
                    duration);
        } catch (Exception e) {
            long duration = System.currentTimeMillis() - start;
            return new TestResult("KeybindsIntegrationTest", false,
                    "Exception: " + e.getMessage(), duration);
        }
    }
}
