package com.example.breachable;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Client -> Server movement/action input packet for active recon drones. */
public record DroneControlPayload(
        int droneEntityId,
        float forward,
        float strafe,
        float yaw,
        float pitch,
        boolean jump,
        boolean scan,
        boolean cycleNext,
        boolean exit
) implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<DroneControlPayload> TYPE =
            new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "drone_control"));

    public static final StreamCodec<FriendlyByteBuf, DroneControlPayload> STREAM_CODEC =
            StreamCodec.of(DroneControlPayload::write, DroneControlPayload::read);

    private static void write(FriendlyByteBuf buf, DroneControlPayload p) {
        buf.writeVarInt(p.droneEntityId);
        buf.writeFloat(p.forward);
        buf.writeFloat(p.strafe);
        buf.writeFloat(p.yaw);
        buf.writeFloat(p.pitch);
        buf.writeBoolean(p.jump);
        buf.writeBoolean(p.scan);
        buf.writeBoolean(p.cycleNext);
        buf.writeBoolean(p.exit);
    }

    private static DroneControlPayload read(FriendlyByteBuf buf) {
        return new DroneControlPayload(
                buf.readVarInt(),
                buf.readFloat(),
                buf.readFloat(),
                buf.readFloat(),
                buf.readFloat(),
                buf.readBoolean(),
                buf.readBoolean(),
                buf.readBoolean(),
                buf.readBoolean()
        );
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
