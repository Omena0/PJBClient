package com.pyjavabridge.client.integration;

public class AudioIntegrationTest extends IntegrationTest {

    public AudioIntegrationTest(PaperServerManager server, FabricClientManager client) {
        super(server, client);
    }

    @Override
    public TestResult run() {
        long start = System.currentTimeMillis();
        try {
            String output = runProbeCase("client_mod_audio_stream", "audio_stream");
            long duration = System.currentTimeMillis() - start;

            boolean passed = output.contains("\"audio_stream\"");
            return new TestResult("AudioIntegrationTest", passed,
                    passed ? "Audio stream verified" : "Audio test failed: " + output.trim(),
                    duration);
        } catch (Exception e) {
            long duration = System.currentTimeMillis() - start;
            return new TestResult("AudioIntegrationTest", false,
                    "Exception: " + e.getMessage(), duration);
        }
    }
}
