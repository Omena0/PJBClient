package com.pyjavabridge.client.mixin;

import com.pyjavabridge.client.net.ServerListBackgrounds;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.multiplayer.MultiplayerServerListWidget;
import net.minecraft.client.network.ServerInfo;
import net.minecraft.util.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Draws proto-v2 entry art around the vanilla server-list entry. Entry geometry and
 * the server are read through public API on the target instance, not via @Shadow,
 * because inherited shadows do not resolve in this mapping set.
 */
@Mixin(MultiplayerServerListWidget.ServerEntry.class)
public abstract class ServerEntryBackgroundMixin {
    private static final int ICON_SIZE = 32;

    @Inject(method = "render(Lnet/minecraft/client/gui/DrawContext;IIZF)V",
            at = @At("HEAD"), require = 0)
    private void pjbDrawBackground(DrawContext context, int mouseX, int mouseY, boolean hovered, float tickDelta, CallbackInfo ci) {
        MultiplayerServerListWidget.ServerEntry self = self();
        ServerInfo server = self.getServer();
        if (server == null) return;
        ServerListBackgrounds.draw(context, server.address, self.getX(), self.getY(), self.getWidth(), self.getHeight());
    }

    @Inject(method = "draw(Lnet/minecraft/client/gui/DrawContext;IILnet/minecraft/util/Identifier;)V",
            at = @At("HEAD"), require = 0, cancellable = true)
    private void pjbDrawIcon(DrawContext context, int x, int y, Identifier textureId, CallbackInfo ci) {
        ServerInfo server = self().getServer();
        if (server == null) return;
        if (ServerListBackgrounds.drawIcon(context, server.address, x, y, ICON_SIZE)) {
            ci.cancel();
        }
    }

    private MultiplayerServerListWidget.ServerEntry self() {
        return (MultiplayerServerListWidget.ServerEntry) (Object) this;
    }
}
