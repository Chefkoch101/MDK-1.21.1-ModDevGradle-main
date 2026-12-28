package com.example.breachable;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Client -> Server packet sent when a Jackal visor wearer finishes scanning an enemy footprint. */
public record FootprintScanActionPayload(
        double targetX,
        double targetY,
        double targetZ
) implements CustomPacketPayload {
    public static final CustomPacketPayload.Type<FootprintScanActionPayload> TYPE =
            new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "footprint_scan_action"));

    public static final StreamCodec<FriendlyByteBuf, FootprintScanActionPayload> STREAM_CODEC =
            StreamCodec.of(
                    (buf, p) -> {
                        buf.writeDouble(p.targetX);
                        buf.writeDouble(p.targetY);
                        buf.writeDouble(p.targetZ);
                    },
                    buf -> new FootprintScanActionPayload(
                            buf.readDouble(),
                            buf.readDouble(),
                            buf.readDouble()
                    )
            );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
