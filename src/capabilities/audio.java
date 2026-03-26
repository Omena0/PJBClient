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
        client.getSoundManager().play(PositionedSoundInstance.master(event, pit, vol));
        return ClientRuntime.ok(Map.of("sound", id.toString(), "volume", vol, "pitch", pit));
    }

    public static Object stop(CommandContext context, Map<String, Object> args) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.getSoundManager() != null) {
            client.getSoundManager().stopAll();
        }
        return ClientRuntime.ok(Map.of("stopped", true));
    }
}
