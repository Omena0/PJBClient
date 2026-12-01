package com.pyjavabridge.client.mixin;

import net.minecraft.client.gui.screen.multiplayer.AddServerScreen;
import net.minecraft.client.network.ServerInfo;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(AddServerScreen.class)
public interface AddServerScreenAccessor {
    @Accessor("server")
    ServerInfo pjb$getServer();
}
