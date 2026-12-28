package com.example.breachable;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;

/** Server -> Client packet to open and live-update the tactical match menu. */
public record MatchSyncPayload(
        boolean openGui,
        boolean isAdmin,
        String phase,
        int roundNumber,
        int atkScore,
        int defScore,
        int timeLeftSeconds,
        String selectedArena,
        String gameMode,
        boolean hasLobby,
        List<String> arenaNames,
        List<String> atkPlayers,
        List<String> defPlayers,
        List<String> specPlayers,
        List<String> naPlayers,
        String myTeam,
        String myKit,
        int mySpawnIndex,
        boolean uniqueKitsPerTeam,
        List<String> kitNames,
        List<String> kitTeams,
        List<String> kitTakenBy,
        List<String> kitDescriptions,
        List<String> atkSpawnNames,
        List<String> defSpawnNames,
        List<String> siteSummary,
        int atkBotCount,
        int defBotCount,
        List<String> bannedKits,
        String myBanVote,
        List<String> teamBanVotes,
        String mapSelectMode,
        List<String> mapCandidates,
        String myMapVote,
        List<String> mapVoteCounts,
        List<String> sitePairSummaries,
        List<String> lockedSitePairs,
        String mySiteVote,
        List<String> siteVoteCounts,
        String activeSitePair,
        List<String> defaultCamNames,
        String arenaSiteMode,
        boolean effectiveUseSitePairs,
        String globalSiteOverride
) implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<MatchSyncPayload> TYPE =
            new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "match_sync"));

    public static final StreamCodec<FriendlyByteBuf, MatchSyncPayload> STREAM_CODEC =
            StreamCodec.of(MatchSyncPayload::write, MatchSyncPayload::read);

    private static void writeList(FriendlyByteBuf buf, List<String> list) {
        buf.writeVarInt(list.size());
        for (String s : list) buf.writeUtf(s, 64);
    }

    private static List<String> readList(FriendlyByteBuf buf) {
        return readList(buf, 64);
    }

    private static void writeList(FriendlyByteBuf buf, List<String> list, int maxLen) {
        buf.writeVarInt(list.size());
        for (String s : list) buf.writeUtf(s, maxLen);
    }

    private static List<String> readList(FriendlyByteBuf buf, int maxLen) {
        int n = Math.min(buf.readVarInt(), 128);
        List<String> list = new ArrayList<>(n);
        for (int i = 0; i < n; i++) list.add(buf.readUtf(maxLen));
        return list;
    }

    private static void write(FriendlyByteBuf buf, MatchSyncPayload p) {
        buf.writeBoolean(p.openGui);
        buf.writeBoolean(p.isAdmin);
        buf.writeUtf(p.phase, 32);
        buf.writeVarInt(p.roundNumber);
        buf.writeVarInt(p.atkScore);
        buf.writeVarInt(p.defScore);
        buf.writeVarInt(p.timeLeftSeconds);
        buf.writeUtf(p.selectedArena, 48);
        buf.writeUtf(p.gameMode, 24);
        buf.writeBoolean(p.hasLobby);
        writeList(buf, p.arenaNames);
        writeList(buf, p.atkPlayers);
        writeList(buf, p.defPlayers);
        writeList(buf, p.specPlayers);
        writeList(buf, p.naPlayers);
        buf.writeUtf(p.myTeam, 16);
        buf.writeUtf(p.myKit, 48);
        buf.writeVarInt(p.mySpawnIndex);
        buf.writeBoolean(p.uniqueKitsPerTeam);
        writeList(buf, p.kitNames);
        writeList(buf, p.kitTeams);
        writeList(buf, p.kitTakenBy);
        writeList(buf, p.kitDescriptions, 180);
        writeList(buf, p.atkSpawnNames);
        writeList(buf, p.defSpawnNames);
        writeList(buf, p.siteSummary);
        buf.writeVarInt(p.atkBotCount);
        buf.writeVarInt(p.defBotCount);
        writeList(buf, p.bannedKits);
        buf.writeUtf(p.myBanVote, 48);
        writeList(buf, p.teamBanVotes);
        buf.writeUtf(p.mapSelectMode, 16);
        writeList(buf, p.mapCandidates);
        buf.writeUtf(p.myMapVote, 48);
        writeList(buf, p.mapVoteCounts);
        writeList(buf, p.sitePairSummaries, 96);
        writeList(buf, p.lockedSitePairs);
        buf.writeUtf(p.mySiteVote, 48);
        writeList(buf, p.siteVoteCounts);
        buf.writeUtf(p.activeSitePair, 48);
        writeList(buf, p.defaultCamNames, 96);
        buf.writeUtf(p.arenaSiteMode != null ? p.arenaSiteMode : "PAIRS", 16);
        buf.writeBoolean(p.effectiveUseSitePairs);
        buf.writeUtf(p.globalSiteOverride != null ? p.globalSiteOverride : "ARENA", 16);
    }

    private static MatchSyncPayload read(FriendlyByteBuf buf) {
        return new MatchSyncPayload(
                buf.readBoolean(),
                buf.readBoolean(),
                buf.readUtf(32),
                buf.readVarInt(),
                buf.readVarInt(),
                buf.readVarInt(),
                buf.readVarInt(),
                buf.readUtf(48),
                buf.readUtf(24),
                buf.readBoolean(),
                readList(buf),
                readList(buf),
                readList(buf),
                readList(buf),
                readList(buf),
                buf.readUtf(16),
                buf.readUtf(48),
                buf.readVarInt(),
                buf.readBoolean(),
                readList(buf),
                readList(buf),
                readList(buf),
                readList(buf, 180),
                readList(buf),
                readList(buf),
                readList(buf),
                buf.readVarInt(),
                buf.readVarInt(),
                readList(buf),
                buf.readUtf(48),
                readList(buf),
                buf.readUtf(16),
                readList(buf),
                buf.readUtf(48),
                readList(buf),
                readList(buf, 96),
                readList(buf),
                buf.readUtf(48),
                readList(buf),
                buf.readUtf(48),
                readList(buf, 96),
                buf.readUtf(16),
                buf.readBoolean(),
                buf.readUtf(16)
        );
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
