package com.pyjavabridge.client.capabilities;

import com.pyjavabridge.client.runtime.ClientRuntime;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

public class CommandContext {
    private final HandleStore handleStore = new HandleStore();
    private final Set<String> grantedCapabilities = ConcurrentHashMap.newKeySet();
    private final ClientRuntime runtime;

    public CommandContext(ClientRuntime runtime) {
        this(runtime, null);
    }

    public CommandContext(ClientRuntime runtime, CapabilityRegistry capabilityRegistry) {
        this.runtime = runtime;
    }

    public HandleStore handles() {
        return handleStore;
    }

    public Set<String> grantedCapabilities() {
        return grantedCapabilities;
    }

    public ClientRuntime runtime() {
        return runtime;
    }

    public boolean hasCapability(String capability) {
        return grantedCapabilities.contains(capability);
    }

    public void setGrantedCapabilities(java.util.List<String> capabilities) {
        grantedCapabilities.clear();
        if (capabilities != null) {
            grantedCapabilities.addAll(capabilities);
        }
    }

    public Map<String, Object> ok() {
        return Map.of("status", "ok");
    }

    public Map<String, Object> fail(String message, String code) {
        String safeMessage = message == null || message.isBlank() ? "Unknown error" : message;
        String safeCode = code == null || code.isBlank() ? "UNKNOWN" : code;
        return Map.of(
                "status", "fail",
            "message", safeMessage,
            "code", safeCode
        );
    }
}
