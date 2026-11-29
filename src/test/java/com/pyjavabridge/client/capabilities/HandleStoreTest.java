package com.pyjavabridge.client.capabilities;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class HandleStoreTest {

    @Test
    void putAndGet() {
        HandleStore store = new HandleStore();
        store.put("h1", "value1");
        assertEquals("value1", store.get("h1"));
    }

    @Test
    void getMissingHandle() {
        HandleStore store = new HandleStore();
        assertNull(store.get("missing"));
    }

    @Test
    void getNullHandle() {
        HandleStore store = new HandleStore();
        store.put("h1", "value1");
        assertNull(store.get(null));
    }

    @Test
    void putNullHandle() {
        HandleStore store = new HandleStore();
        store.put(null, "value");
        assertNull(store.get(null));
        assertNull(store.get("anything"));
    }

    @Test
    void putBlankHandle() {
        HandleStore store = new HandleStore();
        store.put("   ", "value");
        assertNull(store.get("   "));
    }

    @Test
    void getTyped() {
        HandleStore store = new HandleStore();
        store.put("h1", 42);
        assertEquals(Integer.valueOf(42), store.get("h1", Integer.class));
    }

    @Test
    void getTypedWrongType() {
        HandleStore store = new HandleStore();
        store.put("h1", "not an integer");
        assertNull(store.get("h1", Integer.class));
    }

    @Test
    void getTypedNullHandle() {
        HandleStore store = new HandleStore();
        assertNull(store.get(null, String.class));
    }

    @Test
    void remove() {
        HandleStore store = new HandleStore();
        store.put("h1", "value1");
        store.remove("h1");
        assertNull(store.get("h1"));
    }

    @Test
    void removeNullHandle() {
        HandleStore store = new HandleStore();
        store.put("h1", "value1");
        store.remove(null);
        assertEquals("value1", store.get("h1"));
    }

    @Test
    void clear() {
        HandleStore store = new HandleStore();
        store.put("h1", "value1");
        store.put("h2", "value2");
        store.clear();
        assertNull(store.get("h1"));
        assertNull(store.get("h2"));
    }

    @Test
    void overwrite() {
        HandleStore store = new HandleStore();
        store.put("h1", "first");
        store.put("h1", "second");
        assertEquals("second", store.get("h1"));
    }
}
