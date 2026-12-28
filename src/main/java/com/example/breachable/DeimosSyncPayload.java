package com.example.breachable;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * Server -> Client live telemetry packet for Deimos (hunter: live 3D marker)
 * and the hunted Defender (victim: periodic counter-ping of Deimos's position).
 */
public record DeimosSyncPayload(
        boolean active,
        boolean isHunter,
        boolean deploying,
        boolean jammed,
        boolean hasMarker,
        double markerX,
        double markerY,
        double markerZ,
        String labelName,
        String labelKit,
        int ticksRemaining,
        int totalTicks
) implements CustomPacketPayload {
    public static final CustomPacketPayload.Type<DeimosSyncPayload> TYPE =
            new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "deimos_sync"));

    public static final StreamCodec<FriendlyByteBuf, DeimosSyncPayload> STREAM_CODEC =
            StreamCodec.of(
                    (buf, p) -> {
                        buf.writeBoolean(p.active);
                        buf.writeBoolean(p.isHunter);
                        buf.writeBoolean(p.deploying);
                        buf.writeBoolean(p.jammed);
                        buf.writeBoolean(p.hasMarker);
                        buf.writeDouble(p.markerX);
                        buf.writeDouble(p.markerY);
                        buf.writeDouble(p.markerZ);
                        buf.writeUtf(p.labelName, 48);
                        buf.writeUtf(p.labelKit, 48);
                        buf.writeVarInt(p.ticksRemaining);
                        buf.writeVarInt(p.totalTicks);
                    },
                    buf -> new DeimosSyncPayload(
                            buf.readBoolean(),
                            buf.readBoolean(),
                            buf.readBoolean(),
                            buf.readBoolean(),
                            buf.readBoolean(),
                            buf.readDouble(),
                            buf.readDouble(),
                            buf.readDouble(),
                            buf.readUtf(48),
                            buf.readUtf(48),
                            buf.readVarInt(),
                            buf.readVarInt()
                    )
            );

    public static DeimosSyncPayload inactive() {
        return new DeimosSyncPayload(false, false, false, false, false, 0, 0, 0, "", "", 0, 1);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
