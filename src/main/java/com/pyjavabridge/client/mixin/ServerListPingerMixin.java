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
        if ((cached == null || (cached.state() == ServerStatusCache.State.SUPPORTED && !haveBody))) {
            // The list refresh is the point where an open proto-v2 server must
            // replace the vanilla ping. Probe now with a strict bound so the
            // first refresh already uses the custom status.
            try {
                ServerStatusProbe.probe(host, port, DeveloperConfig.statusProbeTimeoutMs(),
                        DeveloperConfig.statusPositiveTtlSeconds(), DeveloperConfig.statusNegativeTtlSeconds())
                        .get(DeveloperConfig.statusProbeTimeoutMs() + 500L, java.util.concurrent.TimeUnit.MILLISECONDS);
            } catch (Exception ignored) {
            }
            cached = ServerStatusCache.get(key);
            body = ServerStatusProbe.StatusHolder.get();
            haveBody = body.get("_address") instanceof String bodyKey && bodyKey.equals(key);
        }
        if (cached != null && cached.state() == ServerStatusCache.State.SUPPORTED && haveBody) {
            apply(entry, body);
            if (pingCallback != null) pingCallback.run();
            ClientDiagnostics.debug("server-list using proto-v2 status for " + key);
            ci.cancel();
            return;
        }
        // CLOSED/INCOMPATIBLE (or no status body): let the vanilla pinger run.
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
    }
}
