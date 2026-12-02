package com.example.breachable;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Server -> Client broadcast listing UUIDs of all players currently piloting a drone/camera. */
public record DronePilotsPayload(List<UUID> pilotUuids) implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<DronePilotsPayload> TYPE =
            new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "drone_pilots"));

    public static final StreamCodec<FriendlyByteBuf, DronePilotsPayload> STREAM_CODEC =
            StreamCodec.of(DronePilotsPayload::write, DronePilotsPayload::read);

    private static void write(FriendlyByteBuf buf, DronePilotsPayload payload) {
        List<UUID> list = payload.pilotUuids();
        int count = Math.min(list.size(), 128);
        buf.writeVarInt(count);
        for (int i = 0; i < count; i++) {
            buf.writeUUID(list.get(i));
        }
    }

    private static DronePilotsPayload read(FriendlyByteBuf buf) {
        int count = Math.min(Math.max(0, buf.readVarInt()), 128);
        List<UUID> list = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            list.add(buf.readUUID());
        }
        return new DronePilotsPayload(list);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
