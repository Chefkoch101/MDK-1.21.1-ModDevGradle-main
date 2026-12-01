package com.example.breachable;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Server -> Client sync for active rappel ropes (local physics + 3D rope rendering for observers). */
public record RappelSyncPayload(
        int playerEntityId,
        boolean active,
        double anchorX,
        double anchorY,
        double anchorZ,
        int wallNormal3D,
        double minY,
        double maxY
) implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<RappelSyncPayload> TYPE =
            new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "rappel_sync"));

    public static final StreamCodec<FriendlyByteBuf, RappelSyncPayload> STREAM_CODEC =
            StreamCodec.of(RappelSyncPayload::write, RappelSyncPayload::read);

    private static void write(FriendlyByteBuf buf, RappelSyncPayload p) {
        buf.writeVarInt(p.playerEntityId);
        buf.writeBoolean(p.active);
        buf.writeDouble(p.anchorX);
        buf.writeDouble(p.anchorY);
        buf.writeDouble(p.anchorZ);
        buf.writeByte(p.wallNormal3D);
        buf.writeDouble(p.minY);
        buf.writeDouble(p.maxY);
    }

    private static RappelSyncPayload read(FriendlyByteBuf buf) {
        return new RappelSyncPayload(
                buf.readVarInt(),
                buf.readBoolean(),
                buf.readDouble(),
                buf.readDouble(),
                buf.readDouble(),
                buf.readByte(),
                buf.readDouble(),
                buf.readDouble()
        );
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
