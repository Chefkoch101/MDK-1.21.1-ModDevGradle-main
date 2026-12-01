package com.example.breachable;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;

/**
 * Server -> Client packet for the top-of-screen tactical match roster (R6-style).
 * Unrevealed enemy slots strictly carry an empty kitName over the wire so clients cannot cheat.
 */
public record MatchRosterPayload(
        boolean active,
        String phase,
        int atkScore,
        int defScore,
        String viewerTeam,
        List<Slot> atkSlots,
        List<Slot> defSlots
) implements CustomPacketPayload {

    public record Slot(
            String playerName,
            String kitName,
            boolean revealed,
            boolean alive,
            boolean isSelf
    ) {}

    public static final CustomPacketPayload.Type<MatchRosterPayload> TYPE =
            new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "match_roster"));

    public static final StreamCodec<FriendlyByteBuf, MatchRosterPayload> STREAM_CODEC =
            StreamCodec.of(MatchRosterPayload::write, MatchRosterPayload::read);

    public static MatchRosterPayload hide() {
        return new MatchRosterPayload(false, "LOBBY", 0, 0, "SPEC", List.of(), List.of());
    }

    private static void writeSlots(FriendlyByteBuf buf, List<Slot> slots) {
        int n = Math.min(slots.size(), 12);
        buf.writeVarInt(n);
        for (int i = 0; i < n; i++) {
            Slot s = slots.get(i);
            buf.writeUtf(s.playerName, 48);
            buf.writeUtf(s.kitName, 48);
            buf.writeBoolean(s.revealed);
            buf.writeBoolean(s.alive);
            buf.writeBoolean(s.isSelf);
        }
    }

    private static List<Slot> readSlots(FriendlyByteBuf buf) {
        int n = Math.min(buf.readVarInt(), 12);
        List<Slot> list = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            list.add(new Slot(
                    buf.readUtf(48),
                    buf.readUtf(48),
                    buf.readBoolean(),
                    buf.readBoolean(),
                    buf.readBoolean()
            ));
        }
        return list;
    }

    private static void write(FriendlyByteBuf buf, MatchRosterPayload p) {
        buf.writeBoolean(p.active);
        if (!p.active) return;
        buf.writeUtf(p.phase, 24);
        buf.writeVarInt(p.atkScore);
        buf.writeVarInt(p.defScore);
        buf.writeUtf(p.viewerTeam, 16);
        writeSlots(buf, p.atkSlots);
        writeSlots(buf, p.defSlots);
    }

    private static MatchRosterPayload read(FriendlyByteBuf buf) {
        boolean active = buf.readBoolean();
        if (!active) return hide();
        return new MatchRosterPayload(
                true,
                buf.readUtf(24),
                buf.readVarInt(),
                buf.readVarInt(),
                buf.readUtf(16),
                readSlots(buf),
                readSlots(buf)
        );
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
