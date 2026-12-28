package com.example.breachable;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Client -> Server packet for firing or reloading the M99-HE Breaching Sniper. */
public record BreachSniperActionPayload(String action) implements CustomPacketPayload {
    public static final CustomPacketPayload.Type<BreachSniperActionPayload> TYPE =
            new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "breach_sniper_action"));

    public static final StreamCodec<FriendlyByteBuf, BreachSniperActionPayload> STREAM_CODEC =
            StreamCodec.of(
                    (buf, p) -> buf.writeUtf(p.action, 24),
                    buf -> new BreachSniperActionPayload(buf.readUtf(24))
            );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
