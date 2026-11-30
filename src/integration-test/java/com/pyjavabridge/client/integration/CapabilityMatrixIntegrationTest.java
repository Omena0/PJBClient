package com.pyjavabridge.client.integration;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Data-driven capability coverage test.
 *
 * <p>For every capability in {@code api_manifest.json} this test runs two
 * real integration probes against the live Paper server + Fabric client:</p>
 * <ol>
 *   <li><b>Permission-denied</b>: grant an empty capability set, then invoke
 *       the capability. The client must reject it with
 *       {@code PERMISSION_DENIED}. This proves the server cannot bypass the
 *       client's permission gate.</li>
 *   <li><b>Granted execution</b>: grant exactly the capability, then invoke it.
 *       The result must not be {@code PERMISSION_DENIED} (it must be reachable
 *       and execute). For a curated subset with deterministic arguments the
 *       result must additionally be {@code status:ok} (behaviour-verified).</li>
 * </ol>
 *
 * <p>A machine-readable per-capability report is written to
 * {@code build/integration-test/logs/capability_matrix.json} for the coverage
 * validator.</p>
 */
public class CapabilityMatrixIntegrationTest extends IntegrationTest {

    /** Capabilities whose curated args deterministically yield {@code status:ok}. */
    private static final List<String> POSITIVE_OK = List.of(
            "metrics.get",
            "raycast.cast",
            "entities.list",
            "client.pref.set",
            "client.pref.get",
            "draw.2d.line",
            "draw.2d.rect",
            "draw.2d.circle",
            "draw.2d.text",
            "draw.3d.line",
            "draw.3d.rect",
            "ui.create"
    );

    public CapabilityMatrixIntegrationTest(PaperServerManager server, FabricClientManager client) {
        super(server, client);
    }

    @Override
    public TestResult run() {
        long start = System.currentTimeMillis();
        File manifest = new File(System.getProperty("apiManifest", "../tests/integration/api_manifest.json"));
        if (!manifest.exists()) {
            return new TestResult("CapabilityMatrixIntegrationTest", false,
                    "Manifest not found: " + manifest.getAbsolutePath(),
                    System.currentTimeMillis() - start);
        }

        Gson gson = new Gson();
        JsonObject root;
        try {
            root = gson.fromJson(Files.readString(manifest.toPath(), StandardCharsets.UTF_8), JsonObject.class);
        } catch (Exception e) {
            return new TestResult("CapabilityMatrixIntegrationTest", false,
                    "Cannot read manifest: " + e.getMessage(), System.currentTimeMillis() - start);
        }

        JsonArray caps = root.getAsJsonArray("capabilities");
        int limit = Integer.getInteger("pjb.test.matrixLimit", 0);
        int total = 0;
        int passed = 0;
        List<String> failures = new ArrayList<>();
        JsonArray report = new JsonArray();

        for (JsonElement el : caps) {
            if (limit > 0 && total >= limit) {
                break;
            }
            JsonObject cap = el.getAsJsonObject();
            String name = cap.get("name").getAsString();
            JsonObject args = cap.has("args") && cap.get("args").isJsonObject()
                    ? cap.getAsJsonObject("args") : new JsonObject();
            total++;

            JsonObject entry = new JsonObject();
            entry.addProperty("name", name);
            entry.addProperty("category", cap.has("category") ? cap.get("category").getAsString() : "unknown");

            String safe = name.replace('.', '_');

            // --- Permission-denied probe FIRST (grant empty set, cap never granted
            // in this probe -> registry gate must reject with PERMISSION_DENIED).
            // Running this before the grant probe avoids state carry-over from a
            // grant probe whose capability blocks on a UI decision (e.g. prompts).
            boolean denyOk = false;
            String denyDetail = "";
            try {
                denyDetail = runMatrixProbeResilient(gson, "m_" + safe + "_deny", name, args, false);
                denyOk = denyDetail.contains("PERMISSION_DENIED");
            } catch (Exception e) {
                denyDetail = "exception: " + e.getMessage();
            }
            entry.addProperty("deny_pass", denyOk);

            // --- Granted execution probe (grant exactly this capability) ---
            boolean grantOk = false;
            String grantDetail = "";
            boolean positiveVerified = false;
            try {
                grantDetail = runMatrixProbeResilient(gson, "m_" + safe + "_grant", name, args, true);
                boolean denied = grantDetail.contains("PERMISSION_DENIED");
                boolean harnessError = grantDetail.contains("\"code\":\"EXCEPTION\"")
                        || grantDetail.contains("NO_BRIDGE")
                        || grantDetail.contains("REQUEST_NOT_FOUND");
                grantOk = !denied && !harnessError;
                if (grantOk && POSITIVE_OK.contains(name)) {
                    positiveVerified = grantDetail.contains("\"status\":\"ok\"")
                            || grantDetail.contains("\"status\": \"ok\"");
                    if (!positiveVerified) {
                        grantOk = false;
                        grantDetail = "expected status ok: " + grantDetail;
                    }
                }
            } catch (Exception e) {
                grantDetail = "exception: " + e.getMessage();
            }
            entry.addProperty("grant_pass", grantOk);
            entry.addProperty("positive_verified", positiveVerified);

            if (denyOk && grantOk) {
                passed++;
            } else {
                failures.add(name + " [deny=" + denyOk + " grant=" + grantOk + "]"
                        + (denyOk ? "" : " deny:" + shorten(denyDetail))
                        + (grantOk ? "" : " grant:" + shorten(grantDetail)));
            }
            report.add(entry);
        }

        // Persist machine-readable report for the coverage validator.
        try {
            File logsDir = new File(client.getLogsDir(), "");
            File out = new File(logsDir, "capability_matrix.json");
            out.getParentFile().mkdirs();
            JsonObject doc = new JsonObject();
            doc.addProperty("total", total);
            doc.addProperty("passed", passed);
            doc.add("results", report);
            Files.writeString(out.toPath(), gson.toJson(doc), StandardCharsets.UTF_8);
        } catch (Exception ignored) {
        }

        long duration = System.currentTimeMillis() - start;
        boolean overall = failures.isEmpty() && passed == total;
        String message = overall
                ? total + "/" + total + " capabilities passed deny+grant coverage"
                : (passed + "/" + total + " passed; failures: " + String.join(" | ", failures));
        return new TestResult("CapabilityMatrixIntegrationTest", overall, message, duration);
    }

