package com.pyjavabridge.client.net;

import net.minecraft.text.Style;
import net.minecraft.text.Text;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

class ServerListGradientTest {
    private static List<Integer> colorsOf(Text text) {
        List<Integer> colors = new ArrayList<>();
        text.visit((style, string) -> {
            for (int i = 0; i < string.length(); i++) {
                Style s = style;
                colors.add(s.getColor() == null ? -1 : s.getColor().getRgb());
            }
            return java.util.Optional.empty();
        }, Style.EMPTY);
        return colors;
    }

    @Test
    void gradientSpanProducesPerCharacterRgb() {
        Map<String, Object> run = Map.of("text", "abcde", "gradient", Map.of("from", "#ff0000", "to", "#0000ff"));
        Map<String, Object> body = Map.of("motd", Map.of("lines", List.of(Map.of("runs", List.of(run)))));
        List<Integer> colors = colorsOf(ServerListStatusRenderer.motdText(body));
        assertEquals(5, colors.size());
        assertEquals(0xFF0000, colors.get(0).intValue());
        assertEquals(0x0000FF, colors.get(4).intValue());
        assertNotEquals(colors.get(0), colors.get(2));
    }
}
