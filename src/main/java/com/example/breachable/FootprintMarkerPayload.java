package com.example.breachable;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * Server -> Client static ping marker emitted by a completed Jackal footprint scan.
 * Shows the scanned enemy's exact location AT THE MOMENT OF SCAN + revealed Operator Kit name.
 */
public record FootprintMarkerPayload(
        double x,
        double y,
        double z,
        String targetName,
        String kitName,
        int durationTicks,
        boolean fromTeammate
) implements CustomPacketPayload {
    public static final CustomPacketPayload.Type<FootprintMarkerPayload> TYPE =
            new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "footprint_marker"));

    public static final StreamCodec<FriendlyByteBuf, FootprintMarkerPayload> STREAM_CODEC =
            StreamCodec.of(
                    (buf, p) -> {
                        buf.writeDouble(p.x);
                        buf.writeDouble(p.y);
                        buf.writeDouble(p.z);
                        buf.writeUtf(p.targetName, 48);
                        buf.writeUtf(p.kitName, 48);
                        buf.writeVarInt(p.durationTicks);
                        buf.writeBoolean(p.fromTeammate);
                    },
                    buf -> new FootprintMarkerPayload(
                            buf.readDouble(),
                            buf.readDouble(),
                            buf.readDouble(),
                            buf.readUtf(48),
                            buf.readUtf(48),
                            buf.readVarInt(),
                            buf.readBoolean()
                    )
            );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
