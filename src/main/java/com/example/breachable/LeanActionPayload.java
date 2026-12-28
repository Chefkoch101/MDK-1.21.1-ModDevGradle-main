package com.example.breachable;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Client -> Server packet requesting target lean direction (-1 = Left, 0 = Center, +1 = Right). */
public record LeanActionPayload(int targetLean) implements CustomPacketPayload {
    public static final CustomPacketPayload.Type<LeanActionPayload> TYPE =
            new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "lean_action"));

    public static final StreamCodec<FriendlyByteBuf, LeanActionPayload> STREAM_CODEC =
            StreamCodec.of(
                    (buf, p) -> buf.writeByte(p.targetLean),
                    buf -> new LeanActionPayload(buf.readByte())
            );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
