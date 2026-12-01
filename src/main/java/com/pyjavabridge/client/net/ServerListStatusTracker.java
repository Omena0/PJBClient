package com.pyjavabridge.client.net;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** Records which server addresses received a proto-v2 status this session. */
public final class ServerListStatusTracker {
    private static final Set<String> APPLIED = ConcurrentHashMap.newKeySet();

    private ServerListStatusTracker() {
    }

    public static void markApplied(String address) {
        if (address != null) APPLIED.add(address);
    }

    public static boolean isApplied(String address) {
        return address != null && APPLIED.contains(address);
    }
}
