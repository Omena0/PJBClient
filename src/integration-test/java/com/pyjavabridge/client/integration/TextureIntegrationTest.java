package com.pyjavabridge.client.integration;

public class TextureIntegrationTest extends IntegrationTest {

    public TextureIntegrationTest(PaperServerManager server, FabricClientManager client) {
        super(server, client);
    }

    @Override
    public TestResult run() {
        long start = System.currentTimeMillis();
        try {
            String output = runProbeCase("client_mod_command_entities_list", "texture_cmd");
            long duration = System.currentTimeMillis() - start;

            boolean passed = output.contains("\"entities_list\"");
            return new TestResult("TextureIntegrationTest", passed,
                    passed ? "Texture command verified" : "Texture test failed: " + output.trim(),
                    duration);
        } catch (Exception e) {
            long duration = System.currentTimeMillis() - start;
            return new TestResult("TextureIntegrationTest", false,
                    "Exception: " + e.getMessage(), duration);
        }
    }
}
