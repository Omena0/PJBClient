package com.pyjavabridge.client.net;

import com.pyjavabridge.client.PjbClientMod;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.TitleScreen;
import net.minecraft.client.gui.screen.multiplayer.MultiplayerScreen;
import net.minecraft.client.network.ServerInfo;
import net.minecraft.client.option.ServerList;

/**
 * Test-mode driver for the integration suite. With PJB_TEST_MODE and
 * PJB_SERVER_LIST_TEST=host:port it opens the vanilla multiplayer screen so the
 * server list pings the target, waits for the proto-v2 status to apply, then
 * connects through the same vanilla path a player would use.
 */
public final class ServerListTestHook {
    static final String TARGET_ENV = "PJB_SERVER_LIST_TEST";
    static final long TIMEOUT_MS = 60_000L;
    private static final String ENTRY_NAME = "PJB integration";

    private static String target;
    private static int state;
    private static long startedAt;

    private ServerListTestHook() {
    }

    public static void register() {
        if (!PjbClientMod.TEST_MODE) return;
        String value = System.getenv(TARGET_ENV);
        if (value == null || value.isBlank()) return;
        target = value.trim();
        ClientTickEvents.END_CLIENT_TICK.register(ServerListTestHook::tick);
    }

    private static void tick(MinecraftClient client) {
        switch (state) {
            case 0 -> openServerList(client);
            case 1 -> awaitStatusThenConnect(client);
            default -> { }
        }
    }

    private static void openServerList(MinecraftClient client) {
        if (!(client.currentScreen instanceof TitleScreen title)) return;
        ServerList list = new ServerList(client);
        list.loadFile();
        ensureEntry(list);
        startedAt = System.currentTimeMillis();
        client.setScreen(new MultiplayerScreen(title));
        state = 1;
        PjbClientMod.LOGGER.info("PJB_TEST server-list opened target={}", target);
    }

    /** Adds the target only when missing; removes stale test entries from earlier runs. */
    private static void ensureEntry(ServerList list) {
        boolean present = false;
        for (int i = list.size() - 1; i >= 0; i--) {
            ServerInfo info = list.get(i);
            if (!ENTRY_NAME.equals(info.name)) continue;
            if (!present && target.equals(info.address)) {
                present = true;
            } else {
                list.remove(info);
            }
        }
        if (!present) {
            list.add(new ServerInfo(ENTRY_NAME, target, ServerInfo.ServerType.OTHER), false);
        }
        list.saveFile();
    }

    private static ServerInfo findEntry(ServerList list) {
        for (int i = 0; i < list.size(); i++) {
            ServerInfo info = list.get(i);
            if (ENTRY_NAME.equals(info.name) && target.equals(info.address)) return info;
        }
        return null;
    }

    private static void awaitStatusThenConnect(MinecraftClient client) {
        if (ServerListStatusTracker.isApplied(target)) {
            PjbClientMod.LOGGER.info("PJB_TEST server-list status applied target={}", target);
            ServerList list = new ServerList(client);
            list.loadFile();
            ServerInfo info = findEntry(list);
            if (client.currentScreen instanceof MultiplayerScreen screen && info != null) {
                screen.connect(info);
                PjbClientMod.LOGGER.info("PJB_TEST server-list connect target={}", target);
            } else {
                PjbClientMod.LOGGER.error("PJB_TEST server-list connect skipped screen={} info={}",
                        client.currentScreen, info);
            }
            state = 2;
            return;
        }
        if (System.currentTimeMillis() - startedAt > TIMEOUT_MS) {
            PjbClientMod.LOGGER.error("PJB_TEST server-list status not applied target={} within {}ms", target, TIMEOUT_MS);
            state = 2;
        }
    }
}
