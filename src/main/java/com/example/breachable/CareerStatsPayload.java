package com.example.breachable;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;

public record CareerStatsPayload(
        String sortMode,
        PlayerRow selfRow,
        List<PlayerRow> leaderboard,
        List<OperatorRow> selfOperators,
        List<OperatorRow> globalOperators
) implements CustomPacketPayload {

    public record PlayerRow(
            String name,
            int points,
            int kills,
            int deaths,
            int assists,
            int plants,
            int defuses,
            int damage,
            int roundsPlayed,
            int roundsWon,
            int matchesPlayed,
            int matchesWon,
            int mvps
    ) {
        public double kdRatio() {
            return deaths <= 0 ? kills : (kills / (double) deaths);
        }
    }

    public record OperatorRow(
            String kitName,
            int roundsPlayed,
            int roundsWon,
            int kills,
            int deaths,
            int assists,
            int damage,
            int points
    ) {
        public double kdRatio() {
            return deaths <= 0 ? kills : (kills / (double) deaths);
        }

        public double winRate() {
            return roundsPlayed <= 0 ? 0.0 : (roundsWon * 100.0 / roundsPlayed);
        }
    }

    public static final CustomPacketPayload.Type<CareerStatsPayload> TYPE =
            new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "career_stats"));

    public static final StreamCodec<FriendlyByteBuf, CareerStatsPayload> STREAM_CODEC =
            StreamCodec.of(CareerStatsPayload::write, CareerStatsPayload::read);

    private static void writeRow(FriendlyByteBuf buf, PlayerRow r) {
        buf.writeUtf(r.name, 48);
        buf.writeVarInt(r.points);
        buf.writeVarInt(r.kills);
        buf.writeVarInt(r.deaths);
        buf.writeVarInt(r.assists);
        buf.writeVarInt(r.plants);
        buf.writeVarInt(r.defuses);
        buf.writeVarInt(r.damage);
        buf.writeVarInt(r.roundsPlayed);
        buf.writeVarInt(r.roundsWon);
        buf.writeVarInt(r.matchesPlayed);
        buf.writeVarInt(r.matchesWon);
        buf.writeVarInt(r.mvps);
    }

    private static PlayerRow readRow(FriendlyByteBuf buf) {
        return new PlayerRow(
                buf.readUtf(48),
                buf.readVarInt(),
                buf.readVarInt(),
                buf.readVarInt(),
                buf.readVarInt(),
                buf.readVarInt(),
                buf.readVarInt(),
                buf.readVarInt(),
                buf.readVarInt(),
                buf.readVarInt(),
                buf.readVarInt(),
                buf.readVarInt(),
                buf.readVarInt()
        );
    }

    private static void writeOpRow(FriendlyByteBuf buf, OperatorRow r) {
        buf.writeUtf(r.kitName, 48);
        buf.writeVarInt(r.roundsPlayed);
        buf.writeVarInt(r.roundsWon);
        buf.writeVarInt(r.kills);
        buf.writeVarInt(r.deaths);
        buf.writeVarInt(r.assists);
        buf.writeVarInt(r.damage);
        buf.writeVarInt(r.points);
    }

    private static OperatorRow readOpRow(FriendlyByteBuf buf) {
        return new OperatorRow(
                buf.readUtf(48),
                buf.readVarInt(),
                buf.readVarInt(),
                buf.readVarInt(),
                buf.readVarInt(),
                buf.readVarInt(),
                buf.readVarInt(),
                buf.readVarInt()
        );
    }

    private static void write(FriendlyByteBuf buf, CareerStatsPayload p) {
        buf.writeUtf(p.sortMode, 16);
        writeRow(buf, p.selfRow);
        int n = Math.min(64, p.leaderboard.size());
        buf.writeVarInt(n);
        for (int i = 0; i < n; i++) {
            writeRow(buf, p.leaderboard.get(i));
        }
        int sn = Math.min(128, p.selfOperators.size());
        buf.writeVarInt(sn);
        for (int i = 0; i < sn; i++) {
            writeOpRow(buf, p.selfOperators.get(i));
        }
        int gn = Math.min(128, p.globalOperators.size());
        buf.writeVarInt(gn);
        for (int i = 0; i < gn; i++) {
            writeOpRow(buf, p.globalOperators.get(i));
        }
    }

    private static CareerStatsPayload read(FriendlyByteBuf buf) {
        String sort = buf.readUtf(16);
        PlayerRow self = readRow(buf);
        int n = Math.max(0, Math.min(64, buf.readVarInt()));
        List<PlayerRow> rows = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            rows.add(readRow(buf));
        }
        int sn = Math.max(0, Math.min(128, buf.readVarInt()));
        List<OperatorRow> selfOps = new ArrayList<>(sn);
        for (int i = 0; i < sn; i++) {
            selfOps.add(readOpRow(buf));
        }
        int gn = Math.max(0, Math.min(128, buf.readVarInt()));
        List<OperatorRow> globalOps = new ArrayList<>(gn);
        for (int i = 0; i < gn; i++) {
            globalOps.add(readOpRow(buf));
        }
        return new CareerStatsPayload(sort, self, rows, selfOps, globalOps);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
