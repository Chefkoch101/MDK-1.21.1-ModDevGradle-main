package com.example.breachable;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;

/** Server -> Client packet for the tactical scanner (battery, jamming, visible targets). */
public record TacticalScanPayload(
        boolean active,
        boolean jammed,
        boolean empDisabled,
        boolean depleted,
        float batteryFrac,
        List<TargetInfo> targets
) implements CustomPacketPayload {

    public record TargetInfo(
            int entityId,
            double x,
            double y,
            double z,
            float distance,
            String name,
            boolean isPlayer,
            boolean isTeammate,
            float hp,
            float maxHp,
            boolean hasMedSystem,
            boolean bleeding,
            boolean unconscious,
            float[] limbHp,
            float[] limbMax,
            boolean hasGun,
            String weaponName,
            int loadedAmmo,
            int maxMagAmmo,
            int reserveAmmo
    ) {}

    public static final CustomPacketPayload.Type<TacticalScanPayload> TYPE =
            new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "tactical_scan"));

    public static final StreamCodec<FriendlyByteBuf, TacticalScanPayload> STREAM_CODEC =
            StreamCodec.of(TacticalScanPayload::write, TacticalScanPayload::read);

    private static void write(FriendlyByteBuf buf, TacticalScanPayload p) {
        buf.writeBoolean(p.active);
        buf.writeBoolean(p.jammed);
        buf.writeBoolean(p.empDisabled);
        buf.writeBoolean(p.depleted);
        buf.writeFloat(p.batteryFrac);
        buf.writeVarInt(p.targets.size());
        for (TargetInfo t : p.targets) {
            buf.writeVarInt(t.entityId);
            buf.writeDouble(t.x);
            buf.writeDouble(t.y);
            buf.writeDouble(t.z);
            buf.writeFloat(t.distance);
            buf.writeUtf(t.name, 48);
            buf.writeBoolean(t.isPlayer);
            buf.writeBoolean(t.isTeammate);
            buf.writeFloat(t.hp);
            buf.writeFloat(t.maxHp);
            buf.writeBoolean(t.hasMedSystem);
            buf.writeBoolean(t.bleeding);
            buf.writeBoolean(t.unconscious);
            if (t.hasMedSystem) {
                for (int i = 0; i < 7; i++) {
                    buf.writeFloat(i < t.limbHp.length ? t.limbHp[i] : 0f);
                    buf.writeFloat(i < t.limbMax.length ? t.limbMax[i] : 0f);
                }
            }
            buf.writeBoolean(t.hasGun);
            buf.writeUtf(t.weaponName, 48);
            if (t.hasGun) {
                buf.writeVarInt(t.loadedAmmo);
                buf.writeVarInt(t.maxMagAmmo);
                buf.writeVarInt(t.reserveAmmo);
            }
        }
    }

    private static TacticalScanPayload read(FriendlyByteBuf buf) {
        boolean active = buf.readBoolean();
        boolean jammed = buf.readBoolean();
        boolean emp = buf.readBoolean();
        boolean depleted = buf.readBoolean();
        float bat = buf.readFloat();
        int count = Math.min(buf.readVarInt(), 32);
        List<TargetInfo> list = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            int eid = buf.readVarInt();
            double x = buf.readDouble();
            double y = buf.readDouble();
            double z = buf.readDouble();
            float dist = buf.readFloat();
            String name = buf.readUtf(48);
            boolean isPlayer = buf.readBoolean();
            boolean isMate = buf.readBoolean();
            float hp = buf.readFloat();
            float maxHp = buf.readFloat();
            boolean hasMed = buf.readBoolean();
            boolean bleed = buf.readBoolean();
            boolean uncon = buf.readBoolean();
            float[] lhp = new float[7];
            float[] lmax = new float[7];
            if (hasMed) {
                for (int k = 0; k < 7; k++) {
                    lhp[k] = buf.readFloat();
                    lmax[k] = buf.readFloat();
                }
            }
            boolean hasGun = buf.readBoolean();
            String wName = buf.readUtf(48);
            int loaded = 0;
            int maxMag = 0;
            int reserve = 0;
            if (hasGun) {
                loaded = buf.readVarInt();
                maxMag = buf.readVarInt();
                reserve = buf.readVarInt();
            }
            list.add(new TargetInfo(
                    eid, x, y, z, dist, name, isPlayer, isMate,
                    hp, maxHp, hasMed, bleed, uncon, lhp, lmax,
                    hasGun, wName, loaded, maxMag, reserve
            ));
        }
        return new TacticalScanPayload(active, jammed, emp, depleted, bat, list);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
