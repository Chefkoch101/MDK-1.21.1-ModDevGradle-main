package com.example.breachable;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Client -> Server packet for tactical match GUI actions. */
public record MatchActionPayload(
        String action,
        String arg1,
        String arg2
) implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<MatchActionPayload> TYPE =
            new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "match_action"));

    public static final StreamCodec<FriendlyByteBuf, MatchActionPayload> STREAM_CODEC =
            StreamCodec.of(MatchActionPayload::write, MatchActionPayload::read);

    private static void write(FriendlyByteBuf buf, MatchActionPayload p) {
        buf.writeUtf(p.action, 48);
        buf.writeUtf(p.arg1, 64);
        buf.writeUtf(p.arg2, 64);
    }

    private static MatchActionPayload read(FriendlyByteBuf buf) {
        return new MatchActionPayload(
                buf.readUtf(48),
                buf.readUtf(64),
                buf.readUtf(64)
        );
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
