package com.pyjavabridge.client.capabilities;

/** Thrown before a capability implementation runs when its permission is not granted. */
public final class CapabilityPermissionException extends RuntimeException {
    private final String capability;

    public CapabilityPermissionException(String capability) {
        super("PERMISSION_DENIED: missing permission for capability " + capability);
        this.capability = capability;
    }

    public String capability() {
        return capability;
    }
}
