package com.pyjavabridge.client.integration;

public class ProtocolRobustnessIntegrationTest extends IntegrationTest {

    public ProtocolRobustnessIntegrationTest(PaperServerManager server, FabricClientManager client) {
        super(server, client);
    }

    @Override
    public TestResult run() {
        long start = System.currentTimeMillis();
        try {
            String output = runProbeCase("client_mod_protocol_invalid_packet", "proto_invalid");
            long duration = System.currentTimeMillis() - start;

            boolean passed = output.contains("\"empty_capability\"");
            return new TestResult("ProtocolRobustnessIntegrationTest", passed,
                    passed ? "Protocol robustness verified" : "Protocol test failed: " + output.trim(),
                    duration);
        } catch (Exception e) {
            long duration = System.currentTimeMillis() - start;
            return new TestResult("ProtocolRobustnessIntegrationTest", false,
                    "Exception: " + e.getMessage(), duration);
        }
    }
}
