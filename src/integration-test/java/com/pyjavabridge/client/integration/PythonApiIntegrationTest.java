package com.pyjavabridge.client.integration;

import com.google.gson.Gson;
import com.google.gson.JsonObject;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * Server-side Python API functional tests.
 *
 * <p>Triggers {@code api_selftest.py} (loaded by the PyJavaBridge plugin in test
 * mode) which runs assertions against the real bridge + Paper server and writes
 * {@code test-results/python_api.json}. This test then requires every check to
 * pass and enforces a minimum number of behaviour-verified checks.</p>
 */
public class PythonApiIntegrationTest extends IntegrationTest {

    /** Minimum behaviour-verified checks required (guards against silent skips). */
    private static final int MIN_TOTAL = 50;
    private static final int MIN_BEHAVIOUR = 48;

    public PythonApiIntegrationTest(PaperServerManager server, FabricClientManager client) {
        super(server, client);
    }

    @Override
    public TestResult run() {
        long start = System.currentTimeMillis();
        try {
            File reqDir = requestDir();
            reqDir.mkdirs();
            File resFile = new File(resultDir(), "python_api.json");
            resFile.delete();

            // Fire the self-test trigger exactly once (a single event dispatch),
            // then poll for the report. Repeated triggers would run run_all()
            // concurrently and corrupt its shared results.
            Files.writeString(new File(reqDir, "python_selftest.request").toPath(),
                    "{}", StandardCharsets.UTF_8);

            long deadline = System.currentTimeMillis() + 60_000;
            while (System.currentTimeMillis() < deadline && !(resFile.exists() && resFile.length() > 0)) {
                Thread.sleep(200);
            }

            if (!resFile.exists() || resFile.length() == 0) {
                return new TestResult("PythonApiIntegrationTest", false,
                        "python_api.json not produced (selftest script not triggered)", System.currentTimeMillis() - start);
            }

            JsonObject root = new Gson().fromJson(
                    Files.readString(resFile.toPath(), StandardCharsets.UTF_8), JsonObject.class);
            int total = root.has("total") ? root.get("total").getAsInt() : 0;
            int passed = root.has("passed") ? root.get("passed").getAsInt() : 0;
            int behaviour = root.has("behaviour_verified") ? root.get("behaviour_verified").getAsInt() : -1;

            if (root.has("error")) {
                return new TestResult("PythonApiIntegrationTest", false,
                        "selftest crashed: " + root.get("error").getAsString().substring(0, 200),
                        System.currentTimeMillis() - start);
            }

            StringBuilder failDetail = new StringBuilder();
            if (root.has("results")) {
                for (var el : root.getAsJsonArray("results")) {
                    JsonObject r = el.getAsJsonObject();
                    if (!r.get("pass").getAsBoolean()) {
                        failDetail.append(" | ").append(r.get("operation").getAsString())
                                .append(": ").append(r.get("detail").getAsString());
                    }
                }
            }

            boolean ok = total >= MIN_TOTAL && passed == total && behaviour >= MIN_BEHAVIOUR;
            String msg = String.format("%d/%d Python API checks passed (%d behaviour-verified)%s",
                    passed, total, behaviour, failDetail.length() > 0 ? failDetail.toString() : "");
            return new TestResult("PythonApiIntegrationTest", ok, msg, System.currentTimeMillis() - start);
        } catch (Exception e) {
            return new TestResult("PythonApiIntegrationTest", false,
                    "Exception: " + e.getMessage(), System.currentTimeMillis() - start);
        }
    }
}
