package com.example.breachable;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * Server -> Client telemetry for the Regicide Gambit Link (DEF King Hard-Counter, Wave 28a).
 * Syncs both Regicide's own lock/sacrifice HUD and the targeted victim's incoming warning + sacrifice beacon.
 */
public record RegicideSyncPayload(
        int ownState,              // 0=IDLE, 1=LOCKING, 2=LOCKED, 3=SACRIFICING
        String targetName,
        float lockProgress,        // 0..1
        int sacrificeRemTicks,
        int sacrificeMaxTicks,
        boolean targetIsKing,
        boolean throughMira,
        boolean lockSpentThisRound,
        boolean beingLockedByEnemy,
        float enemyLockProgress,
        boolean lockedByEnemy,
        boolean enemySacrificing,
        int enemySacrificeRemTicks,
        int enemySacrificeMaxTicks,
        String enemyRegicideName,
        boolean hasBeacon,
        double beaconX,
        double beaconY,
        double beaconZ
) implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<RegicideSyncPayload> TYPE =
            new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "regicide_sync"));

    public static final StreamCodec<FriendlyByteBuf, RegicideSyncPayload> STREAM_CODEC =
            StreamCodec.of(RegicideSyncPayload::write, RegicideSyncPayload::read);

    public static RegicideSyncPayload empty() {
        return new RegicideSyncPayload(
                0, "", 0.0F, 0, 1, false, false, false,
                false, 0.0F, false, false, 0, 1, "",
                false, 0.0, 0.0, 0.0
        );
    }

    public boolean isAnyActive() {
        return ownState != 0 || beingLockedByEnemy || lockedByEnemy || enemySacrificing || hasBeacon;
    }

    private static void write(FriendlyByteBuf buf, RegicideSyncPayload p) {
        buf.writeVarInt(p.ownState);
        buf.writeUtf(p.targetName, 48);
        buf.writeFloat(p.lockProgress);
        buf.writeVarInt(p.sacrificeRemTicks);
        buf.writeVarInt(Math.max(1, p.sacrificeMaxTicks));
        buf.writeBoolean(p.targetIsKing);
        buf.writeBoolean(p.throughMira);
        buf.writeBoolean(p.lockSpentThisRound);
        buf.writeBoolean(p.beingLockedByEnemy);
        buf.writeFloat(p.enemyLockProgress);
        buf.writeBoolean(p.lockedByEnemy);
        buf.writeBoolean(p.enemySacrificing);
        buf.writeVarInt(p.enemySacrificeRemTicks);
        buf.writeVarInt(Math.max(1, p.enemySacrificeMaxTicks));
        buf.writeUtf(p.enemyRegicideName, 48);
        buf.writeBoolean(p.hasBeacon);
        if (p.hasBeacon) {
            buf.writeDouble(p.beaconX);
            buf.writeDouble(p.beaconY);
            buf.writeDouble(p.beaconZ);
        }
    }

    private static RegicideSyncPayload read(FriendlyByteBuf buf) {
        int ownState = buf.readVarInt();
        String targetName = buf.readUtf(48);
        float lockProgress = buf.readFloat();
        int sacRem = buf.readVarInt();
        int sacMax = Math.max(1, buf.readVarInt());
        boolean targetIsKing = buf.readBoolean();
        boolean throughMira = buf.readBoolean();
        boolean spent = buf.readBoolean();
        boolean beingLocked = buf.readBoolean();
        float enemyLockProg = buf.readFloat();
        boolean lockedBy = buf.readBoolean();
        boolean enemySac = buf.readBoolean();
        int enemySacRem = buf.readVarInt();
        int enemySacMax = Math.max(1, buf.readVarInt());
        String enemyName = buf.readUtf(48);
        boolean hasBeacon = buf.readBoolean();
        double bx = 0.0, by = 0.0, bz = 0.0;
        if (hasBeacon) {
            bx = buf.readDouble();
            by = buf.readDouble();
            bz = buf.readDouble();
        }
        return new RegicideSyncPayload(
                ownState, targetName, lockProgress, sacRem, sacMax,
                targetIsKing, throughMira, spent,
                beingLocked, enemyLockProg, lockedBy, enemySac, enemySacRem, enemySacMax, enemyName,
                hasBeacon, bx, by, bz
        );
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
