package com.example.breachable;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;

/**
 * Server -> Client telemetry packet for the Seismic Motion Scanner.
 * - phase: 0 = IDLE (lingering markers only), 1 = WARNING_COUNTDOWN, 2 = ACTIVE_WAVE
 * - pings: populated strictly for the scanning team (never sent to targets)
 */
public record MotionScannerSyncPayload(
        boolean active,
        int phase,
        boolean isEnemyTarget,
        boolean shieldedByJammer,
        int ticksRemaining,
        int totalTicks,
        List<Ping> pings
) implements CustomPacketPayload {

    public record Ping(
            double x,
            double y,
            double z,
            String targetName,
            String kitName,
            int remainingTicks,
            int maxTicks
    ) {}

    public static final CustomPacketPayload.Type<MotionScannerSyncPayload> TYPE =
            new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "motion_scanner_sync"));

    public static final StreamCodec<FriendlyByteBuf, MotionScannerSyncPayload> STREAM_CODEC =
            StreamCodec.of(MotionScannerSyncPayload::write, MotionScannerSyncPayload::read);

    public static MotionScannerSyncPayload inactive() {
        return new MotionScannerSyncPayload(false, 0, false, false, 0, 1, List.of());
    }

    private static void write(FriendlyByteBuf buf, MotionScannerSyncPayload p) {
        buf.writeBoolean(p.active);
        buf.writeByte(p.phase);
        buf.writeBoolean(p.isEnemyTarget);
        buf.writeBoolean(p.shieldedByJammer);
        buf.writeVarInt(p.ticksRemaining);
        buf.writeVarInt(p.totalTicks);
        buf.writeVarInt(p.pings.size());
        for (Ping pg : p.pings) {
            buf.writeDouble(pg.x);
            buf.writeDouble(pg.y);
            buf.writeDouble(pg.z);
            buf.writeUtf(pg.targetName, 48);
            buf.writeUtf(pg.kitName, 48);
            buf.writeVarInt(pg.remainingTicks);
            buf.writeVarInt(pg.maxTicks);
        }
    }

    private static MotionScannerSyncPayload read(FriendlyByteBuf buf) {
        boolean active = buf.readBoolean();
        int phase = buf.readByte();
        boolean isEnemy = buf.readBoolean();
        boolean shielded = buf.readBoolean();
        int rem = buf.readVarInt();
        int tot = buf.readVarInt();
        int count = Math.min(buf.readVarInt(), 32);
        List<Ping> list = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            list.add(new Ping(
                    buf.readDouble(),
                    buf.readDouble(),
                    buf.readDouble(),
                    buf.readUtf(48),
                    buf.readUtf(48),
                    buf.readVarInt(),
                    buf.readVarInt()
            ));
        }
        return new MotionScannerSyncPayload(active, phase, isEnemy, shielded, rem, tot, list);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
