package capabilities;

import com.pyjavabridge.client.capabilities.CommandContext;
import com.pyjavabridge.client.runtime.ClientRuntime;
import net.minecraft.client.MinecraftClient;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public final class metrics {
    private static final Method FPS_METHOD = resolveFpsMethod();
    private static final Field FPS_FIELD = resolveFpsField();
    private static final Map<Class<?>, Method> PLAYER_LIST_ENTRY_CACHE = new ConcurrentHashMap<>();
    private static final Map<Class<?>, Method> LATENCY_METHOD_CACHE = new ConcurrentHashMap<>();

    private metrics() {
    }

    public static Object get(CommandContext context, Map<String, Object> args) {
        MinecraftClient mc = MinecraftClient.getInstance();

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("fps", readFps());
        out.put("ping_ms", readPing(mc));

        Runtime rt = Runtime.getRuntime();
        long max = rt.maxMemory();
        long total = rt.totalMemory();
        long free = rt.freeMemory();
        long used = total - free;

        out.put("mem_used", used);
        out.put("mem_total", total);
        out.put("mem_max", max);
        out.put("mem_used_mb", toMb(used));
        out.put("mem_total_mb", toMb(total));
        out.put("mem_max_mb", toMb(max));
        out.put("mem_used_pct", max > 0L ? ((double) used * 100.0) / (double) max : 0.0);

        int entityCount = 0;
        int playerCount = 0;
        if (mc != null && mc.world != null) {
            try {
                for (Object ignored : mc.world.getEntities()) {
                    entityCount++;
                }
            } catch (Throwable ignored) {
                entityCount = 0;
            }
            try {
                playerCount = mc.world.getPlayers().size();
            } catch (Throwable ignored) {
                playerCount = 0;
            }
        }

        out.put("entity_count", entityCount);
        out.put("player_count", playerCount);
        out.put("time_ms", System.currentTimeMillis());

        return ClientRuntime.ok(out);
    }

    private static int readFps() {
        if (FPS_METHOD != null) {
            try {
                Object v = FPS_METHOD.invoke(null);
                if (v instanceof Number n) {
                    return n.intValue();
                }
            } catch (Throwable ignored) {
            }
        }

        if (FPS_FIELD != null) {
            try {
                Object v = FPS_FIELD.get(null);
                if (v instanceof Number n) {
                    return n.intValue();
                }
            } catch (Throwable ignored) {
            }
        }

        return 0;
    }

    private static int readPing(MinecraftClient mc) {
        if (mc == null || mc.player == null) {
            return -1;
        }

        try {
            Object networkHandler = mc.getNetworkHandler();
            if (networkHandler == null) {
                return -1;
            }

            Method getEntry = PLAYER_LIST_ENTRY_CACHE.computeIfAbsent(networkHandler.getClass(), cls -> {
                try {
                    return cls.getMethod("getPlayerListEntry", java.util.UUID.class);
                } catch (Exception ignored) {
                    return null;
                }
            });
            if (getEntry == null) {
                return -1;
            }
            Object entry = getEntry.invoke(networkHandler, mc.player.getUuid());
            if (entry == null) {
                return -1;
            }

            Method getLatency = LATENCY_METHOD_CACHE.computeIfAbsent(entry.getClass(), cls -> {
                try {
                    return cls.getMethod("getLatency");
                } catch (Exception ignored) {
                    return null;
                }
            });
            if (getLatency == null) {
                return -1;
            }
            Object latency = getLatency.invoke(entry);
            if (latency instanceof Number n) {
                return n.intValue();
            }
        } catch (Throwable ignored) {
        }

        return -1;
    }

    private static double toMb(long bytes) {
        return Math.round(((double) bytes / (1024.0 * 1024.0)) * 100.0) / 100.0;
    }

    private static Method resolveFpsMethod() {
        try {
            return MinecraftClient.class.getMethod("getCurrentFps");
        } catch (Exception ignored) {
            return null;
        }
    }

    private static Field resolveFpsField() {
        try {
            Field f = MinecraftClient.class.getDeclaredField("currentFps");
            f.setAccessible(true);
            return f;
        } catch (Exception ignored) {
            return null;
        }
    }
}
