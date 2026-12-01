package com.pyjavabridge.client.permissions;

import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

public class PermissionManager {
    private final Set<String> grantedCapabilities = ConcurrentHashMap.newKeySet();

    public void setGrantedCapabilities(List<String> capabilities) {
        grantedCapabilities.clear();
        if (capabilities != null) {
            grantedCapabilities.addAll(capabilities);
        }
    }

    public void clear() {
        grantedCapabilities.clear();
    }

    public boolean has(String capability) {
        return grantedCapabilities.contains(capability);
    }

    public Set<String> snapshot() {
        return Set.copyOf(grantedCapabilities);
    }
}
