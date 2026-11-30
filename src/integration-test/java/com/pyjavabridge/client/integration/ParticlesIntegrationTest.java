package com.pyjavabridge.client.integration;

public class ParticlesIntegrationTest extends IntegrationTest {

    public ParticlesIntegrationTest(PaperServerManager server, FabricClientManager client) {
        super(server, client);
    }

    @Override
    public TestResult run() {
        long start = System.currentTimeMillis();
        try {
            String output = runProbeCase("client_mod_command_particles", "particles_cmd");
            long duration = System.currentTimeMillis() - start;

            boolean passed = output.contains("\"particles\"");
            return new TestResult("ParticlesIntegrationTest", passed,
                    passed ? "Particles verified" : "Particles test failed: " + output.trim(),
                    duration);
        } catch (Exception e) {
            long duration = System.currentTimeMillis() - start;
            return new TestResult("ParticlesIntegrationTest", false,
                    "Exception: " + e.getMessage(), duration);
        }
    }
}
