package com.pyjavabridge.client.net;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.RenderPipelines;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.util.Identifier;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;

/** Full-item background images for proto-v2 server-list entries. */
public final class ServerListBackgrounds {
    private static final Map<String, Slot> SLOTS = new ConcurrentHashMap<>();
    private static final Map<String, Slot> ICONS = new ConcurrentHashMap<>();
    private static final Queue<Identifier> RETIRED = new ConcurrentLinkedQueue<>();
    private static final AtomicInteger NEXT_ID = new AtomicInteger();

    private ServerListBackgrounds() {
    }

    public static void put(String address, byte[] png) {
        if (address == null || address.isBlank()) return;
        Slot old = png == null ? SLOTS.remove(address) : SLOTS.put(address, new Slot(png));
        if (old != null && old.texture != null) RETIRED.add(old.texture);
    }

    /** Draws the entry background on the render thread. Returns true when drawn. */
    public static void putIcon(String address, byte[] png) {
        if (address == null || address.isBlank()) return;
        Slot old = png == null ? ICONS.remove(address) : ICONS.put(address, new Slot(png));
        if (old != null && old.texture != null) RETIRED.add(old.texture);
    }

    /** Draws the proto-v2 icon at its native size, replacing the vanilla 64x64 favicon path. */
    public static boolean drawIcon(DrawContext context, String address, int x, int y, int size) {
        MinecraftClient client = MinecraftClient.getInstance();
        drainRetired(client);
        Slot slot = address == null ? null : ICONS.get(address);
        if (slot == null || slot.failed || size <= 0) return false;
        if (slot.texture == null && !register(client, slot)) return false;
        context.drawTexture(RenderPipelines.TRANSLUCENT, slot.texture, x, y, 0.0f, 0.0f, size, size,
                slot.imageWidth, slot.imageHeight);
        return true;
    }

    public static boolean draw(DrawContext context, String address, int x, int y, int width, int height) {
        MinecraftClient client = MinecraftClient.getInstance();
        drainRetired(client);
        Slot slot = address == null ? null : SLOTS.get(address);
        if (slot == null || slot.failed || width <= 0 || height <= 0) return false;
        if (slot.texture == null && !register(client, slot)) return false;
        context.drawTexture(RenderPipelines.TRANSLUCENT, slot.texture, x, y, 0.0f, 0.0f, width, height,
                slot.imageWidth, slot.imageHeight);
        return true;
    }

    private static boolean register(MinecraftClient client, Slot slot) {
        try (NativeImage image = NativeImage.read(new ByteArrayInputStream(slot.png))) {
            Identifier id = Identifier.of("pjb", "server_bg_" + NEXT_ID.incrementAndGet());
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
        Identifier id;
        while ((id = RETIRED.poll()) != null) client.getTextureManager().destroyTexture(id);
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
