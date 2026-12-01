package com.pyjavabridge.client.net;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.RenderPipelines;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.util.Identifier;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;

/** Server-list banner and icon images for proto-v2 entries, drawn by PJB rather than vanilla. */
public final class ServerListBackgrounds {
    /** GUI draws are batched; a texture must outlive the frames that may still reference it. */
    private static final long RETIRE_DELAY_MS = 2_000L;
    private static final Map<String, Slot> SLOTS = new ConcurrentHashMap<>();
    private static final Map<String, Slot> ICONS = new ConcurrentHashMap<>();
    private static final Queue<Retired> RETIRED = new ConcurrentLinkedQueue<>();
    private static final AtomicInteger NEXT_ID = new AtomicInteger();

    private ServerListBackgrounds() {
    }

    public static void put(String address, byte[] png) {
        replace(SLOTS, address, png);
    }

    public static void putIcon(String address, byte[] png) {
        replace(ICONS, address, png);
    }

    public static boolean draw(DrawContext context, String address, int x, int y, int width, int height) {
        MinecraftClient client = MinecraftClient.getInstance();
        drainRetired(client);
        return drawSlot(client, context, address == null ? null : SLOTS.get(address), x, y, width, height);
    }

    /** Draws the proto-v2 icon at its native size, replacing the vanilla default icon. */
    public static boolean drawIcon(DrawContext context, String address, int x, int y, int size) {
        MinecraftClient client = MinecraftClient.getInstance();
        drainRetired(client);
        return drawSlot(client, context, address == null ? null : ICONS.get(address), x, y, size, size);
    }

    private static boolean drawSlot(MinecraftClient client, DrawContext context, Slot slot,
            int x, int y, int width, int height) {
        if (slot == null || slot.failed || width <= 0 || height <= 0) return false;
        if (slot.texture == null && !register(client, slot)) return false;
        context.drawTexture(RenderPipelines.GUI_TEXTURED, slot.texture, x, y, 0.0f, 0.0f, width, height,
                slot.imageWidth, slot.imageHeight, slot.imageWidth, slot.imageHeight);
        return true;
    }

    private static void replace(Map<String, Slot> map, String address, byte[] png) {
        if (address == null || address.isBlank()) return;
        if (png == null) {
            Slot removed = map.remove(address);
            if (removed != null) retire(removed);
            return;
        }
        Slot current = map.get(address);
        if (current != null && Arrays.equals(current.png, png)) return;
        Slot old = map.put(address, new Slot(png));
        if (old != null) retire(old);
    }

    private static void retire(Slot slot) {
        if (slot.texture != null) RETIRED.add(new Retired(slot.texture, System.currentTimeMillis()));
    }

    private static boolean register(MinecraftClient client, Slot slot) {
        try {
            NativeImage image = NativeImage.read(new ByteArrayInputStream(slot.png));
            Identifier id = Identifier.of("pjb", "server_list_" + NEXT_ID.incrementAndGet());
            client.getTextureManager().registerTexture(id, new NativeImageBackedTexture(id::toString, image));
            slot.imageWidth = image.getWidth();
            slot.imageHeight = image.getHeight();
            slot.texture = id;
            return true;
        } catch (IOException | RuntimeException ex) {
            slot.failed = true;
            return false;
        }
    }

    private static void drainRetired(MinecraftClient client) {
        long now = System.currentTimeMillis();
        Retired head;
        while ((head = RETIRED.peek()) != null && now - head.at() >= RETIRE_DELAY_MS) {
            RETIRED.poll();
            client.getTextureManager().destroyTexture(head.id());
        }
    }

    private record Retired(Identifier id, long at) {
    }

    private static final class Slot {
        final byte[] png;
        volatile boolean failed;
        Identifier texture;
        int imageWidth;
        int imageHeight;

        Slot(byte[] png) {
            this.png = png;
        }
    }
}
