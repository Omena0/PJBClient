package com.pyjavabridge.client.net;

import net.minecraft.text.Text;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ServerListStatusRendererRichTest {
    @Test
    void expandsRunsPerCharacterWithStyle() {
        Text text = ServerListStatusRenderer.motdText(Map.of("motd", Map.of("lines", List.of(Map.of(
                "runs", List.of(Map.of("text", "AB", "color", "#ff0000", "format", Map.of("bold", true))))))));
        var chars = text.getSiblings();
        if (chars.size() == 1 && !chars.get(0).getSiblings().isEmpty()) chars = chars.get(0).getSiblings();
        assertEquals(2, chars.size());
        assertEquals(0xFF0000, chars.get(0).getStyle().getColor().getRgb());
        assertTrue(chars.get(0).getStyle().isBold());
        assertEquals(0xFF0000, chars.get(1).getStyle().getColor().getRgb());
    }

    @Test
    void gradientChangesRgbAcrossCharacters() {
        Text text = ServerListStatusRenderer.motdText(Map.of("motd", Map.of("lines", List.of(Map.of(
                "text", "ABC", "gradient", Map.of("from", "#ff0000", "to", "#0000ff", "angle", 0))))));
        var children = text.getSiblings();
        if (children.size() == 1 && !children.get(0).getSiblings().isEmpty()) children = children.get(0).getSiblings();
        assertEquals(3, children.size());
        assertNotEquals(children.get(0).getStyle().getColor().getRgb(), children.get(2).getStyle().getColor().getRgb());
    }
}