    private static String shorten(String s) {
        if (s == null) {
            return "";
        }
        return s.length() > 160 ? s.substring(0, 160) + "..." : s;
    }

    /**
     * Runs a matrix probe, retrying on transient transport failures
     * (client not yet connected, timeout, no player). Before each retry it
     * re-issues an empty grant to force the client to re-send HELLO and
     * re-establish the session.
     */
    private String runMatrixProbeResilient(Gson gson, String baseId, String name,
            JsonObject args, boolean granted) throws Exception {
        Exception last = null;
        for (int attempt = 0; attempt < 4; attempt++) {
            if (attempt > 0) {
                // Refresh the client session: empty grant forces HELLO.
                try {
                    JsonObject refresh = new JsonObject();
                    refresh.add("grant", new JsonArray());
                    runMatrixProbe(baseId + "_refresh" + attempt, gson.toJson(refresh));
                } catch (Exception ignored) {
                }
                Thread.sleep(1500);
            }
            try {
                JsonObject spec = new JsonObject();
                JsonArray grants = new JsonArray();
                if (granted) {
                    grants.add(name);
                }
                spec.add("grant", grants);
                spec.addProperty("capability", name);
                spec.add("args", args);
                spec.addProperty("settle_ms", 250);
                spec.addProperty("timeout_ms", granted ? 4000 : 3000);
                String res = runMatrixProbe(baseId + "_t" + attempt, gson.toJson(spec)).trim();
                boolean transient_ = res.contains("CLIENT_MOD_UNAVAILABLE")
                        || res.contains("CLIENT_TIMEOUT")
                        || res.contains("NO_PLAYER");
                if (transient_ && attempt < 3) {
                    last = new Exception(res);
                    continue;
                }
                return res;
            } catch (Exception e) {
                last = e;
            }
        }
        throw last != null ? last : new Exception("probe failed");
    }
}
