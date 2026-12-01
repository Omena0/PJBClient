package com.pyjavabridge.client;

import com.pyjavabridge.client.capabilities.CapabilityRegistry;
import com.pyjavabridge.client.capabilities.CommandContext;
import com.pyjavabridge.client.net.ClientNetworkBridge;
import com.pyjavabridge.client.net.ClientPacketRouter;
import com.pyjavabridge.client.permissions.PermissionManager;
import com.pyjavabridge.client.runtime.ClientRuntime;
import com.pyjavabridge.client.sandbox.SandboxManager;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import static net.fabricmc.fabric.api.client.command.v2.ClientCommandManager.literal;
import static net.fabricmc.fabric.api.client.command.v2.ClientCommandManager.argument;

import com.pyjavabridge.client.net.FrameCodec;
import com.pyjavabridge.client.net.PacketTypes;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class PjbClientMod implements ClientModInitializer {
    public static final Logger LOGGER = LoggerFactory.getLogger("pjb_client");

    private static final ClientRuntime RUNTIME = new ClientRuntime();
    private static final CapabilityRegistry CAPABILITY_REGISTRY = new CapabilityRegistry();
    private static final PermissionManager PERMISSION_MANAGER = new PermissionManager();
    private static CommandContext COMMAND_CONTEXT;
    private static SandboxManager SANDBOX_MANAGER;

    private static ClientPacketRouter packetRouter;
    private static ClientNetworkBridge networkBridge;

    @Override
    public void onInitializeClient() {
        LOGGER.info("PyJavaBridge Client Mod initializing (JS/WASM sandbox)");
        DeveloperConfig.load();
        com.pyjavabridge.client.net.ServerStatusCache.load();
        ClientPermissionStore.load();
        ClientServerSettings.load();
        com.pyjavabridge.client.net.ClientScriptCache.load();
        com.pyjavabridge.client.net.ClientResourceCache.load();
        COMMAND_CONTEXT = new CommandContext(RUNTIME, CAPABILITY_REGISTRY);
        SANDBOX_MANAGER = new SandboxManager(RUNTIME, CAPABILITY_REGISTRY, COMMAND_CONTEXT, PERMISSION_MANAGER);
        RUNTIME.setSandboxManager(SANDBOX_MANAGER);
        registerCapabilities();
        packetRouter = new ClientPacketRouter(CAPABILITY_REGISTRY, COMMAND_CONTEXT, PERMISSION_MANAGER, SANDBOX_MANAGER);
        networkBridge = new ClientNetworkBridge(packetRouter, RUNTIME);
        networkBridge.initialize();
        RUNTIME.setPacketRouter(packetRouter);
        RUNTIME.setClientNetworkBridge(networkBridge);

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
            try {
                dispatcher.register(literal("pjb")
                    .then(argument("cmd", com.mojang.brigadier.arguments.StringArgumentType.greedyString()).executes(ctx -> {
                        String full = com.mojang.brigadier.arguments.StringArgumentType.getString(ctx, "cmd");
                        String[] parts = full == null ? new String[0] : full.trim().split("\\s+");
                        String name = parts.length > 0 ? parts[0] : "";
                        List<String> args = new ArrayList<>();
                        for (int i = 1; i < parts.length; i++) args.add(parts[i]);
                        try { RUNTIME.dispatchCommandEvent(name, args, full); } catch (Throwable ignored) {}
                        return 1;
                    }))
                );
            } catch (Throwable ignored) {}
        });

        HudRenderCallback.EVENT.register((drawContext, tickDelta) -> RUNTIME.renderHud(drawContext, tickDelta));
        ClientTickEvents.END_CLIENT_TICK.register(RUNTIME::tick);
        com.pyjavabridge.client.net.ServerListTestHook.register();
        net.fabricmc.fabric.api.client.screen.v1.ScreenEvents.AFTER_INIT.register((client, screen, width, height) -> {
            if (!(screen instanceof net.minecraft.client.gui.screen.multiplayer.AddServerScreen add)) return;
            net.minecraft.client.network.ServerInfo entry =
                    ((com.pyjavabridge.client.mixin.AddServerScreenAccessor) add).pjb$getServer();
            if (entry == null) return;
            net.fabricmc.fabric.api.client.screen.v1.Screens.getButtons(screen).add(
                    net.minecraft.client.gui.widget.ButtonWidget.builder(
                            net.minecraft.text.Text.literal("Permissions"),
                            button -> client.setScreen(new com.pyjavabridge.client.gui.ServerPermissionsScreen(screen, entry)))
                            .dimensions(width / 2 - 100, height - 52, 200, 20).build());
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            try { SANDBOX_MANAGER.destroyAll(); } catch (Throwable ignored) {}
            PERMISSION_MANAGER.clear();
            RUNTIME.onDisconnect();
        });

        LOGGER.info("PJB client mod initialized (JS/WASM sandbox).");
    }

    private static void registerCapabilities() {
        CAPABILITY_REGISTRY.register("audio.play", capabilities.audio::play);
        CAPABILITY_REGISTRY.register("audio.stop", capabilities.audio::stop);
        CAPABILITY_REGISTRY.register("microphone.start", capabilities.microphone::start);
        CAPABILITY_REGISTRY.register("microphone.stop", capabilities.microphone::stop);
        CAPABILITY_REGISTRY.register("microphone.set_mute", capabilities.microphone::set_mute);
        CAPABILITY_REGISTRY.register("microphone.get_state", capabilities.microphone::get_state);
        CAPABILITY_REGISTRY.register("microphone.level.subscribe", capabilities.microphone::level_subscribe);
        CAPABILITY_REGISTRY.register("microphone.level.unsubscribe", capabilities.microphone::level_unsubscribe);
        CAPABILITY_REGISTRY.register("microphone.vad.set", capabilities.microphone::vad_set);
        CAPABILITY_REGISTRY.register("audio.stream.start", capabilities.audio_stream::start);
        CAPABILITY_REGISTRY.register("audio.stream.stop", capabilities.audio_stream::stop);
        CAPABILITY_REGISTRY.register("audio.stream.set_volume", capabilities.audio_stream::set_volume);
        CAPABILITY_REGISTRY.register("audio.stream.pause", capabilities.audio_stream::pause);
        CAPABILITY_REGISTRY.register("audio.stream.resume", capabilities.audio_stream::resume);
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
        CAPABILITY_REGISTRY.register("events.mouse.move", capabilities.events::mousemove);
        CAPABILITY_REGISTRY.register("events.mouse.button", capabilities.events::mousebutton);
        CAPABILITY_REGISTRY.register("keybinds.register", capabilities.keybinds::register);
        CAPABILITY_REGISTRY.register("keybinds.unregister", capabilities.keybinds::unregister);
        CAPABILITY_REGISTRY.register("raycast.cast", capabilities.raycast::cast);
        CAPABILITY_REGISTRY.register("entities.list", capabilities.entities::list);
        CAPABILITY_REGISTRY.register("entities.query", capabilities.entities::query);
        CAPABILITY_REGISTRY.register("particles.spawn", capabilities.particles::spawn);
        CAPABILITY_REGISTRY.register("metrics.get", capabilities.metrics::get);
        CAPABILITY_REGISTRY.register("event.subscriptions.on", capabilities.event.subscriptions::on);
        CAPABILITY_REGISTRY.register("event.subscriptions.off", capabilities.event.subscriptions::off);
        CAPABILITY_REGISTRY.register("script.control.start", capabilities.script.control::start);
        CAPABILITY_REGISTRY.register("script.control.stop", capabilities.script.control::stop);
        CAPABILITY_REGISTRY.register("script.control.reload", capabilities.script.control::reload);
        CAPABILITY_REGISTRY.register("network.custom.send", capabilities.network.custom::send);
        CAPABILITY_REGISTRY.register("ui.create", capabilities.ui::create);
        CAPABILITY_REGISTRY.register("ui.open", capabilities.ui::open);
        CAPABILITY_REGISTRY.register("ui.close", capabilities.ui::close);
        CAPABILITY_REGISTRY.register("ui.destroy", capabilities.ui::destroy);
        CAPABILITY_REGISTRY.register("texture.upload", capabilities.texture::upload);
        CAPABILITY_REGISTRY.register("texture.destroy", capabilities.texture::destroy);
        CAPABILITY_REGISTRY.register("texture.atlas.create", capabilities.texture::atlas_create);
        CAPABILITY_REGISTRY.register("animate.start", capabilities.animate::start);
        CAPABILITY_REGISTRY.register("animate.stop", capabilities.animate::stop);
        CAPABILITY_REGISTRY.register("events.network.custom_recv", capabilities.events_modules.network::custom_recv);
        CAPABILITY_REGISTRY.register("resources.fetch", (context, args) -> {
            String name = args.get("name") == null ? "" : String.valueOf(args.get("name"));
            String server = RUNTIME.getServerId() == null ? "" : RUNTIME.getServerId();
            com.pyjavabridge.client.net.ClientResourceCache.Entry entry =
                    com.pyjavabridge.client.net.ClientResourceCache.get(server, name);
            if (entry == null) return context.fail("Resource not found: " + name, "RESOURCE_NOT_FOUND");
            return ClientRuntime.ok(Map.of("name", entry.name(), "hash", entry.hash(),
                    "content_type", entry.contentType(), "data", entry.dataBase64()));
        });
        CAPABILITY_REGISTRY.register("chat.send.client", capabilities.chat::send_client);
        CAPABILITY_REGISTRY.register("chat.send", capabilities.chat::send);
        CAPABILITY_REGISTRY.register("voice.subscribe", capabilities.voice::subscribe);
        CAPABILITY_REGISTRY.register("voice.unsubscribe", capabilities.voice::unsubscribe);
        CAPABILITY_REGISTRY.register("client.pref.set", capabilities.client_pref::set);
        CAPABILITY_REGISTRY.register("client.pref.get", capabilities.client_pref::get);
        CAPABILITY_REGISTRY.register("ui.prompt.confirm", capabilities.ui::prompt_confirm);
    }

    public static ClientPacketRouter packetRouter() { return packetRouter; }
    public static ClientNetworkBridge networkBridge() { return networkBridge; }

    public static void rememberPermissions(java.util.List<String> capabilities) {
        String serverId = RUNTIME.getServerId();
        ClientPermissionStore.remember(serverId, capabilities);
    }

    public static void sendPermissionDecision(int requestId, boolean allowed, boolean remember) {
        handleClientPermissionDecision(requestId, allowed, remember);
    }
    public static ClientRuntime runtime() { return RUNTIME; }
    public static SandboxManager sandboxManager() { return SANDBOX_MANAGER; }
    public static PermissionManager permissionManager() { return PERMISSION_MANAGER; }

    /** Test-mode flag: enabled only via env PJB_TEST_MODE / system property
     *  pjb.testMode. Never active in normal gameplay. */
    public static final boolean TEST_MODE = Boolean.getBoolean("pjb.testMode")
            || "1".equals(System.getenv().getOrDefault("PJB_TEST_MODE", ""))
            || "true".equalsIgnoreCase(System.getenv().getOrDefault("PJB_TEST_MODE", ""));

    /** Test-only: send a permission decision to the server without a UI prompt. */
    public static void sendPermissionDecision(int requestId, boolean allowed, List<String> granted) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("status", "ok");
        body.put("allowed", allowed);
        body.put("remember", false);
        body.put("granted_capabilities", allowed ? granted : List.of());
        try {
            byte[] out = FrameCodec.encode(PacketTypes.PERMISSION_DECISION, 0, requestId, body);
            ClientNetworkBridge.sendRaw(out);
        } catch (IOException ex) {
            LOGGER.error("Failed to encode/send permission decision", ex);
        }
    }

    private static void handleClientPermissionDecision(int requestId, boolean allowed) {
        handleClientPermissionDecision(requestId, allowed, false);
    }

    private static void handleClientPermissionDecision(int requestId, boolean allowed, boolean remember) {
        List<String> caps = RUNTIME.consumePermissionPromptForDecision(requestId, allowed, remember);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("status", "ok");
        body.put("allowed", allowed);
        body.put("remember", remember);
        body.put("granted_capabilities", allowed ? caps : List.of());
        try {
            byte[] out = FrameCodec.encode(PacketTypes.PERMISSION_DECISION, 0, requestId, body);
            ClientNetworkBridge.sendRaw(out);
        } catch (IOException ex) {
            LOGGER.error("Failed to encode/send permission decision", ex);
        }
    }
}
