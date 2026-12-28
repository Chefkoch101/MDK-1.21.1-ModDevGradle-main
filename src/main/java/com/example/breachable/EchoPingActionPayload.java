package com.example.breachable;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Client -> Server request to emit an active acoustic Echo-Ping pulse (audible to enemies too!). */
public record EchoPingActionPayload(boolean trigger) implements CustomPacketPayload {
    public static final CustomPacketPayload.Type<EchoPingActionPayload> TYPE =
            new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "echo_ping_action"));

    public static final StreamCodec<FriendlyByteBuf, EchoPingActionPayload> STREAM_CODEC =
            StreamCodec.of((buf, p) -> buf.writeBoolean(p.trigger), buf -> new EchoPingActionPayload(buf.readBoolean()));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
