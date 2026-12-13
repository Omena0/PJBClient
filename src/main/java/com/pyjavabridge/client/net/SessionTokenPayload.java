package com.pyjavabridge.client.net;

import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.codec.PacketCodecs;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;

/**
 * Empty token requests travel client-to-server over the authenticated Minecraft
 * connection; non-empty tokens are server-to-client responses.
 */
public record SessionTokenPayload(String token) implements CustomPayload {
    public static final Identifier CHANNEL = Identifier.of("pyjavabridge", "session");
    public static final Id<SessionTokenPayload> ID = new Id<>(CHANNEL);
    public static final PacketCodec<RegistryByteBuf, SessionTokenPayload> CODEC = PacketCodec.tuple(
            PacketCodecs.STRING,
            SessionTokenPayload::token,
            SessionTokenPayload::new
    );

    @Override
    public Id<? extends CustomPayload> getId() {
        return ID;
    }
}
