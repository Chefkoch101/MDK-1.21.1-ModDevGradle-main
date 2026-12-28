package com.example.breachable;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;

/**
 * Server -> Client sync for "The Bad Doctor" (Wave 32):
 * - Local player's active disease ID (0=Healthy, 1=Cough, 2=Sensitivity Drift, 3=Migraine, 4=Weakness, 5=Delirium, 6=Fever Aura)
 * - In-memory sensitivity multiplier (never touches options.txt!)
 * - Visible (allied) or faint-shimmer (nearby/drone enemy) Biotoxin Trap positions for 3D rendering!
 */
public record BadDoctorSyncPayload(
        byte diseaseId,
        byte symptomVariant,
        float sensitivityMult,
        int remainingTicks,
        List<TrapView> traps
) implements CustomPacketPayload {

    public record TrapView(
            double x, double y, double z,
            boolean friendly,
            boolean armed,
            float visibilityAlpha
    ) {}

    public static final CustomPacketPayload.Type<BadDoctorSyncPayload> TYPE =
            new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "bad_doctor_sync"));

    public static final StreamCodec<FriendlyByteBuf, BadDoctorSyncPayload> STREAM_CODEC =
            StreamCodec.of(BadDoctorSyncPayload::write, BadDoctorSyncPayload::read);

    public static BadDoctorSyncPayload empty() {
        return new BadDoctorSyncPayload((byte) 0, (byte) 0, 1.0F, 0, List.of());
    }

    private static void write(FriendlyByteBuf buf, BadDoctorSyncPayload p) {
        buf.writeByte(p.diseaseId);
        buf.writeByte(p.symptomVariant);
        buf.writeFloat(p.sensitivityMult);
        buf.writeVarInt(p.remainingTicks);
        int n = Math.min(48, p.traps.size());
        buf.writeVarInt(n);
        for (int i = 0; i < n; i++) {
            TrapView t = p.traps.get(i);
            buf.writeDouble(t.x);
            buf.writeDouble(t.y);
            buf.writeDouble(t.z);
            buf.writeBoolean(t.friendly);
            buf.writeBoolean(t.armed);
            buf.writeFloat(t.visibilityAlpha);
        }
    }

    private static BadDoctorSyncPayload read(FriendlyByteBuf buf) {
        byte did = buf.readByte();
        byte symVar = buf.readByte();
        float sens = buf.readFloat();
        int rem = buf.readVarInt();
        int n = Math.max(0, Math.min(48, buf.readVarInt()));
        List<TrapView> list = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            list.add(new TrapView(
                    buf.readDouble(), buf.readDouble(), buf.readDouble(),
                    buf.readBoolean(), buf.readBoolean(), buf.readFloat()
            ));
        }
        return new BadDoctorSyncPayload(did, symVar, sens, rem, list);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
