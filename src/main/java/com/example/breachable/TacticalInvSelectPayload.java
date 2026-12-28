package com.example.breachable;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Client -> Server packet selecting any virtual slot index (0..N-1) on the unlimited Tactical Hotbar. */
public record TacticalInvSelectPayload(int virtualIndex) implements CustomPacketPayload {
    public static final CustomPacketPayload.Type<TacticalInvSelectPayload> TYPE =
            new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "tactical_inv_select"));

    public static final StreamCodec<FriendlyByteBuf, TacticalInvSelectPayload> STREAM_CODEC =
            StreamCodec.of(
                    (buf, p) -> buf.writeVarInt(p.virtualIndex),
                    buf -> new TacticalInvSelectPayload(buf.readVarInt())
            );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
