package com.example.breachable;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Server -> Client status packet for the active drone camera session and HUD meters. */
public record DroneSessionPayload(
        boolean piloting,
        int droneEntityId,
        boolean jammed,
        float jumpReadyFrac,
        float scanReadyFrac,
        int droneIndex,
        int totalDrones
) implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<DroneSessionPayload> TYPE =
            new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "drone_session"));

    public static final StreamCodec<FriendlyByteBuf, DroneSessionPayload> STREAM_CODEC =
            StreamCodec.of(DroneSessionPayload::write, DroneSessionPayload::read);

    private static void write(FriendlyByteBuf buf, DroneSessionPayload p) {
        buf.writeBoolean(p.piloting);
        buf.writeVarInt(p.droneEntityId);
        buf.writeBoolean(p.jammed);
        buf.writeFloat(p.jumpReadyFrac);
        buf.writeFloat(p.scanReadyFrac);
        buf.writeVarInt(p.droneIndex);
        buf.writeVarInt(p.totalDrones);
    }

    private static DroneSessionPayload read(FriendlyByteBuf buf) {
        return new DroneSessionPayload(
                buf.readBoolean(),
                buf.readVarInt(),
                buf.readBoolean(),
                buf.readFloat(),
                buf.readFloat(),
                buf.readVarInt(),
                buf.readVarInt()
        );
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
