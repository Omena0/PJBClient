package capabilities;

import com.pyjavabridge.client.capabilities.CommandContext;
import com.pyjavabridge.client.runtime.ClientRuntime;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

public final class ui {
    private ui() {}

    public static Object create(CommandContext context, Map<String, Object> args) {
        ClientRuntime runtime = context.runtime();

        String title = args.getOrDefault("title", "") == null ? "" : String.valueOf(args.getOrDefault("title", ""));
        double width = asDouble(args.getOrDefault("width", 0.5));
        double height = asDouble(args.getOrDefault("height", 0.5));
        boolean modal = asBoolean(args.getOrDefault("modal", false));

        String menuHandle = runtime.createMenu(title, width, height, modal);

        Map<String, String> created = new LinkedHashMap<>();

        Object compsObj = args.get("components");
        if (compsObj instanceof List<?> comps) {
            for (Object o : comps) {
                if (!(o instanceof Map<?, ?> cm)) continue;
                Map<String, Object> comp = new LinkedHashMap<>();
                for (Map.Entry<?, ?> entry : cm.entrySet()) {
                    comp.put(String.valueOf(entry.getKey()), entry.getValue());
                }
                String type = String.valueOf(comp.getOrDefault("type", "")).toLowerCase();
                double x = asDouble(comp.getOrDefault("x", 0.0));
                double y = asDouble(comp.getOrDefault("y", 0.0));
                double w = asDouble(comp.getOrDefault("w", 0.0));
                double h = asDouble(comp.getOrDefault("h", 0.0));
                String compId = comp.getOrDefault("id", "").toString();
                String ch = null;

                switch (type) {
                    case "button":
                        ch = runtime.addButtonInternal(
                                menuHandle,
                                String.valueOf(comp.getOrDefault("text", "")),
                                x,
                                y,
                                w,
                                h
                        );
                        break;
                    case "label":
                        ch = runtime.addLabelInternal(
                                menuHandle,
                                String.valueOf(comp.getOrDefault("text", "")),
                                x,
                                y,
                                w,
                                h
                        );
                        break;
                    case "checkbox":
                        ch = runtime.addCheckboxInternal(
                                menuHandle,
                                asBoolean(comp.getOrDefault("checked", false)),
                                x,
                                y,
                                w,
                                h
                        );
                        break;
                    case "slider":
                        ch = runtime.addSliderInternal(
                                menuHandle,
                                asDouble(comp.getOrDefault("min", 0.0)),
                                asDouble(comp.getOrDefault("max", 1.0)),
                                asDouble(comp.getOrDefault("value", 0.0)),
                                asBoolean(comp.getOrDefault("vertical", false)),
                                x,
                                y,
                                w,
                                h
                        );
                        break;
                    case "textbox":
                        ch = runtime.addTextBoxInternal(
                                menuHandle,
                                String.valueOf(comp.getOrDefault("text", "")),
                                x,
                                y,
                                w,
                                h
                        );
                        break;
                    case "progress":
                        ch = runtime.addProgressInternal(
                                menuHandle,
                                asDouble(comp.getOrDefault("progress", 0.0)),
                                x,
                                y,
                                w,
                                h
                        );
                        break;
                    case "dropdown":
                        ch = runtime.addDropdownInternal(
                                menuHandle,
                                asListOrNull(comp.get("items")),
                                asNonNegativeIndex(comp.getOrDefault("selectedIndex", 0)),
                                x,
                                y,
                                w,
                                h
                        );
                        break;
                    case "listbox":
                        ch = runtime.addListBoxInternal(
                                menuHandle,
                                asListOrNull(comp.get("items")),
                                asNonNegativeIndex(comp.getOrDefault("selectedIndex", 0)),
                                x,
                                y,
                                w,
                                h
                        );
                        break;
                    case "image":
                        ch = runtime.addImageInternal(menuHandle, comp.get("texture"), x, y, w, h);
                        break;
                    case "iconbutton":
                        ch = runtime.addIconButtonInternal(
                                menuHandle,
                                comp.get("texture"),
                                String.valueOf(comp.getOrDefault("text", "")),
                                x,
                                y,
                                w,
                                h
                        );
                        break;
                    case "toggle":
                        ch = runtime.addToggleInternal(
                                menuHandle,
                                asBoolean(comp.getOrDefault("on", false)),
                                x,
                                y,
                                w,
                                h
                        );
                        break;
                    case "spinner":
                        ch = runtime.addSpinnerInternal(
                                menuHandle,
                                asDouble(comp.getOrDefault("min", 0.0)),
                                asDouble(comp.getOrDefault("max", 1.0)),
                                asDouble(comp.getOrDefault("step", 1.0)),
                                asDouble(comp.getOrDefault("value", 0.0)),
                                x,
                                y,
                                w,
                                h
                        );
                        break;
                    case "colorpicker":
                        ch = runtime.addColorPickerInternal(
                                menuHandle,
                                (int) asDouble(comp.getOrDefault("color", 0xFFFFFFFF)),
                                x,
                                y,
                                w,
                                h
                        );
                        break;
                    case "canvas":
                        ch = runtime.addCanvasInternal(menuHandle, x, y, w, h);
                        break;
                    case "tabs":
                        ch = runtime.addTabsInternal(
                                menuHandle,
                                asListOrNull(comp.get("tabs")),
                                asNonNegativeIndex(comp.getOrDefault("activeIndex", 0)),
                                x,
                                y,
                                w,
                                h
                        );
                        break;
                    case "panel":
                        ch = runtime.addPanelInternal(menuHandle, x, y, w, h);
                        break;
                    default:
                        // unknown type — skip
                }

                if (ch != null) {
                    created.put(compId == null || compId.isBlank() ? ch : compId, ch);
                }
            }
        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("handle", menuHandle);
        out.put("components", created);
        return ClientRuntime.ok(out);
    }

    public static Object open(CommandContext context, Map<String, Object> args) {
        String handle = String.valueOf(args.getOrDefault("handle", ""));
        double x = asDouble(args.getOrDefault("x", 0.0));
        double y = asDouble(args.getOrDefault("y", 0.0));
        boolean freeMouse = asBoolean(args.getOrDefault("free_mouse", false));
        context.runtime().openMenu(handle, x, y, freeMouse);
        return ClientRuntime.ok(Map.of("handle", handle));
    }

    public static Object close(CommandContext context, Map<String, Object> args) {
        String handle = String.valueOf(args.getOrDefault("handle", ""));
        boolean recapture = asBoolean(args.getOrDefault("recapture_mouse", true));
        context.runtime().closeMenu(handle, recapture);
        return ClientRuntime.ok(Map.of("handle", handle));
    }

    public static Object destroy(CommandContext context, Map<String, Object> args) {
        String handle = String.valueOf(args.getOrDefault("handle", ""));
        context.runtime().menus().remove(handle);
        return ClientRuntime.ok(Map.of("handle", handle));
    }

    public static Object prompt_confirm(CommandContext context, Map<String, Object> args) {
        String message = String.valueOf(args.getOrDefault("message", ""));
        boolean rememberDefault = args.getOrDefault("remember_option", Boolean.FALSE) instanceof Boolean b && b;
        int timeoutMs = args.get("timeout_ms") instanceof Number n ? ((Number) n).intValue() : 30_000;
        // Clamp the wait so a headless client never stalls the network thread
        // longer than a bounded window waiting for a UI decision that will
        // never come.
        timeoutMs = Math.min(timeoutMs, 30_000);

        if (com.pyjavabridge.client.PjbClientMod.TEST_MODE) {
            // Test mode: answer immediately without a UI prompt (no blocking).
            return ClientRuntime.ok(Map.of("accepted", true, "remember", false, "timed_out", false));
        }

        int reqId = ThreadLocalRandom.current().nextInt(1, Integer.MAX_VALUE);
        CountDownLatch latch = new CountDownLatch(1);
        AtomicBoolean accepted = new AtomicBoolean(false);
        AtomicBoolean remember = new AtomicBoolean(false);

        context.runtime().showPermissionPrompt(reqId, List.of(), message == null ? "" : message, rememberDefault, (allow, rem) -> {
            accepted.set(allow);
            remember.set(rem);
            latch.countDown();
        });

        boolean ok = false;
        try {
            ok = latch.await(Math.max(0, timeoutMs), TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }

        if (!ok) {
            // cleanup: remove the pending prompt and call its callback with deny
            try {
                context.runtime().consumePermissionPromptForDecision(reqId, false, false);
            } catch (Throwable ignored) {}
        }

        return ClientRuntime.ok(Map.of("accepted", accepted.get(), "remember", remember.get(), "timed_out", !ok));
    }

    private static double asDouble(Object v) {
        if (v instanceof Number n) return n.doubleValue();
        try { return Double.parseDouble(String.valueOf(v)); } catch (Exception ignored) { return 0.0; }
    }

    private static List<?> asListOrNull(Object value) {
        return value instanceof List<?> list ? list : null;
    }

    private static int asNonNegativeIndex(Object value) {
        return (int) Math.max(0, asDouble(value));
    }

    private static boolean asBoolean(Object v) {
        if (v instanceof Boolean b) return b;
        if (v == null) return false;
        return "true".equalsIgnoreCase(String.valueOf(v));
    }
}
