package com.example.breachable;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Server -> Client packet synchronizing one or more players' lean directions for 3rd-person peeking. */
public record LeanSyncPayload(boolean clearFirst, List<Entry> entries) implements CustomPacketPayload {
    public record Entry(UUID playerId, int targetLean) {}

    public static final CustomPacketPayload.Type<LeanSyncPayload> TYPE =
            new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "lean_sync"));

    public static final StreamCodec<FriendlyByteBuf, LeanSyncPayload> STREAM_CODEC =
            StreamCodec.of(LeanSyncPayload::write, LeanSyncPayload::read);

    public static LeanSyncPayload single(UUID id, int targetLean) {
        return new LeanSyncPayload(false, List.of(new Entry(id, targetLean)));
    }

    private static void write(FriendlyByteBuf buf, LeanSyncPayload p) {
        buf.writeBoolean(p.clearFirst);
        buf.writeVarInt(p.entries.size());
        for (Entry e : p.entries) {
            buf.writeUUID(e.playerId);
            buf.writeByte(e.targetLean);
        }
    }

    private static LeanSyncPayload read(FriendlyByteBuf buf) {
        boolean clear = buf.readBoolean();
        int n = Math.min(buf.readVarInt(), 256);
        List<Entry> list = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            list.add(new Entry(buf.readUUID(), buf.readByte()));
        }
        return new LeanSyncPayload(clear, list);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
