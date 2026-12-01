package com.example.breachable;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;

/** Server -> Client packet carrying detected heartbeat pings for the sensor HUD. */
public record PulsePingPayload(
        boolean active,
        boolean jammed,
        boolean empDisabled,
        boolean sharedFromTeammate,
        List<Ping> pings
) implements CustomPacketPayload {

    public record Ping(double x, double y, double z, float distance, boolean isPlayer) {}

    public static final CustomPacketPayload.Type<PulsePingPayload> TYPE =
            new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "pulse_ping"));

    public static final StreamCodec<FriendlyByteBuf, PulsePingPayload> STREAM_CODEC =
            StreamCodec.of(PulsePingPayload::write, PulsePingPayload::read);

    private static void write(FriendlyByteBuf buf, PulsePingPayload payload) {
        buf.writeBoolean(payload.active);
        buf.writeBoolean(payload.jammed);
        buf.writeBoolean(payload.empDisabled);
        buf.writeBoolean(payload.sharedFromTeammate);
        buf.writeVarInt(payload.pings.size());
        for (Ping p : payload.pings) {
            buf.writeDouble(p.x);
            buf.writeDouble(p.y);
            buf.writeDouble(p.z);
            buf.writeFloat(p.distance);
            buf.writeBoolean(p.isPlayer);
        }
    }

    private static PulsePingPayload read(FriendlyByteBuf buf) {
        boolean active = buf.readBoolean();
        boolean jammed = buf.readBoolean();
        boolean empDisabled = buf.readBoolean();
        boolean shared = buf.readBoolean();
        int count = Math.min(buf.readVarInt(), 64);
        List<Ping> pings = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            pings.add(new Ping(
                    buf.readDouble(),
                    buf.readDouble(),
                    buf.readDouble(),
                    buf.readFloat(),
                    buf.readBoolean()
            ));
        }
        return new PulsePingPayload(active, jammed, empDisabled, shared, pings);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}