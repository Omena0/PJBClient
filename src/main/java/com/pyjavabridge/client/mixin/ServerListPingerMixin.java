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
        ServerStatusCache.Entry cached = ServerStatusCache.get(key);
        if (cached != null && cached.state() == ServerStatusCache.State.SUPPORTED) {
            Map<String, Object> body = ServerStatusProbe.StatusHolder.get();
            if (body.get("_address") instanceof String bodyKey && bodyKey.equals(key)) {
                apply(entry, body);
                if (pingCallback != null) pingCallback.run();
                ClientDiagnostics.debug("server-list using proto-v2 status for " + key);
                ci.cancel();
                return;
            }
        }
        if (cached != null) return;
        ClientDiagnostics.debug("server-list refresh probing proto-v2 for " + key);
        ServerStatusProbe.probe(host, port, DeveloperConfig.statusProbeTimeoutMs(),
                DeveloperConfig.statusPositiveTtlSeconds(), DeveloperConfig.statusNegativeTtlSeconds());
    }

    private static void apply(ServerInfo entry, Map<String, Object> body) {
        ServerInfoAccessor accessor = (ServerInfoAccessor) entry;
        List<String> lines = ServerListStatusRenderer.motdLines(body);
        if (!lines.isEmpty()) accessor.pjb$setLabel(Text.literal(String.join("\n", lines)));
        Object protocol = body.get("protocol");
        if (protocol instanceof Number number) accessor.pjb$setProtocolVersion(number.intValue());
        accessor.pjb$setVersion(Text.literal("PJB"));
        accessor.pjb$setPing(1L);
        byte[] icon = ServerListStatusRenderer.favicon(body);
        if (icon != null) accessor.pjb$setFavicon(icon);
    }
}
