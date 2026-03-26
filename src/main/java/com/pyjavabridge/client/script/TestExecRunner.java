package com.pyjavabridge.client.script;

import com.pyjavabridge.client.PjbClientMod;
import com.pyjavabridge.client.net.ClientPacketRouter;
import com.pyjavabridge.client.capabilities.CapabilityRegistry;
import com.pyjavabridge.client.capabilities.CommandContext;
import com.pyjavabridge.client.permissions.PermissionManager;
import com.pyjavabridge.client.runtime.ClientRuntime;

import java.lang.reflect.Field;
import java.util.Map;

public class TestExecRunner {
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

        // ensure packetRouter is initialized so capabilities can be invoked
        ClientRuntime runtime = PjbClientMod.runtime();
        CapabilityRegistry cr = new CapabilityRegistry();
        CommandContext cc = new CommandContext(runtime);
        PermissionManager pm = new PermissionManager();
        ClientPacketRouter router = new ClientPacketRouter(cr, cc, pm);

        Field pf = PjbClientMod.class.getDeclaredField("packetRouter");
        pf.setAccessible(true);
        pf.set(null, router);

        Map<String, Object> res = runtime.registerScript("test", script, true, Map.of());
        System.out.println("registerScript result: " + res);
    }
}
