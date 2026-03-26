package capabilities.script;

import com.pyjavabridge.client.capabilities.CommandContext;
import com.pyjavabridge.client.runtime.ClientRuntime;

import java.util.Map;

public final class control {
    private control() {
    }

    public static Map<String, Object> registerScript(ClientRuntime runtime, String name, String source,
            boolean autoStart, Map<String, Object> metadata) {
        if (name == null || name.isBlank()) {
            return ClientRuntime.fail("Script name is required", "SCRIPT_NAME_REQUIRED");
        }
        if (source == null || source.isBlank()) {
            return ClientRuntime.fail("Script source is required", "SCRIPT_SOURCE_REQUIRED");
        }

        String normalized = name.trim();
        runtime.scripts().put(normalized, new ClientRuntime.RegisteredScript(
                normalized,
                source,
                metadata == null ? Map.of() : Map.copyOf(metadata),
                autoStart
        ));

        return ClientRuntime.ok(Map.of("script", normalized, "running", autoStart));
    }

    public static Object start(CommandContext context, Map<String, Object> args) {
        String name = args.get("name") == null ? "" : String.valueOf(args.get("name"));
        return setRunning(context.runtime(), name, true);
    }

    public static Object stop(CommandContext context, Map<String, Object> args) {
        String name = args.get("name") == null ? "" : String.valueOf(args.get("name"));
        return setRunning(context.runtime(), name, false);
    }

    public static Object reload(CommandContext context, Map<String, Object> args) {
        String name = args.get("name") == null ? "" : String.valueOf(args.get("name"));
        return setRunning(context.runtime(), name, true);
    }

    private static Object setRunning(ClientRuntime runtime, String name, boolean running) {
        ClientRuntime.RegisteredScript script = runtime.scripts().get(name);
        if (script == null) {
            return ClientRuntime.fail("Script not found: " + name, "SCRIPT_NOT_FOUND");
        }

        script.setRunning(running);
        return ClientRuntime.ok(Map.of("script", name, "running", running));
    }
}
