package com.example.breachable;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Server -> Client sync for the Deadeye Visor (Wave 28b):
 * - Caster lock progress, full-lock state, target UUID & live head world coords for soft head aim-lock.
 * - Victim lock warning state & attacker name for immediate HUD & audio alert.
 * - Dimension-wide subtle crimson targeting lasers (almost transparent red beam).
 */
public record DeadeyeSyncPayload(
        boolean activePistolVisor,
        boolean casterLocked,
        float casterProgress,
        boolean hasTarget,
        UUID targetUuid,
        String targetName,
        double headX, double headY, double headZ,
        boolean isVictim,
        boolean victimLocked,
        float victimProgress,
        String attackerName,
        List<LaserBeam> lasers
) implements CustomPacketPayload {

    public record LaserBeam(
            UUID casterUuid,
            UUID targetUuid,
            double sx, double sy, double sz,
            double ex, double ey, double ez,
            boolean locked
    ) {}

    public static final UUID ZERO_UUID = new UUID(0L, 0L);

    public static final CustomPacketPayload.Type<DeadeyeSyncPayload> TYPE =
            new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "deadeye_sync"));

    public static final StreamCodec<FriendlyByteBuf, DeadeyeSyncPayload> STREAM_CODEC =
            StreamCodec.of(DeadeyeSyncPayload::write, DeadeyeSyncPayload::read);

    public static DeadeyeSyncPayload empty() {
        return new DeadeyeSyncPayload(false, false, 0.0F, false, ZERO_UUID, "", 0, 0, 0, false, false, 0.0F, "", List.of());
    }

    private static void write(FriendlyByteBuf buf, DeadeyeSyncPayload p) {
        buf.writeBoolean(p.activePistolVisor);
        buf.writeBoolean(p.casterLocked);
        buf.writeFloat(p.casterProgress);
        buf.writeBoolean(p.hasTarget);
        buf.writeUUID(p.targetUuid);
        buf.writeUtf(p.targetName, 48);
        buf.writeDouble(p.headX);
        buf.writeDouble(p.headY);
        buf.writeDouble(p.headZ);
        buf.writeBoolean(p.isVictim);
        buf.writeBoolean(p.victimLocked);
        buf.writeFloat(p.victimProgress);
        buf.writeUtf(p.attackerName, 48);
        int n = Math.min(32, p.lasers.size());
        buf.writeVarInt(n);
        for (int i = 0; i < n; i++) {
            LaserBeam l = p.lasers.get(i);
            buf.writeUUID(l.casterUuid);
            buf.writeUUID(l.targetUuid);
            buf.writeDouble(l.sx); buf.writeDouble(l.sy); buf.writeDouble(l.sz);
            buf.writeDouble(l.ex); buf.writeDouble(l.ey); buf.writeDouble(l.ez);
            buf.writeBoolean(l.locked);
        }
    }

    private static DeadeyeSyncPayload read(FriendlyByteBuf buf) {
        boolean active = buf.readBoolean();
        boolean cLock = buf.readBoolean();
        float cProg = buf.readFloat();
        boolean hasT = buf.readBoolean();
        UUID tId = buf.readUUID();
        String tName = buf.readUtf(48);
        double hx = buf.readDouble(), hy = buf.readDouble(), hz = buf.readDouble();
        boolean isV = buf.readBoolean();
        boolean vLock = buf.readBoolean();
        float vProg = buf.readFloat();
        String aName = buf.readUtf(48);
        int n = Math.max(0, Math.min(32, buf.readVarInt()));
        List<LaserBeam> list = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            list.add(new LaserBeam(
                    buf.readUUID(), buf.readUUID(),
                    buf.readDouble(), buf.readDouble(), buf.readDouble(),
                    buf.readDouble(), buf.readDouble(), buf.readDouble(),
                    buf.readBoolean()
            ));
        }
        return new DeadeyeSyncPayload(active, cLock, cProg, hasT, tId, tName, hx, hy, hz, isV, vLock, vProg, aName, list);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
