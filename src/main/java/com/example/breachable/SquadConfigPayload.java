package com.example.breachable;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;

/** Server -> Client packet that opens/refreshes the Team Leader tactical squad configuration UI. */
public record SquadConfigPayload(
        int maxCount,
        int squadCount,
        String currentOrder,
        int aliveCount,
        List<String> slotKits,
        List<String> availableKitNames,
        List<String> availableKitTeams
) implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<SquadConfigPayload> TYPE =
            new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "squad_config_sync"));

    public static final StreamCodec<FriendlyByteBuf, SquadConfigPayload> STREAM_CODEC =
            StreamCodec.of(SquadConfigPayload::write, SquadConfigPayload::read);

    private static void writeList(FriendlyByteBuf buf, List<String> list) {
        buf.writeVarInt(list.size());
        for (String s : list) buf.writeUtf(s, 48);
    }

    private static List<String> readList(FriendlyByteBuf buf) {
        int n = Math.min(buf.readVarInt(), 128);
        List<String> out = new ArrayList<>(n);
        for (int i = 0; i < n; i++) out.add(buf.readUtf(48));
        return out;
    }

    private static void write(FriendlyByteBuf buf, SquadConfigPayload p) {
        buf.writeVarInt(p.maxCount);
        buf.writeVarInt(p.squadCount);
        buf.writeUtf(p.currentOrder, 24);
        buf.writeVarInt(p.aliveCount);
        writeList(buf, p.slotKits);
        writeList(buf, p.availableKitNames);
        writeList(buf, p.availableKitTeams);
    }

    private static SquadConfigPayload read(FriendlyByteBuf buf) {
        return new SquadConfigPayload(
                buf.readVarInt(),
                buf.readVarInt(),
                buf.readUtf(24),
                buf.readVarInt(),
                readList(buf),
                readList(buf),
                readList(buf)
        );
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
