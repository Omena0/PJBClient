package com.pyjavabridge.client.mixin;

import com.pyjavabridge.client.ClientDiagnostics;
import com.pyjavabridge.client.DeveloperConfig;
import com.pyjavabridge.client.net.ClientTcpTransport;
import com.pyjavabridge.client.net.ServerStatusCache;
import com.pyjavabridge.client.net.ServerStatusProbe;
import net.minecraft.client.network.MultiplayerServerListPinger;
import net.minecraft.client.network.ServerInfo;
import net.minecraft.network.NetworkingBackend;
import org.spongepowered.asm.mixin.Mixin;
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
    @Inject(method = "add", at = @At("HEAD"), require = 0)
    private void pjbProbeServerEntry(ServerInfo entry, Runnable saver, Runnable pingCallback,
            NetworkingBackend backend, CallbackInfo ci) {
        if (entry == null || entry.address == null || entry.address.isBlank()) return;
        String host = ClientTcpTransport.hostOf(entry.address);
        int port = ClientTcpTransport.portOf(entry.address);
        String key = ServerStatusCache.key(host, port);
        if (ServerStatusCache.get(key) != null) return;
        ClientDiagnostics.debug("server-list refresh probing proto-v2 for " + key);
        ServerStatusProbe.probe(host, port, DeveloperConfig.statusProbeTimeoutMs(),
                DeveloperConfig.statusPositiveTtlSeconds(), DeveloperConfig.statusNegativeTtlSeconds());
    }
}
