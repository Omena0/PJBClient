package com.pyjavabridge.client;

import net.minecraft.client.MinecraftClient;
import net.minecraft.text.Text;

/** Console-first diagnostics; in-game chat is reserved for developer mode. */
public final class ClientDiagnostics {
    private ClientDiagnostics() {
    }

    public static void info(String message, Object... args) {
        PjbClientMod.LOGGER.info(message, args);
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

    /** Log always; echo to chat only when developer_mode is enabled. */
    public static void developer(String message, Object... args) {
        String rendered = render(message, args);
        PjbClientMod.LOGGER.info(rendered);
        if (!DeveloperConfig.isDeveloperMode()) {
            return;
        }
        MinecraftClient client = MinecraftClient.getInstance();
        if (client == null || client.inGameHud == null) {
            return;
        }
        client.execute(() -> {
            try {
                client.inGameHud.getChatHud().addMessage(Text.literal("[PJB] " + rendered));
            } catch (Throwable ignored) {
            }
        });
    }

    public static void developerWarn(String message, Object... args) {
        String rendered = render(message, args);
        PjbClientMod.LOGGER.warn(rendered);
        if (!DeveloperConfig.isDeveloperMode()) {
            return;
        }
        MinecraftClient client = MinecraftClient.getInstance();
        if (client == null || client.inGameHud == null) {
            return;
        }
        client.execute(() -> {
            try {
                client.inGameHud.getChatHud().addMessage(Text.literal("[PJB] " + rendered));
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
