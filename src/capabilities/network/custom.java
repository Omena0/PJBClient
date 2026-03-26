package capabilities.network;

import com.pyjavabridge.client.capabilities.CommandContext;
import com.pyjavabridge.client.runtime.ClientRuntime;

import java.util.LinkedHashMap;
import java.util.Map;

public final class custom {
    private custom() {
    }

    public static Object send(CommandContext context, Map<String, Object> args) {
        String channel = args.get("channel") == null ? "" : String.valueOf(args.get("channel"));

        @SuppressWarnings("unchecked")
        Map<String, Object> payload = args.get("payload") instanceof Map<?, ?> map
            ? (Map<String, Object>) map
            : new LinkedHashMap<>(args);

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("channel", channel);
        body.put("payload", payload == null ? Map.of() : payload);
        context.runtime().enqueueOutbound(body);
        return ClientRuntime.ok(Map.of("queued", true));
    }
}
