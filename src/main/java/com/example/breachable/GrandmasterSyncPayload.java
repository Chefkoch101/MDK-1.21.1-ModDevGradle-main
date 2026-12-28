package com.example.breachable;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;

/**
 * Server -> Client telemetry packet for the King's Grandmaster Command Console:
 * - bannerMode: 0 = NONE, 1 = TEMPO_BUFF_ACTIVE, 2 = PIN_ZONE_ACTIVE, 3 = YOU_ARE_PINNED
 * - pins: 3D world-space markers of pinned enemies who moved, sent strictly to the King's team!
 */
public record GrandmasterSyncPayload(
        int bannerMode,
        int ticksRemaining,
        int totalTicks,
        String kingName,
        List<PinMarker> pins
) implements CustomPacketPayload {

    public record PinMarker(
            double x,
            double y,
            double z,
            String targetName,
            int remainingTicks,
            int maxTicks
    ) {}

    public static final CustomPacketPayload.Type<GrandmasterSyncPayload> TYPE =
            new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "grandmaster_sync"));

    public static final StreamCodec<FriendlyByteBuf, GrandmasterSyncPayload> STREAM_CODEC =
            StreamCodec.of(GrandmasterSyncPayload::write, GrandmasterSyncPayload::read);

    public static GrandmasterSyncPayload empty() {
        return new GrandmasterSyncPayload(0, 0, 1, "", List.of());
    }

    private static void write(FriendlyByteBuf buf, GrandmasterSyncPayload p) {
        buf.writeByte(p.bannerMode);
        buf.writeVarInt(p.ticksRemaining);
        buf.writeVarInt(p.totalTicks);
        buf.writeUtf(p.kingName, 48);
        buf.writeVarInt(p.pins.size());
        for (PinMarker m : p.pins) {
            buf.writeDouble(m.x);
            buf.writeDouble(m.y);
            buf.writeDouble(m.z);
            buf.writeUtf(m.targetName, 48);
            buf.writeVarInt(m.remainingTicks);
            buf.writeVarInt(m.maxTicks);
        }
    }

    private static GrandmasterSyncPayload read(FriendlyByteBuf buf) {
        int mode = buf.readByte();
        int rem = buf.readVarInt();
        int tot = Math.max(1, buf.readVarInt());
        String kName = buf.readUtf(48);
        int count = Math.min(buf.readVarInt(), 32);
        List<PinMarker> list = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            list.add(new PinMarker(
                    buf.readDouble(),
                    buf.readDouble(),
                    buf.readDouble(),
                    buf.readUtf(48),
                    buf.readVarInt(),
                    buf.readVarInt()
            ));
        }
        return new GrandmasterSyncPayload(mode, rem, tot, kName, list);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
