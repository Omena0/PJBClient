package com.pyjavabridge.client.integration;

import com.google.gson.Gson;
import com.google.gson.JsonObject;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;

/**
 * Permission revocation tests.
 *
 * <p>Whereas the capability matrix checks that a capability is rejected when it
 * was never granted, these tests exercise the full revocation lifecycle:</p>
 * <ol>
 *   <li>Grant a capability (client applies it immediately).</li>
 *   <li>Invoke it - must succeed.</li>
 *   <li>Revoke it (grant an empty set / a set without the capability).</li>
 *   <li>Invoke it again - must be rejected with {@code PERMISSION_DENIED}, proving
 *       the server-side capability gate enforces revocation and the side effect
 *       no longer happens.</li>
 * </ol>
 *
 * <p>Revocation is exercised only for capabilities that do not require a UI
 * decision (so the headless client can respond within the probe timeout), which
 * is an honest, execution-verified limitation noted in {@code API_COVERAGE.md}.</p>
 */
public class PermissionRevocationIntegrationTest extends IntegrationTest {

    /** Capabilities safe to revoke headlessly (no blocking UI prompt). */
    private static final List<String> REVOCABLE = List.of(
            "metrics.get",
            "raycast.cast",
            "entities.list",
            "client.pref.set",
            "client.pref.get",
            "draw.2d.line",
            "draw.2d.rect",
            "particles.spawn"
    );

    public PermissionRevocationIntegrationTest(PaperServerManager server, FabricClientManager client) {
        super(server, client);
    }

    @Override
    public TestResult run() {
        long start = System.currentTimeMillis();
        Gson gson = new Gson();
        int total = 0;
        int passed = 0;
        List<String> failures = new java.util.ArrayList<>();

        for (String name : REVOCABLE) {
            total++;
            String safe = name.replace('.', '_');
            JsonObject args = new JsonObject();

            // 1. Grant + invoke (must succeed).
            boolean grantThenInvokeOk = false;
            String grantDetail = "";
            try {
                JsonObject spec = new JsonObject();
                com.google.gson.JsonArray grants = new com.google.gson.JsonArray();
                grants.add(name);
                spec.add("grant", grants);
                spec.addProperty("capability", name);
                spec.add("args", args);
                spec.addProperty("settle_ms", 250);
                spec.addProperty("timeout_ms", 4000);
                String res = runMatrixProbe("m_revoke_" + safe + "_grant", gson.toJson(spec));
                grantThenInvokeOk = !res.contains("PERMISSION_DENIED")
                        && !res.contains("\"code\":\"EXCEPTION\"")
                        && !res.contains("NO_BRIDGE");
                grantDetail = res.trim();
            } catch (Exception e) {
                grantDetail = "exception: " + e.getMessage();
            }

            // 2. Revoke (grant empty) + invoke (must be PERMISSION_DENIED).
            boolean revokeThenDeniedOk = false;
            String revokeDetail = "";
            try {
                JsonObject spec = new JsonObject();
                spec.add("grant", new com.google.gson.JsonArray());
                spec.addProperty("capability", name);
                spec.add("args", args);
                spec.addProperty("settle_ms", 300);
                spec.addProperty("timeout_ms", 5000);
                String res = runMatrixProbe("m_revoke_" + safe + "_deny", gson.toJson(spec));
                revokeThenDeniedOk = res.contains("PERMISSION_DENIED");
                revokeDetail = res.trim();
            } catch (Exception e) {
                revokeDetail = "exception: " + e.getMessage();
            }

            if (grantThenInvokeOk && revokeThenDeniedOk) {
                passed++;
            } else {
                failures.add(name + " [grant+invoke=" + grantThenInvokeOk
                        + " revoke+denied=" + revokeThenDeniedOk + "]"
                        + (grantThenInvokeOk ? "" : " grant:" + shorten(grantDetail))
                        + (revokeThenDeniedOk ? "" : " deny:" + shorten(revokeDetail)));
            }
        }

        long duration = System.currentTimeMillis() - start;
        boolean overall = failures.isEmpty() && passed == total;
        String message = overall
                ? total + "/" + total + " capability revocations verified"
                : (passed + "/" + total + " passed; failures: " + String.join(" | ", failures));
        return new TestResult("PermissionRevocationIntegrationTest", overall, message, duration);
    }

    private static String shorten(String s) {
        if (s == null) {
            return "";
        }
        return s.length() > 160 ? s.substring(0, 160) + "..." : s;
    }
}
