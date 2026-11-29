package capabilities;

import com.pyjavabridge.client.capabilities.CommandContext;
import com.pyjavabridge.client.runtime.ClientRuntime;
import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.Entity;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.EntityHitResult;
import net.minecraft.util.hit.HitResult;

import java.util.LinkedHashMap;
import java.util.Map;

public final class raycast {
    private raycast() {
    }

    public static Object cast(CommandContext context, Map<String, Object> args) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc == null || mc.world == null) {
            return context.fail("World is not available", "WORLD_UNAVAILABLE");
        }

        Entity camera = mc.getCameraEntity() != null ? mc.getCameraEntity() : mc.player;
        if (camera == null) {
            return context.fail("Camera entity is not available", "CAMERA_UNAVAILABLE");
        }

        double maxDistance = asDouble(args.getOrDefault("max_distance", args.getOrDefault("distance", 64.0)), 64.0);
        boolean includeFluids = asBoolean(args.getOrDefault("include_fluids", false));

        HitResult hit;
        try {
            hit = camera.raycast(maxDistance, 0.0f, includeFluids);
        } catch (Throwable ignored) {
            hit = mc.crosshairTarget;
        }

        Map<String, Object> out = new LinkedHashMap<>();
        if (hit == null) {
            out.put("hit", false);
            out.put("type", "miss");
            return ClientRuntime.ok(out);
        }

        out.put("hit", hit.getType() != HitResult.Type.MISS);
        out.put("type", String.valueOf(hit.getType()).toLowerCase());
        try {
            out.put("x", hit.getPos().x);
            out.put("y", hit.getPos().y);
            out.put("z", hit.getPos().z);
        } catch (Throwable ignored) {
        }

        if (hit instanceof BlockHitResult bhr) {
            Map<String, Object> block = new LinkedHashMap<>();
            block.put("x", bhr.getBlockPos().getX());
            block.put("y", bhr.getBlockPos().getY());
            block.put("z", bhr.getBlockPos().getZ());
            try {
                block.put("side", bhr.getSide().asString());
            } catch (Throwable ignored) {
            }
            try {
                block.put("id", String.valueOf(mc.world.getBlockState(bhr.getBlockPos()).getBlock()));
            } catch (Throwable ignored) {
            }
            out.put("block", block);
        } else if (hit instanceof EntityHitResult ehr) {
            out.put("entity", toEntityMap(ehr.getEntity(), camera));
        }

        return ClientRuntime.ok(out);
    }

    private static Map<String, Object> toEntityMap(Entity entity, Entity origin) {
        Map<String, Object> out = new LinkedHashMap<>();
        if (entity == null) {
            return out;
        }

        out.put("id", entity.getId());
        try {
            out.put("uuid", entity.getUuid().toString());
        } catch (Throwable ignored) {
        }
        try {
            out.put("name", entity.getName().getString());
        } catch (Throwable ignored) {
        }
        try {
            out.put("type", String.valueOf(entity.getType()));
        } catch (Throwable ignored) {
        }

        Map<String, Object> pos = new LinkedHashMap<>();
        try {
            pos.put("x", entity.getX());
            pos.put("y", entity.getY());
            pos.put("z", entity.getZ());
        } catch (Throwable ignored) {
        }
        out.put("pos", pos);

        try {
            if (origin != null) {
                out.put("distance", Math.sqrt(origin.squaredDistanceTo(entity)));
            }
        } catch (Throwable ignored) {
        }

        try {
            out.put("alive", entity.isAlive());
        } catch (Throwable ignored) {
            out.put("alive", false);
        }

        if (entity instanceof net.minecraft.entity.LivingEntity living) {
            try {
                out.put("health", living.getHealth());
            } catch (Throwable ignored) {
            }
        }

        return out;
    }

    private static double asDouble(Object value, double fallback) {
        if (value instanceof Number n) {
            return n.doubleValue();
        }
        if (value == null) {
            return fallback;
        }
        try {
            return Double.parseDouble(String.valueOf(value));
        } catch (Exception ignored) {
            return fallback;
        }
    }

    private static boolean asBoolean(Object value) {
        if (value instanceof Boolean b) {
            return b;
        }
        if (value == null) {
            return false;
        }
        return "true".equalsIgnoreCase(String.valueOf(value));
    }
}
