package com.example.breachable;

import net.minecraft.core.Direction;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.UUID;

/**
 * Server -> Client sync of active R6 Wall Reinforcement or Door/Window Barricade deployment.
 * Locks the operator cleanly in front of the wall/frame and drives full-scale on-wall 3D visuals.
 */
public record DeployLockPayload(
        UUID deployerUuid,
        boolean active,
        byte mode,
        Direction frontFace,
        int minX,
        int minY,
        int minZ,
        int maxX,
        int maxY,
        int maxZ,
        int elapsedTicks,
        int totalTicks
) implements CustomPacketPayload {

    public static final byte MODE_NONE             = 0;
    public static final byte MODE_REINFORCE        = 1;
    public static final byte MODE_BARRICADE_WOOD   = 2;
    public static final byte MODE_BARRICADE_CASTLE = 3;

    public static final CustomPacketPayload.Type<DeployLockPayload> TYPE =
            new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "deploy_lock"));

    public static final StreamCodec<FriendlyByteBuf, DeployLockPayload> STREAM_CODEC =
            StreamCodec.of(DeployLockPayload::write, DeployLockPayload::read);

    public static DeployLockPayload inactive(UUID deployerUuid) {
        return new DeployLockPayload(deployerUuid, false, MODE_NONE, Direction.NORTH, 0, 0, 0, 0, 0, 0, 0, 1);
    }

    public static void broadcast(ServerLevel level, DeployLockPayload payload) {
        Vec3 center = new Vec3(
                (payload.minX + payload.maxX + 1.0) * 0.5,
                (payload.minY + payload.maxY + 1.0) * 0.5,
                (payload.minZ + payload.maxZ + 1.0) * 0.5
        );
        for (ServerPlayer sp : level.players()) {
            if (sp.getUUID().equals(payload.deployerUuid) || sp.position().distanceToSqr(center) <= 48.0 * 48.0) {
                PacketDistributor.sendToPlayer(sp, payload);
            }
        }
    }

    private static void write(FriendlyByteBuf buf, DeployLockPayload p) {
        buf.writeUUID(p.deployerUuid);
        buf.writeBoolean(p.active);
        buf.writeByte(p.mode);
        buf.writeVarInt(p.frontFace.get3DDataValue());
        buf.writeInt(p.minX);
        buf.writeInt(p.minY);
        buf.writeInt(p.minZ);
        buf.writeInt(p.maxX);
        buf.writeInt(p.maxY);
        buf.writeInt(p.maxZ);
        buf.writeVarInt(Math.max(0, p.elapsedTicks));
        buf.writeVarInt(Math.max(1, p.totalTicks));
    }

    private static DeployLockPayload read(FriendlyByteBuf buf) {
        return new DeployLockPayload(
                buf.readUUID(),
                buf.readBoolean(),
                buf.readByte(),
                Direction.from3DDataValue(buf.readVarInt()),
                buf.readInt(),
                buf.readInt(),
                buf.readInt(),
                buf.readInt(),
                buf.readInt(),
                buf.readInt(),
                buf.readVarInt(),
                buf.readVarInt()
        );
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
