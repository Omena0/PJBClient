package com.pyjavabridge.client.capabilities;

import capabilities.draw_2d;
import capabilities.draw2d_modules.components;
import com.pyjavabridge.client.runtime.ClientRuntime;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class Draw2DFunctionalTest {
    private static final int RED = 0xFFFF0000;
    private static final int BLUE = 0xFF0000FF;

    @Test
    void primitivesStoreExactGeometryAndColorThenRemove() {
        ClientRuntime runtime = new ClientRuntime();
        CommandContext context = granted(runtime, "draw.2d.line", "draw.2d.rect", "draw.2d.circle", "draw.2d.remove");
        CapabilityRegistry registry = new CapabilityRegistry();
        registry.register("draw.2d.line", draw_2d::line);
        registry.register("draw.2d.rect", draw_2d::rect);
        registry.register("draw.2d.circle", draw_2d::circle);
        registry.register("draw.2d.remove", components::remove);

        var lineResult = registry.invoke("draw.2d.line", context, Map.of(
                "handle", "line-test", "x", 0.1, "y", 0.2, "x2", 0.8, "y2", 0.9,
                "width", 3.0, "color", RED));
        assertEquals("ok", lineResult.get("status"));
        assertEquals(new ClientRuntime.Line2D(0.1, 0.2, 0.8, 0.9, 3.0, RED), runtime.draw2dLines().get("line-test"));

        registry.invoke("draw.2d.rect", context, Map.of(
                "handle", "rect-test", "x", 0.15, "y", 0.25, "x2", 0.65, "y2", 0.75,
                "width", 2.0, "corner_radius", 0.05, "color", BLUE));
        assertEquals(new ClientRuntime.Rect2D(0.15, 0.25, 0.65, 0.75, 2.0, 0.05, BLUE), runtime.draw2dRects().get("rect-test"));

        registry.invoke("draw.2d.circle", context, Map.of(
                "handle", "circle-test", "x", 0.5, "y", 0.5, "radius", 0.125, "color", RED));
        assertEquals(new ClientRuntime.Circle2D(0.5, 0.5, 0.125, RED), runtime.draw2dCircles().get("circle-test"));

        registry.invoke("draw.2d.remove", context, Map.of("handle", "rect-test"));
        assertFalse(runtime.draw2dRects().containsKey("rect-test"));
        assertTrue(runtime.draw2dLines().containsKey("line-test"));
        assertTrue(runtime.draw2dCircles().containsKey("circle-test"));
    }

    @Test
    void textUpdatePreservesOmittedValuesAndRemoveClearsHandle() {
        ClientRuntime runtime = new ClientRuntime();
        CommandContext context = granted(runtime, "draw.2d.text", "draw.2d.update", "draw.2d.remove");
        CapabilityRegistry registry = new CapabilityRegistry();
        registry.register("draw.2d.text", components::text);
        registry.register("draw.2d.update", components::update);
        registry.register("draw.2d.remove", components::remove);

        registry.invoke("draw.2d.text", context, Map.of(
                "handle", "label-test", "text", "Initial", "x", 0.2, "y", 0.3,
                "font_size", 18.0, "color", RED));
        assertEquals(new ClientRuntime.TextComponent2D("Initial", 0.2, 0.3, 18.0, RED), runtime.text2dComponents().get("label-test"));

        var updated = registry.invoke("draw.2d.update", context, Map.of(
                "handle", "label-test", "text", "Changed", "pos", Map.of("x", 0.4)));
        assertEquals("ok", updated.get("status"));
        assertEquals(new ClientRuntime.TextComponent2D("Changed", 0.4, 0.3, 18.0, RED), runtime.text2dComponents().get("label-test"));

        registry.invoke("draw.2d.remove", context, Map.of("handle", "label-test"));
        assertFalse(runtime.text2dComponents().containsKey("label-test"));

        var stale = registry.invoke("draw.2d.update", context, Map.of("handle", "label-test", "text", "stale"));
        assertEquals("fail", stale.get("status"));
        assertEquals("HANDLE_NOT_FOUND", stale.get("code"));
        assertNull(runtime.text2dComponents().get("label-test"));
    }

    @Test
    void deniedCapabilityDoesNotMutateRuntime() {
        ClientRuntime runtime = new ClientRuntime();
        CommandContext context = new CommandContext(runtime);
        CapabilityRegistry registry = new CapabilityRegistry();
        registry.register("draw.2d.line", draw_2d::line);

        var denied = org.junit.jupiter.api.Assertions.assertThrows(
                com.pyjavabridge.client.capabilities.CapabilityPermissionException.class,
                () -> registry.invoke("draw.2d.line", context, Map.of(
                        "handle", "denied-line", "x", 0.0, "y", 0.0, "x2", 1.0, "y2", 1.0)));
        assertTrue(denied.getMessage().contains("PERMISSION_DENIED"));
        assertTrue(runtime.draw2dLines().isEmpty());
    }

    private static CommandContext granted(ClientRuntime runtime, String... permissions) {
        CommandContext context = new CommandContext(runtime);
        context.setGrantedCapabilities(java.util.List.of(permissions));
        return context;
    }
}
