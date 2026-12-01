package com.pyjavabridge.client.mixin;

import com.pyjavabridge.client.ClientDiagnostics;
import com.pyjavabridge.client.DeveloperConfig;
import com.pyjavabridge.client.net.ClientTcpTransport;
import com.pyjavabridge.client.net.ServerStatusCache;
import com.pyjavabridge.client.net.ServerStatusProbe;
import net.minecraft.client.network.MultiplayerServerListPinger;
import net.minecraft.client.network.ServerInfo;
import net.minecraft.network.NetworkingBackend;
import net.minecraft.text.Text;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Refreshes the proto-v2 availability cache when the user refreshes the server
 * list. CLOSED/INCOMPATIBLE entries respect their negative TTL, so this never
 * probes a closed TCP port on every refresh.
 */
@Mixin(MultiplayerServerListPinger.class)
public class ServerListPingerMixin {
    @Shadow public String name;
    @Shadow public String address;
    @Shadow public long ping;
    @Shadow public int protocolVersion;
    @Shadow public Text version;
    @Shadow public Text label;
    @Shadow private byte[] favicon;

    @Inject(method = "add", at = @At("HEAD"), cancellable = true, require = 0)
    private void pjbProbeServerEntry(ServerInfo entry, Runnable saver, Runnable pingCallback,
            NetworkingBackend backend, CallbackInfo ci) {
        if (entry == null || entry.address == null || entry.address.isBlank()) return;
        String host = ClientTcpTransport.hostOf(entry.address);
        int port = ClientTcpTransport.portOf(entry.address);
        String key = ServerStatusCache.key(host, port);
        ServerStatusCache.Entry cached = ServerStatusCache.get(key);
        if (cached != null && cached.state() == ServerStatusCache.State.SUPPORTED) {
            java.util.Map<String, Object> body = ServerStatusProbe.StatusHolder.get();
            if (body.get("_address") instanceof String bodyKey && bodyKey.equals(key)) {
                java.util.List<String> lines = com.pyjavabridge.client.net.ServerListStatusRenderer.motdLines(body);
                if (!lines.isEmpty()) entry.label = Text.literal(String.join("\n", lines));
                Object protocol = body.get("protocol");
                if (protocol instanceof Number number) entry.protocolVersion = number.intValue();
                entry.version = Text.literal("PJB");
                entry.ping = 1L;
                byte[] icon = com.pyjavabridge.client.net.ServerListStatusRenderer.favicon(body);
                if (icon != null) favicon = icon;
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
}
