package capabilities;

import com.pyjavabridge.client.capabilities.CommandContext;
import com.pyjavabridge.client.runtime.ClientRuntime;
import net.minecraft.client.MinecraftClient;
import net.minecraft.particle.ParticleEffect;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.util.Identifier;

import java.lang.reflect.Method;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

public final class particles {
    private static final Map<Class<?>, ParticleMethods> PARTICLE_METHOD_CACHE = new ConcurrentHashMap<>();

    private static final class ParticleMethods {
        final Method addParticle;
        final Method addParticleForced;

        ParticleMethods(Method addParticle, Method addParticleForced) {
            this.addParticle = addParticle;
            this.addParticleForced = addParticleForced;
        }
    }

    private particles() {
    }

    public static Object spawn(CommandContext context, Map<String, Object> args) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc == null || mc.world == null) {
            return context.fail("World is not available", "WORLD_UNAVAILABLE");
        }

        String particleName = asString(args.getOrDefault("particle", args.getOrDefault("type", "minecraft:smoke")));
        ParticleEffect effect = resolveParticleEffect(particleName);
        if (effect == null) {
            return context.fail("Unknown particle: " + particleName, "PARTICLE_NOT_FOUND");
        }

        double baseX = asDouble(args.get("x"), mc.player == null ? 0.0 : mc.player.getX());
        double baseY = asDouble(args.get("y"), mc.player == null ? 0.0 : mc.player.getY() + 1.0);
        double baseZ = asDouble(args.get("z"), mc.player == null ? 0.0 : mc.player.getZ());

        double vx = asDouble(args.getOrDefault("vx", args.getOrDefault("dx", 0.0)), 0.0);
        double vy = asDouble(args.getOrDefault("vy", args.getOrDefault("dy", 0.0)), 0.0);
        double vz = asDouble(args.getOrDefault("vz", args.getOrDefault("dz", 0.0)), 0.0);

        int count = Math.max(1, Math.min(1000, (int) asDouble(args.getOrDefault("count", 1), 1)));
        boolean force = asBoolean(args.getOrDefault("force", false));

        double spread = asDouble(args.getOrDefault("spread", 0.0), 0.0);
        double spreadX = asDouble(args.getOrDefault("spread_x", spread), spread);
        double spreadY = asDouble(args.getOrDefault("spread_y", spread), spread);
        double spreadZ = asDouble(args.getOrDefault("spread_z", spread), spread);

        int spawned = 0;
        ThreadLocalRandom rnd = ThreadLocalRandom.current();
        for (int i = 0; i < count; i++) {
            double x = baseX + (spreadX <= 0.0 ? 0.0 : rnd.nextDouble(-spreadX, spreadX));
            double y = baseY + (spreadY <= 0.0 ? 0.0 : rnd.nextDouble(-spreadY, spreadY));
            double z = baseZ + (spreadZ <= 0.0 ? 0.0 : rnd.nextDouble(-spreadZ, spreadZ));
            if (spawnParticle(mc, effect, force, x, y, z, vx, vy, vz)) {
                spawned++;
            }
        }

        return ClientRuntime.ok(Map.of(
            "particle", particleName,
            "requested", count,
            "spawned", spawned
        ));
    }

    private static boolean spawnParticle(MinecraftClient mc, ParticleEffect effect, boolean force,
                                         double x, double y, double z,
                                         double vx, double vy, double vz) {
        if (mc == null || mc.world == null || effect == null) {
            return false;
        }

        Object world = mc.world;
        ParticleMethods methods = resolveParticleMethods(world.getClass());
        try {
            if (force && methods.addParticleForced != null) {
                methods.addParticleForced.invoke(world, effect, true, x, y, z, vx, vy, vz);
                return true;
            }
            if (methods.addParticle != null) {
                methods.addParticle.invoke(world, effect, x, y, z, vx, vy, vz);
                return true;
            }
            if (methods.addParticleForced != null) {
                methods.addParticleForced.invoke(world, effect, false, x, y, z, vx, vy, vz);
                return true;
            }
        } catch (Throwable ignored) {}

        return false;
    }

    private static ParticleMethods resolveParticleMethods(Class<?> worldClass) {
        ParticleMethods cached = PARTICLE_METHOD_CACHE.get(worldClass);
        if (cached != null) {
            return cached;
        }

        Method basic = null;
        Method forced = null;
        for (Method m : worldClass.getMethods()) {
            if (!"addParticle".equals(m.getName())) {
                continue;
            }
            Class<?>[] pt = m.getParameterTypes();
            if (pt.length == 7
                && ParticleEffect.class.isAssignableFrom(pt[0])
                && areDoubles(pt, 1)) {
                basic = m;
            } else if (pt.length == 8
                       && ParticleEffect.class.isAssignableFrom(pt[0])
                       && isBooleanType(pt[1])
                       && areDoubles(pt, 2)) {
                forced = m;
            }
        }

        ParticleMethods resolved = new ParticleMethods(basic, forced);
        PARTICLE_METHOD_CACHE.put(worldClass, resolved);
        return resolved;
    }

    private static boolean areDoubles(Class<?>[] pt, int start) {
        for (int i = start; i < pt.length; i++) {
            if (!isDoubleType(pt[i])) {
                return false;
            }
        }
        return true;
    }

    private static boolean isDoubleType(Class<?> c) {
        return c == double.class || c == Double.class;
    }

    private static boolean isBooleanType(Class<?> c) {
        return c == boolean.class || c == Boolean.class;
    }

    private static ParticleEffect resolveParticleEffect(String rawName) {
        String name = normalizeParticleId(rawName);
        Identifier id;
        try {
            id = Identifier.of(name);
        } catch (Throwable ignored) {
            id = null;
        }

        if (id != null) {
            for (String clsName : new String[]{"net.minecraft.registry.Registries", "net.minecraft.util.registry.Registry"}) {
                try {
                    Class<?> registryClass = Class.forName(clsName);
                    Object particleRegistry = registryClass.getField("PARTICLE_TYPE").get(null);

                    try {
                        Method get = particleRegistry.getClass().getMethod("get", Identifier.class);
                        Object found = get.invoke(particleRegistry, id);
                        if (found instanceof ParticleEffect pe) {
                            return pe;
                        }
                    } catch (NoSuchMethodException ignored) {
                    }

                    try {
                        Method get = particleRegistry.getClass().getMethod("get", Object.class);
                        Object found = get.invoke(particleRegistry, id);
                        if (found instanceof ParticleEffect pe) {
                            return pe;
                        }
                    } catch (NoSuchMethodException ignored) {
                    }
                } catch (Throwable ignored) {
                }
            }
        }

        String shortName = name;
        int colon = shortName.indexOf(':');
        if (colon >= 0 && colon + 1 < shortName.length()) {
            shortName = shortName.substring(colon + 1);
        }
        shortName = shortName.toLowerCase(Locale.ROOT);

        return switch (shortName) {
            case "flame" -> ParticleTypes.FLAME;
            case "cloud" -> ParticleTypes.CLOUD;
            case "note" -> ParticleTypes.NOTE;
            case "ash" -> ParticleTypes.ASH;
            case "happy_villager" -> ParticleTypes.HAPPY_VILLAGER;
            case "crit" -> ParticleTypes.CRIT;
            case "explosion" -> ParticleTypes.EXPLOSION;
            case "end_rod" -> ParticleTypes.END_ROD;
            default -> ParticleTypes.SMOKE;
        };
    }

    private static String normalizeParticleId(String raw) {
        if (raw == null || raw.isBlank()) {
            return "minecraft:smoke";
        }
        return raw.contains(":") ? raw : "minecraft:" + raw;
    }

    private static String asString(Object value) {
        return value == null ? "" : String.valueOf(value);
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
