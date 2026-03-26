package com.pyjavabridge.client.capabilities;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class HandleStore {
    private final Map<String, Object> values = new ConcurrentHashMap<>();

    public void put(String handle, Object value) {
        if (handle == null || handle.isBlank()) {
            return;
        }
        values.put(handle, value);
    }

    public Object get(String handle) {
        if (handle == null) {
            return null;
        }
        return values.get(handle);
    }

    public <T> T get(String handle, Class<T> expectedType) {
        Object value = get(handle);
        if (expectedType.isInstance(value)) {
            return expectedType.cast(value);
        }
        return null;
    }

    public void remove(String handle) {
        if (handle == null) {
            return;
        }
        values.remove(handle);
    }

    public void clear() {
        values.clear();
    }
}
