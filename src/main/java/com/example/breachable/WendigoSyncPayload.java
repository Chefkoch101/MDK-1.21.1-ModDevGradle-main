package com.example.breachable;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;

/**
 * Sends live crimson blood-vapor trails of wounded/bleeding enemies ONLY to an active Wendigo hunter!
 */
public record WendigoSyncPayload(
        boolean active,
        boolean jammed,
        boolean bloodlustSpeed,
        float remainingFraction,
        int remainingSeconds,
        int trackedTargets,
        List<TrailSegment> segments
) implements CustomPacketPayload {

    public record TrailSegment(
            double x0, double y0, double z0,
            double x1, double y1, double z1,
            float freshness // 1.0 = brand-new hot blood, 0.0 = fading
    ) {}

    public static final CustomPacketPayload.Type<WendigoSyncPayload> TYPE =
            new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "wendigo_sync"));

    public static final StreamCodec<FriendlyByteBuf, WendigoSyncPayload> STREAM_CODEC =
            StreamCodec.of(WendigoSyncPayload::write, WendigoSyncPayload::read);

    public static WendigoSyncPayload empty() {
        return new WendigoSyncPayload(false, false, false, 0.0F, 0, 0, List.of());
    }

    private static void write(FriendlyByteBuf buf, WendigoSyncPayload p) {
        buf.writeBoolean(p.active);
        buf.writeBoolean(p.jammed);
        buf.writeBoolean(p.bloodlustSpeed);
        buf.writeFloat(p.remainingFraction);
        buf.writeVarInt(p.remainingSeconds);
        buf.writeVarInt(p.trackedTargets);
        int n = Math.min(180, p.segments.size());
        buf.writeVarInt(n);
        for (int i = 0; i < n; i++) {
            TrailSegment s = p.segments.get(i);
            buf.writeDouble(s.x0); buf.writeDouble(s.y0); buf.writeDouble(s.z0);
            buf.writeDouble(s.x1); buf.writeDouble(s.y1); buf.writeDouble(s.z1);
            buf.writeFloat(s.freshness);
        }
    }

    private static WendigoSyncPayload read(FriendlyByteBuf buf) {
        boolean act = buf.readBoolean();
        boolean jam = buf.readBoolean();
        boolean spd = buf.readBoolean();
        float frac = buf.readFloat();
        int sec = buf.readVarInt();
        int cnt = buf.readVarInt();
        int n = Math.max(0, Math.min(180, buf.readVarInt()));
        List<TrailSegment> list = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            list.add(new TrailSegment(
                    buf.readDouble(), buf.readDouble(), buf.readDouble(),
                    buf.readDouble(), buf.readDouble(), buf.readDouble(),
                    buf.readFloat()
            ));
        }
        return new WendigoSyncPayload(act, jam, spd, frac, sec, cnt, list);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
