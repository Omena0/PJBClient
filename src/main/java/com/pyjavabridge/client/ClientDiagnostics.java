package com.pyjavabridge.client;

import net.minecraft.client.MinecraftClient;
import net.minecraft.text.Text;

/** Console-first diagnostics; in-game chat is reserved for script developers. */
public final class ClientDiagnostics {
    private static final String CHAT_PREFIX = "§b[PJB]§r ";

    private ClientDiagnostics() {
    }

    public static void info(String message, Object... args) {
        PjbClientMod.LOGGER.debug(message, args);
    }

    public static void warn(String message, Object... args) {
        PjbClientMod.LOGGER.warn(message, args);
    }

    public static void error(String message, Object... args) {
        PjbClientMod.LOGGER.error(message, args);
    }

    public static void error(String message, Throwable throwable) {
        PjbClientMod.LOGGER.error(message, throwable);
    }

    /** Console-only detail for client maintainers. */
    public static void debug(String message, Object... args) {
        PjbClientMod.LOGGER.debug("[debug] " + render(message, args));
    }

    /** Script lifecycle/status: console always, chat when developer mode is on. */
    public static void scriptInfo(String message, Object... args) {
        String rendered = render(message, args);
        PjbClientMod.LOGGER.debug("[script] " + rendered);
        chat(rendered);
    }

    public static void scriptWarn(String message, Object... args) {
        String rendered = render(message, args);
        PjbClientMod.LOGGER.warn("[script] " + rendered);
        chat("§e" + rendered);
    }

    public static void scriptError(String message, Object... args) {
        String rendered = render(message, args);
        PjbClientMod.LOGGER.error("[script] " + rendered);
        chat("§c" + rendered);
    }

    /** Actionable failure for a script author, with a permission/usage hint. */
    public static void capabilityFailure(String capability, java.util.Map<String, Object> response) {
        Object codeObj = response == null ? null : response.get("code");
        Object messageObj = response == null ? null : response.get("message");
        String code = codeObj == null ? "UNKNOWN_ERROR" : String.valueOf(codeObj);
        String message = messageObj == null ? "no error message" : String.valueOf(messageObj);
        PjbClientMod.LOGGER.error("[capability] {} failed code={} message={} response={}",
                capability, code, message, response);
        scriptError("Capability '%s' failed: %s", capability, message);
        String hint = hintFor(code, capability, message);
        if (hint != null) {
            chat("§7Hint: " + hint);
        }
    }

    public static void capabilitySuccess(String capability, Object result) {
        PjbClientMod.LOGGER.debug("[capability] {} ok result={}", capability, result);
    }

    private static String hintFor(String code, String capability, String message) {
        if ("PERMISSION_DENIED".equals(code) || (message != null && message.contains("PERMISSION_DENIED"))) {
            if (message != null && message.contains("PERMISSION_DENIED:")) {
                String required = message.substring(message.indexOf("PERMISSION_DENIED:") + "PERMISSION_DENIED:".length()).trim();
                return "Add '" + required + "' to the script's capabilities and the server permission request.";
            }
            return "Add '" + capability + "' (and any player/inventory sub-permission it uses) to the script and server permission request.";
        }
        if ("CAPABILITY_NOT_FOUND".equals(code) || "CAPABILITY_REQUIRED".equals(code)) {
            return "Check the capability name against the Client Mod capability list; this client may be a different protocol version.";
        }
        if ("HANDLE_NOT_FOUND".equals(code) || "HANDLE_REQUIRED".equals(code)) {
            return "Create the draw/menu component first, then reuse the handle it returned.";
        }
        if ("NO_PLAYER".equals(code) || "CHAT_UNAVAILABLE".equals(code)) {
            return "Wait until you are fully in a world before calling client/player APIs.";
        }
        if ("CHAT_SEND_FAILED".equals(code)) {
            return "Chat may be unavailable while disconnecting; retry after joining a world.";
        }
        return "See the client console for the full error; enable developer_mode for chat diagnostics.";
    }

    private static void chat(String rendered) {
        if (!DeveloperConfig.isDeveloperMode()) {
            return;
        }
        MinecraftClient client = MinecraftClient.getInstance();
        if (client == null || client.inGameHud == null) {
            return;
        }
        client.execute(() -> {
            try {
                client.inGameHud.getChatHud().addMessage(Text.literal(CHAT_PREFIX + rendered));
            } catch (Throwable ignored) {
            }
        });
    }

    private static String render(String message, Object... args) {
        if (args == null || args.length == 0) {
            return message;
        }
        try {
            return String.format(message.replace("{}", "%s"), args);
        } catch (RuntimeException ignored) {
            return message;
        }
    }
}
