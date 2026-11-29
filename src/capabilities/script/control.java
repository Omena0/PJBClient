package capabilities.script;

import com.pyjavabridge.client.capabilities.CommandContext;
import com.pyjavabridge.client.runtime.ClientRuntime;
import com.pyjavabridge.client.PjbClientMod;
import com.pyjavabridge.client.sandbox.SandboxManager;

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
        SandboxManager sm = runtime != null ? runtime.getSandboxManager() : PjbClientMod.sandboxManager();
        if (sm != null) {
            try {
                sm.create(normalized, source, null, "js", autoStart, metadata == null ? Map.of() : metadata);
                if (autoStart) sm.start(normalized);
                return ClientRuntime.ok(Map.of("script", normalized, "running", autoStart));
            } catch (Exception e) {
                return ClientRuntime.fail(e.getMessage(), "ERROR");
            }
        }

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
        ClientRuntime runtime = context.runtime();
        SandboxManager sm = runtime != null ? runtime.getSandboxManager() : PjbClientMod.sandboxManager();
        if (sm != null) {
            try {
                sm.reload(name);
                return ClientRuntime.ok(Map.of("script", name, "running", true));
            } catch (Exception e) {
                return ClientRuntime.fail(e.getMessage(), "ERROR");
            }
        }
        return setRunning(runtime, name, true);
    }

    private static Object setRunning(ClientRuntime runtime, String name, boolean running) {
        SandboxManager sm = runtime != null ? runtime.getSandboxManager() : PjbClientMod.sandboxManager();
        if (sm != null) {
            if (running) {
                try { sm.start(name); } catch (Exception e) { return ClientRuntime.fail(e.getMessage(), "ERROR"); }
            } else {
                try { sm.stop(name); } catch (Exception e) { return ClientRuntime.fail(e.getMessage(), "ERROR"); }
            }
            return ClientRuntime.ok(Map.of("script", name, "running", running));
        }
        ClientRuntime.RegisteredScript script = runtime.scripts().get(name);
        if (script == null) {
            return ClientRuntime.fail("Script not found: " + name, "SCRIPT_NOT_FOUND");
        }

        script.setRunning(running);
        return ClientRuntime.ok(Map.of("script", name, "running", running));
    }
}
