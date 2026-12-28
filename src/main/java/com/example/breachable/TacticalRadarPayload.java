package com.example.breachable;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;

/**
 * Server -> Client telemetry packet for the Tactical Floor Radar.
 * Sends a compact 33x33 local interior floorplan slice only when changed (byte[0] otherwise),
 * plus live camera / enemy contacts, alert state (0=GREEN, 1=YELLOW, 2=RED), and Precision Mode timers.
 */
public record TacticalRadarPayload(
        boolean active,
        boolean precisionMode,
        int alertLevel,
        boolean jammed,
        boolean empDisabled,
        int precisionRemTicks,
        int precisionMaxTicks,
        int cooldownRemTicks,
        int cooldownMaxTicks,
        int gridSize,
        int gridCenterX,
        int gridCenterZ,
        int sliceY,
        byte[] floorGrid,
        List<Contact> contacts
) implements CustomPacketPayload {

    // Contact types:
    // 0 = ENEMY_SAME_FLOOR (Precision Mode: dot + live look cone)
    // 1 = ENEMY_ABOVE      (Precision Mode: up-chevron)
    // 2 = ENEMY_BELOW      (Precision Mode: down-chevron)
    // 3 = CAMERA_IDLE      (Always visible while held: cyan cam dot + cone)
    // 4 = CAMERA_ACTIVE    (Always visible while held: pulsing red/amber cam dot + cone)
    public record Contact(byte kind, double x, double z, float yawDeg) {}

    public static final CustomPacketPayload.Type<TacticalRadarPayload> TYPE =
            new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "tactical_radar"));

    public static final StreamCodec<FriendlyByteBuf, TacticalRadarPayload> STREAM_CODEC =
            StreamCodec.of(TacticalRadarPayload::write, TacticalRadarPayload::read);

    public static TacticalRadarPayload inactive() {
        return new TacticalRadarPayload(false, false, 0, false, false, 0, 1, 0, 1, 0, 0, 0, 0, new byte[0], List.of());
    }

    private static void write(FriendlyByteBuf buf, TacticalRadarPayload p) {
        buf.writeBoolean(p.active);
        buf.writeBoolean(p.precisionMode);
        buf.writeByte(p.alertLevel);
        buf.writeBoolean(p.jammed);
        buf.writeBoolean(p.empDisabled);
        buf.writeVarInt(p.precisionRemTicks);
        buf.writeVarInt(p.precisionMaxTicks);
        buf.writeVarInt(p.cooldownRemTicks);
        buf.writeVarInt(p.cooldownMaxTicks);
        buf.writeVarInt(p.gridSize);
        buf.writeVarInt(p.gridCenterX);
        buf.writeVarInt(p.gridCenterZ);
        buf.writeVarInt(p.sliceY);
        buf.writeByteArray(p.floorGrid);
        buf.writeVarInt(p.contacts.size());
        for (Contact c : p.contacts) {
            buf.writeByte(c.kind);
            buf.writeDouble(c.x);
            buf.writeDouble(c.z);
            buf.writeFloat(c.yawDeg);
        }
    }

    private static TacticalRadarPayload read(FriendlyByteBuf buf) {
        boolean active = buf.readBoolean();
        boolean prec = buf.readBoolean();
        int alert = buf.readByte();
        boolean jammed = buf.readBoolean();
        boolean emp = buf.readBoolean();
        int pRem = buf.readVarInt();
        int pMax = buf.readVarInt();
        int cRem = buf.readVarInt();
        int cMax = buf.readVarInt();
        int gSize = buf.readVarInt();
        int gCx = buf.readVarInt();
        int gCz = buf.readVarInt();
        int sY = buf.readVarInt();
        byte[] grid = buf.readByteArray(4096);
        int count = Math.min(buf.readVarInt(), 64);
        List<Contact> list = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            list.add(new Contact(buf.readByte(), buf.readDouble(), buf.readDouble(), buf.readFloat()));
        }
        return new TacticalRadarPayload(active, prec, alert, jammed, emp, pRem, pMax, cRem, cMax, gSize, gCx, gCz, sY, grid, list);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
