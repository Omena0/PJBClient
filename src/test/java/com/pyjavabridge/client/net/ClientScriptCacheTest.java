package com.pyjavabridge.client.net;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

class ClientScriptCacheTest {
    @Test
    void hashesAreStableAndContentSensitive() {
        String source = "pjb.chat.send('hello');";
        assertEquals(ClientScriptCache.hash(source), ClientScriptCache.hash(source));
        assertNotEquals(ClientScriptCache.hash(source), ClientScriptCache.hash(source + " "));
        assertEquals(64, ClientScriptCache.hash(source).length());
    }
}
