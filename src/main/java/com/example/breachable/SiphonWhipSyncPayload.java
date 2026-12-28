package com.example.breachable;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Syncs all active Life Siphon Whip crimson tethers in the level (for 1st- & 3rd-person rope rendering)
 * plus personal HUD state (caster ramp %, target name, or victim drained warning).
 */
public record SiphonWhipSyncPayload(
        boolean isCaster,
        boolean isVictim,
        float rampFraction,
        String otherName,
        List<TetherArc> tethers
) implements CustomPacketPayload {

    public record TetherArc(
            UUID casterUuid,
            UUID targetUuid,
            double sx, double sy, double sz,
            double ex, double ey, double ez,
            float rampFraction
    ) {}

    public static final CustomPacketPayload.Type<SiphonWhipSyncPayload> TYPE =
            new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "siphon_whip_sync"));

    public static final StreamCodec<FriendlyByteBuf, SiphonWhipSyncPayload> STREAM_CODEC =
            StreamCodec.of(SiphonWhipSyncPayload::write, SiphonWhipSyncPayload::read);

    public static SiphonWhipSyncPayload empty() {
        return new SiphonWhipSyncPayload(false, false, 0.0F, "", List.of());
    }

    private static void write(FriendlyByteBuf buf, SiphonWhipSyncPayload p) {
        buf.writeBoolean(p.isCaster);
        buf.writeBoolean(p.isVictim);
        buf.writeFloat(p.rampFraction);
        buf.writeUtf(p.otherName, 48);
        int n = Math.min(32, p.tethers.size());
        buf.writeVarInt(n);
        for (int i = 0; i < n; i++) {
            TetherArc a = p.tethers.get(i);
            buf.writeUUID(a.casterUuid);
            buf.writeUUID(a.targetUuid);
            buf.writeDouble(a.sx);
            buf.writeDouble(a.sy);
            buf.writeDouble(a.sz);
            buf.writeDouble(a.ex);
            buf.writeDouble(a.ey);
            buf.writeDouble(a.ez);
            buf.writeFloat(a.rampFraction);
        }
    }

    private static SiphonWhipSyncPayload read(FriendlyByteBuf buf) {
        boolean caster = buf.readBoolean();
        boolean victim = buf.readBoolean();
        float ramp = buf.readFloat();
        String other = buf.readUtf(48);
        int n = Math.max(0, Math.min(32, buf.readVarInt()));
        List<TetherArc> list = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            list.add(new TetherArc(
                    buf.readUUID(),
                    buf.readUUID(),
                    buf.readDouble(), buf.readDouble(), buf.readDouble(),
                    buf.readDouble(), buf.readDouble(), buf.readDouble(),
                    buf.readFloat()
            ));
        }
        return new SiphonWhipSyncPayload(caster, victim, ramp, other, list);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
