package capabilities.runtime;

import com.pyjavabridge.client.runtime.ClientRuntime;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.texture.NativeImageBackedTexture;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Base64;
import java.util.Map;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.util.Identifier;

public final class TextureHelper {
    private TextureHelper() {}

    public static Identifier ensureTexture(ClientRuntime runtime, String handle, Object imageObj) throws IOException {
        MinecraftClient client = MinecraftClient.getInstance();

        if (imageObj instanceof String string) {
            Identifier id = ClientRuntime.parseIdentifier(string);
            if (id != null) {
                runtime.dynamicTextures().put(handle, id);
                return id;
            }

            byte[] bytes = Base64.getDecoder().decode(string);
            return createDynamicTexture(runtime, handle, bytes);
        }

        if (imageObj instanceof byte[] bytes) {
            return createDynamicTexture(runtime, handle, bytes);
        }

        if (imageObj instanceof Map<?, ?> map) {
            Object widthObj = map.get("width");
            Object heightObj = map.get("height");
            Object rgbaObj = map.get("rgba");
            if (widthObj instanceof Number wNum && heightObj instanceof Number hNum && rgbaObj instanceof byte[] rgba) {
                int w = Math.max(1, wNum.intValue());
                int h = Math.max(1, hNum.intValue());
                if (rgba.length != w * h * 4) {
                    throw new IOException("Invalid raw image size");
                }

                NativeImage image = new NativeImage(w, h, false);
                int index = 0;
                for (int yy = 0; yy < h; yy++) {
                    for (int xx = 0; xx < w; xx++) {
                        int r = rgba[index++] & 0xFF;
                        int g = rgba[index++] & 0xFF;
                        int b = rgba[index++] & 0xFF;
                        int a = rgba[index++] & 0xFF;
                        int argb = (a << 24) | (r << 16) | (g << 8) | b;
                        image.setColor(xx, yy, argb);
                    }
                }

                Identifier textureId = Identifier.of("pjb", "raw_" + handle);
                client.getTextureManager().registerTexture(textureId, new NativeImageBackedTexture(() -> "pjb_raw_" + handle, image));
                runtime.dynamicTextures().put(handle, textureId);
                return textureId;
            }
        }

        throw new IOException("Unsupported image payload");
    }

    private static Identifier createDynamicTexture(ClientRuntime runtime, String handle, byte[] bytes) throws IOException {
        MinecraftClient client = MinecraftClient.getInstance();
        NativeImage image = NativeImage.read(new ByteArrayInputStream(bytes));
        Identifier textureId = Identifier.of("pjb", "dyn_" + handle);
        client.getTextureManager().registerTexture(textureId, new NativeImageBackedTexture(() -> "pjb_dyn_" + handle, image));
        runtime.dynamicTextures().put(handle, textureId);
        return textureId;
    }

    public static void destroyTexture(ClientRuntime runtime, String handle) {
        Identifier texture = runtime.dynamicTextures().remove(handle);
        if (texture == null) return;
        MinecraftClient client = MinecraftClient.getInstance();
        client.getTextureManager().destroyTexture(texture);
    }
}
