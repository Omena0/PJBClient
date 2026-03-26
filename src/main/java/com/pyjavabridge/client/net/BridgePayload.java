package com.pyjavabridge.client.net;

import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.codec.PacketCodecs;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;

public record BridgePayload(byte[] data) implements CustomPayload {
    public static final Identifier CHANNEL = Identifier.of("pyjavabridge", "client_mod");
    public static final Id<BridgePayload> ID = new Id<>(CHANNEL);
    public static final PacketCodec<RegistryByteBuf, BridgePayload> CODEC = PacketCodec.tuple(
            PacketCodecs.BYTE_ARRAY,
            BridgePayload::data,
            BridgePayload::new
    );

    @Override
    public Id<? extends CustomPayload> getId() {
        return ID;
    }
}
