package com.pyjavabridge.client.mixin;

import com.pyjavabridge.client.net.ServerListBackgrounds;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.multiplayer.MultiplayerServerListWidget;
import net.minecraft.client.network.ServerInfo;
import net.minecraft.util.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Draws a proto-v2 full-item background behind the vanilla server-list entry. */
@Mixin(MultiplayerServerListWidget.ServerEntry.class)
public abstract class ServerEntryBackgroundMixin {
    private static final int ICON_SIZE = 32;

    @Shadow private ServerInfo server;
    @Shadow public abstract int getX();
    @Shadow public abstract int getY();
    @Shadow public abstract int getWidth();
    @Shadow public abstract int getHeight();

    @Inject(method = "draw(Lnet/minecraft/client/gui/DrawContext;IILnet/minecraft/util/Identifier;)V",
            at = @At("HEAD"), require = 0)
    private void pjbDrawBackground(DrawContext context, int x, int y, Identifier textureId, CallbackInfo ci) {
        if (server == null) return;
        ServerListBackgrounds.draw(context, server.address, getX(), getY(), getWidth(), getHeight());
    }

    @Inject(method = "draw(Lnet/minecraft/client/gui/DrawContext;IILnet/minecraft/util/Identifier;)V",
            at = @At("RETURN"), require = 0)
    private void pjbDrawIcon(DrawContext context, int x, int y, Identifier textureId, CallbackInfo ci) {
        if (server == null) return;
        ServerListBackgrounds.drawIcon(context, server.address, x, y, ICON_SIZE);
    }
}
