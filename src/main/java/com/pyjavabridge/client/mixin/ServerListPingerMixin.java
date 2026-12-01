package com.pyjavabridge.client.mixin;

import com.pyjavabridge.client.ClientDiagnostics;
import com.pyjavabridge.client.DeveloperConfig;
import com.pyjavabridge.client.net.ClientTcpTransport;
import com.pyjavabridge.client.net.ServerListStatusRenderer;
import com.pyjavabridge.client.net.ServerStatusCache;
import com.pyjavabridge.client.net.ServerStatusProbe;
import net.minecraft.client.network.MultiplayerServerListPinger;
import net.minecraft.client.network.ServerInfo;
import net.minecraft.network.NetworkingBackend;
import net.minecraft.text.Text;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;
import java.util.Map;

/** Replaces the vanilla server-list ping when a cached proto-v2 status exists. */
@Mixin(MultiplayerServerListPinger.class)
public class ServerListPingerMixin {
    private static final java.util.Set<String> IN_FLIGHT = java.util.concurrent.ConcurrentHashMap.newKeySet();

    @Inject(method = "add", at = @At("HEAD"), cancellable = true, require = 0)
    private void pjbProbeServerEntry(ServerInfo entry, Runnable saver, Runnable pingCallback,
            NetworkingBackend backend, CallbackInfo ci) {
        if (entry == null || entry.address == null || entry.address.isBlank()) return;
        String host = ClientTcpTransport.hostOf(entry.address);
        int port = ClientTcpTransport.portOf(entry.address);
        String key = ServerStatusCache.key(host, port);
        if (com.pyjavabridge.client.ClientServerSettings.isDisabled(key)) return;
        ServerStatusCache.Entry cached = ServerStatusCache.get(key);
        Map<String, Object> body = ServerStatusProbe.StatusHolder.get();
        boolean haveBody = body.get("_address") instanceof String bodyKey && bodyKey.equals(key);
        if (cached != null && cached.state() == ServerStatusCache.State.SUPPORTED && haveBody) {
            apply(entry, body);
            if (pingCallback != null) pingCallback.run();
            ClientDiagnostics.debug("server-list using proto-v2 status for " + key);
            ci.cancel();
            return;
        }
        // Never block the render thread on a probe. Unknown or stale servers keep
        // the vanilla ping; a supported answer updates this entry when it arrives.
        if (cached == null || cached.state() == ServerStatusCache.State.SUPPORTED) {
            probeAsync(entry, host, port, key);
        }
    }

    private static void probeAsync(ServerInfo entry, String host, int port, String key) {
        if (!IN_FLIGHT.add(key)) return;
        ServerStatusProbe.probe(host, port, DeveloperConfig.statusProbeTimeoutMs(),
                DeveloperConfig.statusPositiveTtlSeconds(), DeveloperConfig.statusNegativeTtlSeconds())
                .whenComplete((result, error) -> {
                    IN_FLIGHT.remove(key);
                    if (error != null || result == null || result.state() != ServerStatusCache.State.SUPPORTED) return;
                    Map<String, Object> fresh = ServerStatusProbe.StatusHolder.get();
                    if (!(fresh.get("_address") instanceof String bodyKey) || !bodyKey.equals(key)) return;
                    net.minecraft.client.MinecraftClient.getInstance().execute(() -> apply(entry, fresh));
                });
    }

    private static void apply(ServerInfo entry, Map<String, Object> body) {
        ServerInfoAccessor accessor = (ServerInfoAccessor) entry;
        accessor.pjb$setLabel(ServerListStatusRenderer.motdText(body));
        com.pyjavabridge.client.net.ServerListBackgrounds.put(entry.address, ServerListStatusRenderer.background(body));
        // TCP protocol v2 is not the Minecraft protocol. Keep the client's
        // real game protocol so the entry is not marked incompatible.
        accessor.pjb$setProtocolVersion(net.minecraft.SharedConstants.getGameVersion().protocolVersion());
        accessor.pjb$setVersion(Text.literal("PJB"));
        accessor.pjb$setPing(1L);
        com.pyjavabridge.client.net.ServerListBackgrounds.putIcon(entry.address, ServerListStatusRenderer.favicon(body));
        com.pyjavabridge.client.net.ServerListStatusTracker.markApplied(entry.address);
    }
}
