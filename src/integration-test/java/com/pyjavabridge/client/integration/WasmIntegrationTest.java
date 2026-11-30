package com.pyjavabridge.client.integration;

public class WasmIntegrationTest extends IntegrationTest {

    public WasmIntegrationTest(PaperServerManager server, FabricClientManager client) {
        super(server, client);
    }

    @Override
    public TestResult run() {
        long start = System.currentTimeMillis();
        try {
            String output = runProbeCase("client_mod_script_register_wasm", "wasm_mod");
            long duration = System.currentTimeMillis() - start;

            boolean passed = output.contains("\"register_wasm\"");
            return new TestResult("WasmIntegrationTest", passed,
                    passed ? "WASM registration verified" : "WASM test failed: " + output.trim(),
                    duration);
        } catch (Exception e) {
            long duration = System.currentTimeMillis() - start;
            return new TestResult("WasmIntegrationTest", false,
                    "Exception: " + e.getMessage(), duration);
        }
    }
}
