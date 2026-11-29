package capabilities;

import com.pyjavabridge.client.capabilities.CommandContext;
import com.pyjavabridge.client.runtime.ClientRuntime;
import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.Entity;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class entities {
    private entities() {
    }

    public static Object list(CommandContext context, Map<String, Object> args) {
        return queryInternal(context, args == null ? Map.of() : args);
    }

    public static Object query(CommandContext context, Map<String, Object> args) {
        return queryInternal(context, args == null ? Map.of() : args);
    }

    private static Object queryInternal(CommandContext context, Map<String, Object> args) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc == null || mc.world == null) {
            return context.fail("World is not available", "WORLD_UNAVAILABLE");
        }

        Entity origin = mc.player != null ? mc.player : mc.getCameraEntity();
        String typeFilter = asString(args.get("type")).toLowerCase(Locale.ROOT);
        String nameFilter = asString(args.get("name")).toLowerCase(Locale.ROOT);
        double radius = asDouble(args.getOrDefault("radius", args.getOrDefault("max_distance", -1.0)), -1.0);
        double minDistance = asDouble(args.getOrDefault("min_distance", 0.0), 0.0);
        boolean includeSelf = asBoolean(args.getOrDefault("include_self", false));
        boolean sortDistance = asBoolean(args.getOrDefault("sort_distance", true));
        int limit = Math.max(1, (int) asDouble(args.getOrDefault("limit", 256), 256));
        int maxChecks = Math.max(limit, (int) asDouble(args.getOrDefault("max_checks", 10000), 10000));

        Boolean aliveFilter = null;
        if (args.containsKey("alive")) {
            aliveFilter = asBoolean(args.get("alive"));
        }

        List<String> typeAny = new ArrayList<>();
        Object typesRaw = args.get("types");
        if (typesRaw instanceof List<?> l) {
            for (Object o : l) {
                String t = asString(o).toLowerCase(Locale.ROOT);
                if (!t.isBlank()) {
                    typeAny.add(t);
                }
            }
        }

        List<Map<String, Object>> out = new ArrayList<>();
        boolean truncated = false;
        int checked = 0;
        for (Entity entity : mc.world.getEntities()) {
            checked++;
            if (checked > maxChecks) {
                truncated = true;
                break;
            }
            if (entity == null) {
                continue;
            }
            if (!includeSelf && origin != null && entity.getId() == origin.getId()) {
                continue;
            }

            Map<String, Object> item = toEntityMap(entity, origin);
            double distance = asDouble(item.get("distance"), 0.0);
            if (radius >= 0.0 && distance > radius) {
                continue;
            }
            if (distance < minDistance) {
                continue;
            }

            String type = asString(item.get("type")).toLowerCase(Locale.ROOT);
            if (!typeFilter.isBlank() && !type.contains(typeFilter)) {
                continue;
            }
            if (!typeAny.isEmpty()) {
                boolean matched = false;
                for (String t : typeAny) {
                    if (type.contains(t)) {
                        matched = true;
                        break;
                    }
                }
                if (!matched) {
                    continue;
                }
            }

            String name = asString(item.get("name")).toLowerCase(Locale.ROOT);
            if (!nameFilter.isBlank() && !name.contains(nameFilter)) {
                continue;
            }

            if (aliveFilter != null) {
                boolean alive = Boolean.TRUE.equals(item.get("alive"));
                if (alive != aliveFilter) {
                    continue;
                }
            }

            out.add(item);
            if (!sortDistance && out.size() >= limit) {
                truncated = true;
                break;
            }
        }

        if (sortDistance) {
            out.sort(Comparator.comparingDouble(m -> asDouble(m.get("distance"), Double.MAX_VALUE)));
        }

        if (out.size() > limit) {
            out = new ArrayList<>(out.subList(0, limit));
            truncated = true;
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("count", out.size());
        result.put("entities", out);
        result.put("checked", checked);
        result.put("truncated", truncated);

        if (origin != null) {
            result.put("origin", Map.of(
                "x", origin.getX(),
                "y", origin.getY(),
                "z", origin.getZ()
            ));
        }

        return ClientRuntime.ok(result);
    }

    private static Map<String, Object> toEntityMap(Entity entity, Entity origin) {
        Map<String, Object> out = new LinkedHashMap<>();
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

        Map<String, Object> vel = new LinkedHashMap<>();
        try {
            var v = entity.getVelocity();
            vel.put("x", v.x);
            vel.put("y", v.y);
            vel.put("z", v.z);
        } catch (Throwable ignored) {
        }
        out.put("velocity", vel);

        try {
            if (origin != null) {
                out.put("distance", Math.sqrt(origin.squaredDistanceTo(entity)));
            }
        } catch (Throwable ignored) {
            out.put("distance", 0.0);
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
