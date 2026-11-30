package com.pyjavabridge.client.integration;

public class MicrophoneIntegrationTest extends IntegrationTest {

    public MicrophoneIntegrationTest(PaperServerManager server, FabricClientManager client) {
        super(server, client);
    }

    @Override
    public TestResult run() {
        long start = System.currentTimeMillis();
        try {
            String output = runProbeCase("client_mod_voice_subscribe", "voice_sub");
            long duration = System.currentTimeMillis() - start;

            boolean passed = output.contains("\"voice\"");
            return new TestResult("MicrophoneIntegrationTest", passed,
                    passed ? "Voice verified" : "Voice test failed: " + output.trim(),
                    duration);
        } catch (Exception e) {
            long duration = System.currentTimeMillis() - start;
            return new TestResult("MicrophoneIntegrationTest", false,
                    "Exception: " + e.getMessage(), duration);
        }
    }
}
