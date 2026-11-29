package com.pyjavabridge.client.capabilities;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ArgTypeDecoderTest {

    @Test
    void decodePlainMap() {
        HandleStore handles = new HandleStore();
        Map<String, Object> input = Map.of("name", "test", "count", 3);
        Object result = ArgTypeDecoder.decode(input, handles);
        assertInstanceOf(Map.class, result);
        Map<?, ?> decoded = (Map<?, ?>) result;
        assertEquals("test", decoded.get("name"));
        assertEquals(3, decoded.get("count"));
    }

    @Test
    void decodePlainList() {
        HandleStore handles = new HandleStore();
        List<Object> input = List.of(1, "two", true);
        Object result = ArgTypeDecoder.decode(input, handles);
        assertInstanceOf(List.class, result);
        List<?> decoded = (List<?>) result;
        assertEquals(3, decoded.size());
        assertEquals(1, decoded.get(0));
        assertEquals("two", decoded.get(1));
        assertEquals(true, decoded.get(2));
    }

    @Test
    void decodeScalarPassThrough() {
        HandleStore handles = new HandleStore();
        assertEquals("hello", ArgTypeDecoder.decode("hello", handles));
        assertEquals(42, ArgTypeDecoder.decode(42, handles));
        assertEquals(true, ArgTypeDecoder.decode(true, handles));
        assertNull(ArgTypeDecoder.decode(null, handles));
    }

    @Test
    void decodeTypedVec3() {
        HandleStore handles = new HandleStore();
        Map<String, Object> input = Map.of("$vec3", List.of(1.0, 2.0, 3.0));
        Object result = ArgTypeDecoder.decode(input, handles);
        assertInstanceOf(Map.class, result);
        Map<?, ?> decoded = (Map<?, ?>) result;
        assertEquals(1.0, decoded.get("x"));
        assertEquals(2.0, decoded.get("y"));
        assertEquals(3.0, decoded.get("z"));
    }

    @Test
    void decodeTypedVec3MissingCoords() {
        HandleStore handles = new HandleStore();
        Object result = ArgTypeDecoder.decode(Map.of("$vec3", List.of(1.0)), handles);
        assertInstanceOf(Map.class, result);
        Map<?, ?> decoded = (Map<?, ?>) result;
        assertEquals(0.0, decoded.get("x"));
        assertEquals(0.0, decoded.get("y"));
        assertEquals(0.0, decoded.get("z"));
    }

    @Test
    void decodeTypedVec3NotList() {
        HandleStore handles = new HandleStore();
        Object result = ArgTypeDecoder.decode(Map.of("$vec3", "not a list"), handles);
        assertInstanceOf(Map.class, result);
        Map<?, ?> decoded = (Map<?, ?>) result;
        assertEquals(0.0, decoded.get("x"));
    }

    @Test
    void decodeTypedImagePng() {
        HandleStore handles = new HandleStore();
        Object result = ArgTypeDecoder.decode(Map.of("$img.png", "base64data"), handles);
        assertInstanceOf(byte[].class, result);
        assertArrayEquals(java.util.Base64.getDecoder().decode("base64data"), (byte[]) result);
    }

    @Test
    void decodeTypedImageNotString() {
        HandleStore handles = new HandleStore();
        Object result = ArgTypeDecoder.decode(Map.of("$img.png", 123), handles);
        assertInstanceOf(byte[].class, result);
        assertEquals(0, ((byte[]) result).length);
    }

    @Test
    void decodeTypedRawImage() {
        HandleStore handles = new HandleStore();
        // width=2, height=2 → header 4 bytes + 2*2*4 = 16 bytes rgba = 20 total
        byte[] payload = new byte[20];
        payload[0] = 0;
        payload[1] = 2;
        payload[2] = 0;
        payload[3] = 2;
        String b64 = java.util.Base64.getEncoder().encodeToString(payload);
        Object result = ArgTypeDecoder.decode(Map.of("$img.raw", b64), handles);
        assertInstanceOf(Map.class, result);
        Map<?, ?> decoded = (Map<?, ?>) result;
        assertEquals(2, decoded.get("width"));
        assertEquals(2, decoded.get("height"));
        assertInstanceOf(byte[].class, decoded.get("rgba"));
    }

    @Test
    void decodeTypedRawImageTooSmall() {
        HandleStore handles = new HandleStore();
        assertThrows(IllegalArgumentException.class, () ->
                ArgTypeDecoder.decode(Map.of("$img.raw", "AA=="), handles));
    }

    @Test
    void decodeTypedRawImageSizeMismatch() {
        HandleStore handles = new HandleStore();
        byte[] wrongSize = new byte[10];
        String b64 = java.util.Base64.getEncoder().encodeToString(wrongSize);
        assertThrows(IllegalArgumentException.class, () ->
                ArgTypeDecoder.decode(Map.of("$img.raw", b64), handles));
    }

    @Test
    void decodeTypedUiElement() {
        HandleStore handles = new HandleStore();
        handles.put("elem-1", "component-obj");
        Object result = ArgTypeDecoder.decode(Map.of("$ui.element", "elem-1"), handles);
        assertEquals("component-obj", result);
    }

    @Test
    void decodeTypedUiElementMissing() {
        HandleStore handles = new HandleStore();
        Object result = ArgTypeDecoder.decode(Map.of("$ui.element", "missing"), handles);
        assertNull(result);
    }

    @Test
    void decodeTypedNullRaw() {
        HandleStore handles = new HandleStore();
        Map<String, Object> input = new java.util.LinkedHashMap<>();
        input.put("$ui.element", null);
        Object result = ArgTypeDecoder.decode(input, handles);
        assertNull(result);
    }

    @Test
    void decodeTypedUnknownTypePassThrough() {
        HandleStore handles = new HandleStore();
        Object result = ArgTypeDecoder.decode(Map.of("$unknown", "raw"), handles);
        assertEquals("raw", result);
    }

    @Test
    void decodeTypedImagePngNull() {
        HandleStore handles = new HandleStore();
        Map<String, Object> input = new java.util.LinkedHashMap<>();
        input.put("$img.png", null);
        Object result = ArgTypeDecoder.decode(input, handles);
        assertInstanceOf(byte[].class, result);
        assertEquals(0, ((byte[]) result).length);
    }

    @Test
    void decodeTypedImageJpg() {
        HandleStore handles = new HandleStore();
        Object result = ArgTypeDecoder.decode(Map.of("$img.jpg", "base64data"), handles);
        assertInstanceOf(byte[].class, result);
    }

    @Test
    void decodeNestedMapWithTyped() {
        HandleStore handles = new HandleStore();
        Map<String, Object> inner = new java.util.LinkedHashMap<>();
        inner.put("$vec3", List.of(10.0, 20.0, 30.0));
        Map<String, Object> outer = new java.util.LinkedHashMap<>();
        outer.put("pos", inner);
        outer.put("label", "origin");
        Object result = ArgTypeDecoder.decode(outer, handles);
        assertInstanceOf(Map.class, result);
        Map<?, ?> decoded = (Map<?, ?>) result;
        Map<?, ?> pos = (Map<?, ?>) decoded.get("pos");
        assertEquals(10.0, pos.get("x"));
        assertEquals(20.0, pos.get("y"));
        assertEquals(30.0, pos.get("z"));
        assertEquals("origin", decoded.get("label"));
    }

    @Test
    void decodeNullValue() {
        HandleStore handles = new HandleStore();
        assertNull(ArgTypeDecoder.decode(null, handles));
    }
}
