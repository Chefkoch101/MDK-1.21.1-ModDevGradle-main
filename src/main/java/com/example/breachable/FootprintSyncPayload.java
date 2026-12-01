package com.example.breachable;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;

/** Server -> Client packet carrying visible enemy footprints and visor interference flags. */
public record FootprintSyncPayload(
        boolean active,
        boolean jammed,
        boolean empDisabled,
        boolean damageStatic,
        List<Print> prints
) implements CustomPacketPayload {

    public record Print(double x, double y, double z, float yaw, boolean leftFoot, float ageFrac) {}

    public static final CustomPacketPayload.Type<FootprintSyncPayload> TYPE =
            new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "footprint_sync"));

    public static final StreamCodec<FriendlyByteBuf, FootprintSyncPayload> STREAM_CODEC =
            StreamCodec.of(FootprintSyncPayload::write, FootprintSyncPayload::read);

    private static void write(FriendlyByteBuf buf, FootprintSyncPayload p) {
        buf.writeBoolean(p.active);
        buf.writeBoolean(p.jammed);
        buf.writeBoolean(p.empDisabled);
        buf.writeBoolean(p.damageStatic);
        buf.writeVarInt(p.prints.size());
        for (Print pr : p.prints) {
            buf.writeDouble(pr.x);
            buf.writeDouble(pr.y);
            buf.writeDouble(pr.z);
            buf.writeFloat(pr.yaw);
            buf.writeBoolean(pr.leftFoot);
            buf.writeFloat(pr.ageFrac);
        }
    }

    private static FootprintSyncPayload read(FriendlyByteBuf buf) {
        boolean active = buf.readBoolean();
        boolean jammed = buf.readBoolean();
        boolean emp = buf.readBoolean();
        boolean dmgStatic = buf.readBoolean();
        int count = Math.min(buf.readVarInt(), 128);
        List<Print> list = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            list.add(new Print(
                    buf.readDouble(),
                    buf.readDouble(),
                    buf.readDouble(),
                    buf.readFloat(),
                    buf.readBoolean(),
                    buf.readFloat()
            ));
        }
        return new FootprintSyncPayload(active, jammed, emp, dmgStatic, list);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
