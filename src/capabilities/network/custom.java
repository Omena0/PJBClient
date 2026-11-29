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

        Map<String, Object> payload = new LinkedHashMap<>();
        Object rawPayload = args.get("payload");
        if (rawPayload instanceof Map<?, ?> map) {
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                payload.put(String.valueOf(entry.getKey()), entry.getValue());
            }
        } else {
            payload.putAll(args);
        }

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("channel", channel);
        body.put("payload", payload == null ? Map.of() : payload);
        context.runtime().enqueueOutbound(body);
        return ClientRuntime.ok(Map.of("queued", true));
    }
}
