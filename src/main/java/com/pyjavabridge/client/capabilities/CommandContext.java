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

    public void setGrantedCapabilities(Set<String> capabilities) {
        grantedCapabilities.clear();
        if (capabilities != null) {
            grantedCapabilities.addAll(capabilities);
        }
    }

    public Map<String, Object> ok() {
        return Map.of("status", "ok");
    }

    public Map<String, Object> fail(String message, String code) {
        return Map.of(
                "status", "fail",
                "message", message,
                "code", code
        );
    }
}
