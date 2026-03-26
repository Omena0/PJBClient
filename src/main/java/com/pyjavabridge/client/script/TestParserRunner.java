package com.pyjavabridge.client.script;

import java.util.Map;

import com.pyjavabridge.client.runtime.ClientRuntime;

public class TestParserRunner {
    public static void main(String[] args) throws Exception {
        String script = """
capability([
    "logger",
    "event.frame",
    "draw.2d.text"
])

log = logger("PJBClient Test")

log.info("Script loaded")

frame = 0

text = draw_2d.components.text(
    text="Frame: 0",
    font_size=45,
    pos=[0, 0.1]
)

@event("frame"):
    frame += 1
    text.update(
        text=f"Frame: {frame}"
    )
""";

        Map<String, Object> result = PJBScriptEngine.parseOnly(script);
        System.out.println("parseOnly result: " + result);
    }
}
