package com.example.breachable;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Server -> Client feedback for Breach Sniper shot recoil, tracers, hitmarkers, and bolt-action reload timing. */
public record BreachSniperStatePayload(
        String event,
        int durationMs,
        boolean headshot,
        double startX,
        double startY,
        double startZ,
        double endX,
        double endY,
        double endZ
) implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<BreachSniperStatePayload> TYPE =
            new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "breach_sniper_state"));

    public static final StreamCodec<FriendlyByteBuf, BreachSniperStatePayload> STREAM_CODEC =
            StreamCodec.of(BreachSniperStatePayload::write, BreachSniperStatePayload::read);

    private static void write(FriendlyByteBuf buf, BreachSniperStatePayload p) {
        buf.writeUtf(p.event, 24);
        buf.writeVarInt(p.durationMs);
        buf.writeBoolean(p.headshot);
        buf.writeDouble(p.startX);
        buf.writeDouble(p.startY);
        buf.writeDouble(p.startZ);
        buf.writeDouble(p.endX);
        buf.writeDouble(p.endY);
        buf.writeDouble(p.endZ);
    }

    private static BreachSniperStatePayload read(FriendlyByteBuf buf) {
        return new BreachSniperStatePayload(
                buf.readUtf(24),
                buf.readVarInt(),
                buf.readBoolean(),
                buf.readDouble(),
                buf.readDouble(),
                buf.readDouble(),
                buf.readDouble(),
                buf.readDouble(),
                buf.readDouble()
        );
    }

    public static BreachSniperStatePayload simple(String event, int durationMs, boolean headshot) {
        return new BreachSniperStatePayload(event, durationMs, headshot, 0, 0, 0, 0, 0, 0);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
