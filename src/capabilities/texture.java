package capabilities;

import com.pyjavabridge.client.capabilities.CommandContext;
import com.pyjavabridge.client.runtime.ClientRuntime;

import capabilities.runtime.TextureHelper;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.util.Identifier;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Base64;

public final class texture {
    private texture() { }

    public static Object upload(CommandContext context, Map<String, Object> args) {
        ClientRuntime runtime = context.runtime();

        String handle = args.getOrDefault("handle", "") == null ? "" : String.valueOf(args.getOrDefault("handle", ""));
        if (handle.isBlank())
            handle = runtime.newHandle("tex");

        Object imageObj = args.get("image");

        try {
            Identifier id = TextureHelper.ensureTexture(runtime, handle, imageObj);
            return ClientRuntime.ok(Map.of("handle", handle, "texture", id == null ? "" : id.toString()));
        } catch (IOException ex) {
            return context.fail("Failed to upload texture: " + ex.getMessage(), "TEXTURE_UPLOAD_FAILED");
        }
    }

    public static Object destroy(CommandContext context, Map<String, Object> args) {
        ClientRuntime runtime = context.runtime();

        String handle = args.getOrDefault("handle", "") == null ? "" : String.valueOf(args.getOrDefault("handle", ""));

        if (handle.isBlank())
            return context.fail("handle required", "INVALID_ARG");

        runtime.destroyTexture(handle);

        return ClientRuntime.ok(Map.of("handle", handle));
    }

    public static Object atlas_create(CommandContext context, Map<String, Object> args) {
        ClientRuntime runtime = context.runtime();

        String handle = args.getOrDefault("handle", "") == null ? "" : String.valueOf(args.getOrDefault("handle", ""));
        if (handle.isBlank())
            handle = runtime.newHandle("atlas");

        Object imgsObj = args.get("images");
        if (!(imgsObj instanceof List<?> imgs)) {
            return context.fail("images array required", "INVALID_ARG");
        }

        List<RawImageEntry> images = new ArrayList<>();
        try {
            for (Object img : imgs) {
                // atlas creation only supports explicit raw image maps (width,height,rgba)
                if (!(img instanceof Map<?, ?> m))
                    throw new IOException("Atlas requires raw image maps with width/height/rgba");

                RawImageEntry entry = decodeRawMapToNativeImage((Map<?, ?>) m);
                if (entry == null)
                    throw new IOException("Invalid raw image entry");

                images.add(entry);
            }

            // simple horizontal atlas packing
            int totalW = 0;
            int maxH = 0;

            for (RawImageEntry re : images) {
                totalW += re.w;
                maxH = Math.max(maxH, re.h);
            }

            if (totalW <= 0 || maxH <= 0)
                throw new IOException("Empty images");

            NativeImage atlas = new NativeImage(totalW, maxH, false);

            int x = 0;
            Map<String, Object> mapping = new LinkedHashMap<>();

            int idx = 0;
            for (RawImageEntry entry : images) {
                int w = entry.w;
                int h = entry.h;

                byte[] rgba = entry.rgba;

                int p = 0;
                for (int yy = 0; yy < h; yy++) {
                    for (int xx = 0; xx < w; xx++) {
                        int r = rgba[p++] & 0xFF;
                        int g = rgba[p++] & 0xFF;
                        int b2 = rgba[p++] & 0xFF;
                        int a = rgba[p++] & 0xFF;

                        int argb = (a << 24) | (r << 16) | (g << 8) | b2;
                        atlas.setColor(x + xx, yy, argb);
                    }
                }
                mapping.put(String.valueOf(idx), Map.of("x", x, "y", 0, "w", w, "h", h));

                x += w;
                idx++;
            }

            MinecraftClient client = MinecraftClient.getInstance();

            Identifier texId = Identifier.of("pjb", "atlas_" + handle);
            String texName = "pjb_atlas_" + handle;

            client.getTextureManager().registerTexture(texId, new NativeImageBackedTexture(() -> texName, atlas));
            runtime.dynamicTextures().put(handle, texId);

            return ClientRuntime.ok(Map.of("handle", handle, "texture", texId.toString(), "mapping", mapping));
        } catch (Exception ex) {
            return context.fail("Failed to create atlas: " + ex.getMessage(), "ATLAS_FAILED");
        }
    }

    private static record RawImageEntry(NativeImage ni, byte[] rgba, int w, int h) { }

    private static RawImageEntry decodeRawMapToNativeImage(Map<?, ?> map) throws IOException {
        Object widthObj = map.get("width");
        Object heightObj = map.get("height");
        Object rgbaObj = map.get("rgba");

        if (widthObj instanceof Number wNum && heightObj instanceof Number hNum && rgbaObj instanceof byte[] rgba) {
            int w = Math.max(1, wNum.intValue());
            int h = Math.max(1, hNum.intValue());

            if (rgba.length != w * h * 4)
                throw new IOException("Invalid raw image size");

            NativeImage ni = new NativeImage(w, h, false);

            int idx = 0;
            for (int yy = 0; yy < h; yy++) {
                for (int xx = 0; xx < w; xx++) {
                    int r = rgba[idx++] & 0xFF;
                    int g = rgba[idx++] & 0xFF;
                    int b2 = rgba[idx++] & 0xFF;
                    int a = rgba[idx++] & 0xFF;
                    int argb = (a << 24) | (r << 16) | (g << 8) | b2;
                    ni.setColor(xx, yy, argb);
                }
            }
            return new RawImageEntry(ni, rgba, w, h);
        }
        throw new IOException("Map must contain width,height,rgba bytes");
    }
}
