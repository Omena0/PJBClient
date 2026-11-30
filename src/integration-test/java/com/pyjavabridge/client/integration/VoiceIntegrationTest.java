package com.pyjavabridge.client.integration;

public class VoiceIntegrationTest extends IntegrationTest {

    public VoiceIntegrationTest(PaperServerManager server, FabricClientManager client) {
        super(server, client);
    }

    @Override
    public TestResult run() {
        long start = System.currentTimeMillis();
        try {
            String output = runProbeCase("client_mod_voice_subscribe", "voice_subscribe");
            long duration = System.currentTimeMillis() - start;

            boolean passed = output.contains("\"voice\"");
            return new TestResult("VoiceIntegrationTest", passed,
                    passed ? "Voice verified" : "Voice test failed: " + output.trim(),
                    duration);
        } catch (Exception e) {
            long duration = System.currentTimeMillis() - start;
            return new TestResult("VoiceIntegrationTest", false,
                    "Exception: " + e.getMessage(), duration);
        }
    }
}
