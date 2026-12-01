package com.pyjavabridge.client.mixin;

import net.minecraft.client.network.ServerInfo;
import net.minecraft.text.Text;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(ServerInfo.class)
public interface ServerInfoAccessor {
    @Accessor("label") void pjb$setLabel(Text label);
    @Accessor("version") void pjb$setVersion(Text version);
    @Accessor("ping") void pjb$setPing(long ping);
    @Accessor("protocolVersion") void pjb$setProtocolVersion(int protocolVersion);
    @Accessor("favicon") void pjb$setFavicon(byte[] favicon);
}
