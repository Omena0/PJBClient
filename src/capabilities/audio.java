package capabilities;

import com.pyjavabridge.client.capabilities.CommandContext;
import com.pyjavabridge.client.runtime.ClientRuntime;

import net.minecraft.client.MinecraftClient;
import net.minecraft.registry.Registries;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvent;
import net.minecraft.util.Identifier;
import net.minecraft.client.sound.PositionedSoundInstance;

import java.util.Map;

public final class audio {
    private audio() {
    }

    public static Object play(CommandContext context, Map<String, Object> args) {
        String sound = args.get("sound") == null ? "" : String.valueOf(args.get("sound"));
        double volume = args.get("volume") instanceof Number number ? number.doubleValue() : 1.0;
        double pitch = args.get("pitch") instanceof Number number ? number.doubleValue() : 1.0;

        MinecraftClient client = MinecraftClient.getInstance();
        if (client.player == null) {
            return context.fail("Player not available", "NO_PLAYER");
        }

        Identifier id = ClientRuntime.parseIdentifier(sound);
        if (id == null) {
            return context.fail("Invalid sound id: " + sound, "INVALID_SOUND");
        }

        SoundEvent event = Registries.SOUND_EVENT.get(id);
        if (event == null) {
            return context.fail("Unknown sound: " + id, "SOUND_NOT_FOUND");
        }

        float vol = (float) Math.max(0.0, volume);
        float pit = (float) Math.max(0.01, pitch);

        // Optional positional playback: provide x,y,z in args to attenuate
        if (args.containsKey("x") || args.containsKey("y") || args.containsKey("z")) {
            if (client.player == null) {
                return context.fail("Player not available for positional audio", "NO_PLAYER");
            }
            double x = asDouble(args.getOrDefault("x", client.player.getX()));
            double y = asDouble(args.getOrDefault("y", client.player.getY()));
            double z = asDouble(args.getOrDefault("z", client.player.getZ()));

            double px = client.player.getX();
            double py = client.player.getY();
            double pz = client.player.getZ();
            double dx = x - px; double dy = y - py; double dz = z - pz;
            double dist = Math.sqrt(dx*dx + dy*dy + dz*dz);
            double maxDist = Math.max(1.0, asDouble(args.getOrDefault("max_distance", 16.0)));
            double atten = Math.max(0.0, 1.0 - dist / maxDist);
            float adjVol = (float) (vol * atten);
            client.getSoundManager().play(PositionedSoundInstance.master(event, pit, adjVol));
            return ClientRuntime.ok(Map.of("sound", id.toString(), "volume", adjVol, "pitch", pit, "distance", dist));
        }

        client.getSoundManager().play(PositionedSoundInstance.master(event, pit, vol));
        return ClientRuntime.ok(Map.of("sound", id.toString(), "volume", vol, "pitch", pit));
    }

    private static double asDouble(Object v) {
        if (v instanceof Number n) return n.doubleValue();
        try { return Double.parseDouble(String.valueOf(v)); } catch (Exception ignored) { return 0.0; }
    }

    public static Object stop(CommandContext context, Map<String, Object> args) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.getSoundManager() != null) {
            client.getSoundManager().stopAll();
        }
        return ClientRuntime.ok(Map.of("stopped", true));
    }
}
