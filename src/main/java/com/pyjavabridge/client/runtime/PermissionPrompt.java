package com.pyjavabridge.client.runtime;

import java.util.List;
import java.util.function.BiConsumer;

public final class PermissionPrompt {
    final int requestId;
    final List<String> capabilities;
    final String reason;
    final long createdAt;
    volatile boolean remember;
    volatile boolean lastY = false;
    volatile boolean lastN = false;
    volatile boolean lastR = false;
    final BiConsumer<Boolean, Boolean> callback;

    PermissionPrompt(int requestId, List<String> capabilities, String reason, boolean remember, BiConsumer<Boolean, Boolean> callback) {
        this.requestId = requestId;
        this.capabilities = capabilities;
        this.reason = reason;
        this.remember = remember;
        this.createdAt = System.currentTimeMillis();
        this.callback = callback;
    }
}
