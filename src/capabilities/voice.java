package capabilities;

import com.pyjavabridge.client.capabilities.CommandContext;
import com.pyjavabridge.client.runtime.ClientRuntime;

import java.util.Map;

public final class voice {
    private static final String NOT_IMPLEMENTED =
            "voice transport needs a server-side relay that is not implemented yet";

    private voice() {}

    public static Object subscribe(CommandContext context, Map<String, Object> args) {
        return ClientRuntime.fail(NOT_IMPLEMENTED, "NOT_IMPLEMENTED");
    }

    public static Object unsubscribe(CommandContext context, Map<String, Object> args) {
        return ClientRuntime.fail(NOT_IMPLEMENTED, "NOT_IMPLEMENTED");
    }
}
