package com.pyjavabridge.client.net;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ServerListMotdLimitTest {
    @Test
    void entryShowsAtMostTwoMotdLines() {
        Map<String, Object> body = Map.of("motd", Map.of("lines", List.of(
                Map.of("text", "one"), Map.of("text", "two"), Map.of("text", "three"))));
        assertEquals(List.of("one", "two"), ServerListStatusRenderer.motdLines(body));
        assertEquals(2, ServerListStatusRenderer.MAX_MOTD_LINES);
    }
}
