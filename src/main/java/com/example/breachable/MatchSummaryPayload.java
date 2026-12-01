package com.example.breachable;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;

/** Server -> Client packet for the round/match summary scoreboard. */
public record MatchSummaryPayload(
        boolean active,
        boolean isMatchEnd,
        int roundNumber,
        String winnerSide,
        String reasonKey,
        int atkScore,
        int defScore,
        int displayDurationMs,
        String mvpName,
        String mvpTeam,
        int mvpScore,
        int mvpKills,
        int mvpAssists,
        int mvpPlants,
        int mvpDefuses,
        List<PlayerRow> rows
) implements CustomPacketPayload {

    public record PlayerRow(
            String name,
            String team,
            int kills,
            int deaths,
            int assists,
            int plants,
            int defuses,
            int damage,
            int score,
            boolean alive
    ) {}

    public static final CustomPacketPayload.Type<MatchSummaryPayload> TYPE =
            new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "match_summary"));

    public static final StreamCodec<FriendlyByteBuf, MatchSummaryPayload> STREAM_CODEC =
            StreamCodec.of(MatchSummaryPayload::write, MatchSummaryPayload::read);

    public static MatchSummaryPayload hide() {
        return new MatchSummaryPayload(false, false, 0, "", "", 0, 0, 0, "", "", 0, 0, 0, 0, 0, List.of());
    }

    private static void write(FriendlyByteBuf buf, MatchSummaryPayload p) {
        buf.writeBoolean(p.active);
        if (!p.active) return;
        buf.writeBoolean(p.isMatchEnd);
        buf.writeVarInt(p.roundNumber);
        buf.writeUtf(p.winnerSide, 16);
        buf.writeUtf(p.reasonKey, 64);
        buf.writeVarInt(p.atkScore);
        buf.writeVarInt(p.defScore);
        buf.writeVarInt(p.displayDurationMs);
        buf.writeUtf(p.mvpName, 48);
        buf.writeUtf(p.mvpTeam, 16);
        buf.writeVarInt(p.mvpScore);
        buf.writeVarInt(p.mvpKills);
        buf.writeVarInt(p.mvpAssists);
        buf.writeVarInt(p.mvpPlants);
        buf.writeVarInt(p.mvpDefuses);
        int n = Math.min(p.rows.size(), 16);
        buf.writeVarInt(n);
        for (int i = 0; i < n; i++) {
            PlayerRow r = p.rows.get(i);
            buf.writeUtf(r.name, 48);
            buf.writeUtf(r.team, 16);
            buf.writeVarInt(r.kills);
            buf.writeVarInt(r.deaths);
            buf.writeVarInt(r.assists);
            buf.writeVarInt(r.plants);
            buf.writeVarInt(r.defuses);
            buf.writeVarInt(r.damage);
            buf.writeVarInt(r.score);
            buf.writeBoolean(r.alive);
        }
    }

    private static MatchSummaryPayload read(FriendlyByteBuf buf) {
        boolean active = buf.readBoolean();
        if (!active) return hide();
        boolean isMatchEnd = buf.readBoolean();
        int roundNumber = buf.readVarInt();
        String winnerSide = buf.readUtf(16);
        String reasonKey = buf.readUtf(64);
        int atkScore = buf.readVarInt();
        int defScore = buf.readVarInt();
        int displayDurationMs = buf.readVarInt();
        String mvpName = buf.readUtf(48);
        String mvpTeam = buf.readUtf(16);
        int mvpScore = buf.readVarInt();
        int mvpKills = buf.readVarInt();
        int mvpAssists = buf.readVarInt();
        int mvpPlants = buf.readVarInt();
        int mvpDefuses = buf.readVarInt();
        int n = Math.min(buf.readVarInt(), 16);
        List<PlayerRow> rows = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            rows.add(new PlayerRow(
                    buf.readUtf(48),
                    buf.readUtf(16),
                    buf.readVarInt(),
                    buf.readVarInt(),
                    buf.readVarInt(),
                    buf.readVarInt(),
                    buf.readVarInt(),
                    buf.readVarInt(),
                    buf.readVarInt(),
                    buf.readBoolean()
            ));
        }
        return new MatchSummaryPayload(
                true, isMatchEnd, roundNumber, winnerSide, reasonKey,
                atkScore, defScore, displayDurationMs,
                mvpName, mvpTeam, mvpScore, mvpKills, mvpAssists, mvpPlants, mvpDefuses,
                rows
        );
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
