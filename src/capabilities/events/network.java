package capabilities.events_modules;

import com.pyjavabridge.client.PjbClientMod;
import com.pyjavabridge.client.capabilities.CommandContext;
import com.pyjavabridge.client.runtime.ClientRuntime;

import java.util.LinkedHashMap;
import java.util.Map;

public final class network {
    private network() {
    }

    public static void acceptIncomingData(ClientRuntime runtime, Map<String, Object> body) {
        runtime.setLastIncomingCustomData(body);
        if (!runtime.networkCustomRecvSubscribed()) {
            return;
        }

        // Extract channel and payload from the incoming custom-data body so
        // we can dispatch it to local script handlers. Previously this code
        // enqueued an outbound event which routed the data back to the
        // server; scripts expect local event dispatch instead.
        try {
            String channel = null;
            Object payload = null;
            if (body != null) {
                Object ch = body.get("channel");
                if (ch != null) channel = String.valueOf(ch);
                payload = body.get("payload");
            }

            // Quick debug trace to help diagnose missing handler invocation.
            try {
                PjbClientMod.LOGGER.info("acceptIncomingData: channel={} payload={}", channel, payload);
            } catch (Throwable ignored) {}

            // Dispatch to all running scripts' handlers for the "custom_recv" event.
            for (var entry : runtime.scripts().entrySet()) {
                ClientRuntime.RegisteredScript script = entry.getValue();
                if (script == null || !script.running()) continue;
                try {
                    com.pyjavabridge.client.script.PJBScriptEngine.executeEvent(runtime, script, "custom_recv", payload, channel);
                } catch (Throwable t) {
                    // swallow - best-effort delivery
                }
            }
        } catch (Throwable ignored) {}
    }

    public static Object custom_recv(CommandContext context, Map<String, Object> args) {
        boolean subscribe = true;
        if (args.get("subscribe") instanceof Boolean bool) {
            subscribe = bool;
        }

        if (subscribe) {
            context.runtime().setNetworkCustomRecvSubscribed(true);
            return ClientRuntime.ok(Map.of("subscribed", true));
        }

        return ClientRuntime.ok(Map.of("data", context.runtime().lastIncomingCustomData()));
    }
}
