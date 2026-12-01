package com.example.breachable;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;

/** Client -> Server packet carrying Team Leader squad settings or quick squad commands. */
public record SquadConfigActionPayload(
        String action,
        int squadCount,
        List<String> slotKits
) implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<SquadConfigActionPayload> TYPE =
            new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "squad_config_action"));

    public static final StreamCodec<FriendlyByteBuf, SquadConfigActionPayload> STREAM_CODEC =
            StreamCodec.of(SquadConfigActionPayload::write, SquadConfigActionPayload::read);

    private static void write(FriendlyByteBuf buf, SquadConfigActionPayload p) {
        buf.writeUtf(p.action, 24);
        buf.writeVarInt(p.squadCount);
        int n = Math.min(p.slotKits.size(), 10);
        buf.writeVarInt(n);
        for (int i = 0; i < n; i++) buf.writeUtf(p.slotKits.get(i), 48);
    }

    private static SquadConfigActionPayload read(FriendlyByteBuf buf) {
        String act = buf.readUtf(24);
        int count = buf.readVarInt();
        int n = Math.min(buf.readVarInt(), 10);
        List<String> list = new ArrayList<>(n);
        for (int i = 0; i < n; i++) list.add(buf.readUtf(48));
        return new SquadConfigActionPayload(act, count, list);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
