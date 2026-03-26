package com.pyjavabridge.client;

import com.pyjavabridge.client.capabilities.CapabilityRegistry;
import com.pyjavabridge.client.capabilities.CommandContext;
import com.pyjavabridge.client.net.ClientNetworkBridge;
import com.pyjavabridge.client.net.ClientPacketRouter;
import com.pyjavabridge.client.permissions.PermissionManager;
import com.pyjavabridge.client.runtime.ClientRuntime;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import static net.fabricmc.fabric.api.client.command.v2.ClientCommandManager.literal;
import static net.fabricmc.fabric.api.client.command.v2.ClientCommandManager.argument;

import com.pyjavabridge.client.net.FrameCodec;
import com.pyjavabridge.client.net.PacketTypes;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class PjbClientMod implements ClientModInitializer {
    public static final Logger LOGGER = LoggerFactory.getLogger("pjb_client");

    private static final ClientRuntime RUNTIME = new ClientRuntime();
    private static final CapabilityRegistry CAPABILITY_REGISTRY = new CapabilityRegistry();
    private static final CommandContext COMMAND_CONTEXT = new CommandContext(RUNTIME);
    private static final PermissionManager PERMISSION_MANAGER = new PermissionManager();

    private static ClientPacketRouter packetRouter;
    private static ClientNetworkBridge networkBridge;

    @Override
    public void onInitializeClient() {
        registerCapabilities();
        packetRouter = new ClientPacketRouter(CAPABILITY_REGISTRY, COMMAND_CONTEXT, PERMISSION_MANAGER);
        networkBridge = new ClientNetworkBridge(packetRouter, RUNTIME);
        networkBridge.initialize();

        // Register a client-side command that intercepts clickable chat actions
        // for permission prompts. Executing the command locally will cause the
        // client mod to send a PERMISSION_DECISION frame to the server (no
        // server-side command is executed).
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) -> {
            dispatcher.register(literal("pjbperm")
                .then(argument("req", IntegerArgumentType.integer())
                    .then(literal("accept").executes(ctx -> {
                        int req = IntegerArgumentType.getInteger(ctx, "req");
                        handleClientPermissionDecision(req, true);
                        return 1;
                    }))
                    .then(literal("deny").executes(ctx -> {
                        int req = IntegerArgumentType.getInteger(ctx, "req");
                        handleClientPermissionDecision(req, false);
                        return 1;
                    }))
                )
            );
        });

        HudRenderCallback.EVENT.register((drawContext, tickDelta) -> RUNTIME.renderHud(drawContext, tickDelta));
        ClientTickEvents.END_CLIENT_TICK.register(RUNTIME::tick);

        LOGGER.info("PJB client mod initialized. Protocol uses big-endian framing.");
    }

    private static void registerCapabilities() {
        CAPABILITY_REGISTRY.register("audio.play", capabilities.audio::play);
        CAPABILITY_REGISTRY.register("audio.stop", capabilities.audio::stop);

        CAPABILITY_REGISTRY.register("draw.2d.line", capabilities.draw_2d::line);
        CAPABILITY_REGISTRY.register("draw.2d.rect", capabilities.draw_2d::rect);
        CAPABILITY_REGISTRY.register("draw.2d.circle", capabilities.draw_2d::circle);

        CAPABILITY_REGISTRY.register("draw.2d.text", capabilities.draw2d_modules.components::text);
        CAPABILITY_REGISTRY.register("draw.2d.update", capabilities.draw2d_modules.components::update);
        CAPABILITY_REGISTRY.register("draw.2d.remove", capabilities.draw2d_modules.components::remove);

        CAPABILITY_REGISTRY.register("draw.2d.image.show", capabilities.draw2d_modules.image::show);
        CAPABILITY_REGISTRY.register("draw.2d.image.update", capabilities.draw2d_modules.image::update);
        CAPABILITY_REGISTRY.register("draw.2d.image.remove", capabilities.draw2d_modules.image::remove);

        CAPABILITY_REGISTRY.register("draw.3d.line", capabilities.draw_3d::line);
        CAPABILITY_REGISTRY.register("draw.3d.rect", capabilities.draw_3d::rect);
        CAPABILITY_REGISTRY.register("draw.3d.ball", capabilities.draw_3d::ball);

        CAPABILITY_REGISTRY.register("draw.3d.text", capabilities.draw3d_modules.components::text);
        CAPABILITY_REGISTRY.register("draw.3d.image", capabilities.draw3d_modules.components::image);

        CAPABILITY_REGISTRY.register("events.keydown", capabilities.events::keydown);
        CAPABILITY_REGISTRY.register("events.keyup", capabilities.events::keyup);
        CAPABILITY_REGISTRY.register("events.keybind", capabilities.events::keybind);

        CAPABILITY_REGISTRY.register("keybinds.register", capabilities.keybinds::register);
        CAPABILITY_REGISTRY.register("keybinds.unregister", capabilities.keybinds::unregister);

        CAPABILITY_REGISTRY.register("event.subscriptions.on", capabilities.event.subscriptions::on);
        CAPABILITY_REGISTRY.register("event.subscriptions.off", capabilities.event.subscriptions::off);

        CAPABILITY_REGISTRY.register("script.control.start", capabilities.script.control::start);
        CAPABILITY_REGISTRY.register("script.control.stop", capabilities.script.control::stop);
        CAPABILITY_REGISTRY.register("script.control.reload", capabilities.script.control::reload);

        CAPABILITY_REGISTRY.register("network.custom.send", capabilities.network.custom::send);

        CAPABILITY_REGISTRY.register("events.network.custom_recv", capabilities.events_modules.network::custom_recv);
        // Chat capabilities
        CAPABILITY_REGISTRY.register("chat.send.client", capabilities.chat::send_client);
        CAPABILITY_REGISTRY.register("chat.send", capabilities.chat::send);
    }

    public static ClientPacketRouter packetRouter() {
        return packetRouter;
    }

    public static ClientRuntime runtime() {
        return RUNTIME;
    }

    private static void handleClientPermissionDecision(int requestId, boolean allowed) {
        // Consume the pending permission prompt (call its callback) and
        // obtain the capability list so we can include it in the decision
        // frame sent to the server.
        List<String> caps = RUNTIME.consumePermissionPromptForDecision(requestId, allowed, false);

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("status", "ok");
        body.put("allowed", allowed);
        body.put("remember", false);
        body.put("granted_capabilities", allowed ? caps : List.of());

        try {
            byte[] out = FrameCodec.encode(PacketTypes.PERMISSION_DECISION, 0, requestId, body);
            ClientNetworkBridge.sendRaw(out);
        } catch (IOException ex) {
            LOGGER.error("Failed to encode/send permission decision", ex);
        }
    }
}
