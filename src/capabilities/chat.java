package capabilities;

import com.pyjavabridge.client.capabilities.CommandContext;
import com.pyjavabridge.client.runtime.ClientRuntime;
import net.minecraft.client.MinecraftClient;
import net.minecraft.text.Text;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.LinkedHashMap;
import java.util.Map;

public final class chat {
    private chat() {}

    // Display a chat message locally on the client (does not send to server)
    public static Object send_client(CommandContext context, Map<String, Object> args) {
        String message = args.get("message") == null ? (args.get("text") == null ? "" : String.valueOf(args.get("text"))) : String.valueOf(args.get("message"));
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc != null && mc.inGameHud != null) {
            final Text msg = Text.literal(String.valueOf(message));
            try {
                mc.execute(() -> {
                    try { mc.inGameHud.getChatHud().addMessage(msg); } catch (Throwable ignored) {}
                });
                return ClientRuntime.ok(Map.of("sent", true));
            } catch (Throwable t) {
                // fallthrough to fail
            }
        }
        return context.fail("Client chat not available", "CHAT_UNAVAILABLE");
    }

    // Send a chat message from the client to the server (as if typed)
    public static Object send(CommandContext context, Map<String, Object> args) {
        String message = args.get("message") == null ? (args.get("text") == null ? "" : String.valueOf(args.get("text"))) : String.valueOf(args.get("message"));
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc != null && mc.player != null) {
            final String msg = String.valueOf(message);
            try {
                // Execute on main thread to avoid threading issues
                mc.execute(() -> {
                    try {
                        // Try common direct API first, then fall back to reflection
                        try {
                            Method m = mc.player.getClass().getMethod("sendChatMessage", String.class);
                            m.invoke(mc.player, msg);
                            return;
                        } catch (NoSuchMethodException ignored) {}

                        try {
                            Field f = mc.player.getClass().getField("networkHandler");
                            Object handler = f.get(mc.player);
                            if (handler != null) {
                                Method send = handler.getClass().getMethod("sendChatMessage", String.class);
                                send.invoke(handler, msg);
                                return;
                            }
                        } catch (NoSuchFieldException ignored) {}

                        // As a last resort, fall back to adding to client-side chat (visible only locally)
                        mc.inGameHud.getChatHud().addMessage(Text.literal(msg));
                    } catch (Throwable ignored) {}
                });
                return ClientRuntime.ok(Map.of("sent", true));
            } catch (Throwable t) {
                // fallthrough to fail
            }
        }
        return context.fail("Failed to send chat", "CHAT_SEND_FAILED");
    }
}
