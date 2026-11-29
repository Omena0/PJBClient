package com.pyjavabridge.client.sandbox;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class SandboxJsonTest {

    @Test
    void stringifyNull() {
        assertEquals("null", SandboxJson.stringify(null));
    }

    @Test
    void stringifyString() {
        assertEquals("\"hello\"", SandboxJson.stringify("hello"));
    }

    @Test
    void stringifyStringEscapes() {
        assertEquals("\"a\\nb\\tc\"", SandboxJson.stringify("a\nb\tc"));
    }

    @Test
    void stringifyStringQuotes() {
        assertEquals("\"say \\\"hi\\\"\"", SandboxJson.stringify("say \"hi\""));
    }

    @Test
    void stringifyBackslash() {
        assertEquals("\"\\\\path\\\\to\\\\file\"", SandboxJson.stringify("\\path\\to\\file"));
    }

    @Test
    void stringifyBoolean() {
        assertEquals("true", SandboxJson.stringify(true));
        assertEquals("false", SandboxJson.stringify(false));
    }

    @Test
    void stringifyInteger() {
        assertEquals("42", SandboxJson.stringify(42));
        assertEquals("-7", SandboxJson.stringify(-7));
    }

    @Test
    void stringifyDouble() {
        assertEquals("3.14", SandboxJson.stringify(3.14));
    }

    @Test
    void stringifyByteArray() {
        String result = SandboxJson.stringify(new byte[] { 1, 2, 3 });
        assertTrue(result.startsWith("\""));
        assertTrue(result.endsWith("\""));
    }

    @Test
    void stringifyMap() {
        Map<String, Object> map = Map.of("a", 1, "b", "two", "c", true);
        String result = SandboxJson.stringify(map);
        assertTrue(result.contains("\"a\":1"));
        assertTrue(result.contains("\"b\":\"two\""));
        assertTrue(result.contains("\"c\":true"));
    }

    @Test
    void stringifyList() {
        List<Object> list = new java.util.ArrayList<>();
        list.add(1);
        list.add("two");
        list.add(true);
        list.add(null);
        assertEquals("[1,\"two\",true,null]", SandboxJson.stringify(list));
    }

    @Test
    void stringifyNested() {
        Map<String, Object> inner = new java.util.LinkedHashMap<>();
        inner.put("x", 1);
        inner.put("y", 2);
        Map<String, Object> outer = new java.util.LinkedHashMap<>();
        outer.put("pos", inner);
        outer.put("name", "test");
        String result = SandboxJson.stringify(outer);
        assertTrue(result.contains("\"pos\":{\"x\":1,\"y\":2}"));
        assertTrue(result.contains("\"name\":\"test\""));
    }

    @Test
    void parseNull() {
        assertNull(SandboxJson.parse(null));
        assertNull(SandboxJson.parse(""));
    }

    @Test
    void parseString() {
        assertEquals("hello", SandboxJson.parse("\"hello\""));
    }

    @Test
    void parseStringEscapes() {
        assertEquals("a\nb\tc", SandboxJson.parse("\"a\\nb\\tc\""));
        assertEquals("say \"hi\"", SandboxJson.parse("\"say \\\"hi\\\"\""));
    }

    @Test
    void parseBoolean() {
        assertEquals(Boolean.TRUE, SandboxJson.parse("true"));
        assertEquals(Boolean.FALSE, SandboxJson.parse("false"));
    }

    @Test
    void parseNullLiteral() {
        assertNull(SandboxJson.parse("null"));
    }

    @Test
    void parseInteger() {
        assertEquals(42, SandboxJson.parse("42"));
        assertEquals(-7, SandboxJson.parse("-7"));
    }

    @Test
    void parseDouble() {
        assertEquals(3.14, SandboxJson.parse("3.14"));
    }

    @Test
    void parseMap() {
        Object parsed = SandboxJson.parse("{\"a\":1,\"b\":\"two\",\"c\":true}");
        assertInstanceOf(Map.class, parsed);
        Map<?, ?> map = (Map<?, ?>) parsed;
        assertEquals(1, map.get("a"));
        assertEquals("two", map.get("b"));
        assertEquals(true, map.get("c"));
    }

    @Test
    void parseList() {
        Object parsed = SandboxJson.parse("[1,\"two\",true,null]");
        assertInstanceOf(List.class, parsed);
        List<?> list = (List<?>) parsed;
        assertEquals(4, list.size());
        assertEquals(1, list.get(0));
        assertEquals("two", list.get(1));
        assertEquals(true, list.get(2));
        assertNull(list.get(3));
    }

    @Test
    void parseNested() {
        Object parsed = SandboxJson.parse("{\"pos\":{\"x\":1,\"y\":2},\"name\":\"test\"}");
        assertInstanceOf(Map.class, parsed);
        Map<?, ?> outer = (Map<?, ?>) parsed;
        assertInstanceOf(Map.class, outer.get("pos"));
        Map<?, ?> inner = (Map<?, ?>) outer.get("pos");
        assertEquals(1, inner.get("x"));
        assertEquals(2, inner.get("y"));
        assertEquals("test", outer.get("name"));
    }

    @Test
    void parseWhitespace() {
        assertEquals(42, SandboxJson.parse("  42  "));
        assertEquals("hi", SandboxJson.parse("  \"hi\"  "));
    }

    @Test
    void roundTrip() {
        Map<String, Object> original = new java.util.LinkedHashMap<>();
        original.put("name", "test");
        original.put("count", 3);
        original.put("active", true);
        original.put("pos", Map.of("x", 1.5, "y", 2.5));
        original.put("tags", List.of("a", "b"));
        original.put("data", null);
        String json = SandboxJson.stringify(original);
        Object parsed = SandboxJson.parse(json);
        assertInstanceOf(Map.class, parsed);
        Map<?, ?> roundTripped = (Map<?, ?>) parsed;
        assertEquals(original.get("name"), roundTripped.get("name"));
        assertEquals(original.get("count"), roundTripped.get("count"));
        assertEquals(original.get("active"), roundTripped.get("active"));
    }

    @Test
    void stringifyEmptyMap() {
        assertEquals("{}", SandboxJson.stringify(Map.of()));
    }

    @Test
    void stringifyEmptyList() {
        assertEquals("[]", SandboxJson.stringify(List.of()));
    }

    @Test
    void parseEmptyMap() {
        Map<?, ?> m = (Map<?, ?>) SandboxJson.parse("{}");
        assertTrue(m.isEmpty());
    }

    @Test
    void parseEmptyList() {
        List<?> l = (List<?>) SandboxJson.parse("[]");
        assertTrue(l.isEmpty());
    }
}
