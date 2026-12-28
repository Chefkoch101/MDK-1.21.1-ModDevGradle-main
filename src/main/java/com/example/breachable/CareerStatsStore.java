package com.example.breachable;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import net.neoforged.fml.loading.FMLPaths;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Persistent global lifetime statistics store saved to config/breachable_career_stats.json.
 * Stores both lifetime player stats and per-Operator/Kit stats (Self & Global — Wave 28a).
 * ONLY updated by MatchStatsTracker during completed match rounds (never in lobby / creative / freeplay).
 */
public final class CareerStatsStore {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Type MAP_TYPE = new TypeToken<Map<String, CareerRecord>>() {}.getType();

    public static final class OperatorRecord {
        public String kitName = "";
        public int roundsPlayed = 0;
        public int roundsWon = 0;
        public int kills = 0;
        public int deaths = 0;
        public int assists = 0;
        public int damage = 0;
        public int points = 0;

        public double kdRatio() {
            return deaths <= 0 ? kills : (kills / (double) deaths);
        }

        public double winRate() {
            return roundsPlayed <= 0 ? 0.0 : (roundsWon * 100.0 / roundsPlayed);
        }

        public CareerStatsPayload.OperatorRow toRow() {
            return new CareerStatsPayload.OperatorRow(
                    kitName == null ? "" : kitName,
                    roundsPlayed, roundsWon, kills, deaths, assists, damage, points
            );
        }
    }

    public static final class CareerRecord {
        public String uuid = "";
        public String name = "Player";
        public int points = 0;
        public int kills = 0;
        public int deaths = 0;
        public int assists = 0;
        public int plants = 0;
        public int defuses = 0;
        public int damage = 0;
        public int roundsPlayed = 0;
        public int roundsWon = 0;
        public int matchesPlayed = 0;
        public int matchesWon = 0;
        public int mvps = 0;
        public Map<String, OperatorRecord> operators = new HashMap<>();

        public double kdRatio() {
            return deaths <= 0 ? kills : (kills / (double) deaths);
        }

        public CareerStatsPayload.PlayerRow toRow() {
            return new CareerStatsPayload.PlayerRow(
                    name, points, kills, deaths, assists, plants, defuses, damage,
                    roundsPlayed, roundsWon, matchesPlayed, matchesWon, mvps
            );
        }
    }

    private static final Map<String, CareerRecord> RECORDS = new HashMap<>();
    private static boolean loaded = false;

    private CareerStatsStore() {}

    private static Path getFilePath() {
        return FMLPaths.GAMEDIR.get().resolve("config").resolve("breachable_career_stats.json");
    }

    public static synchronized void ensureLoaded() {
        if (loaded) return;
        loaded = true;
        Path path = getFilePath();
        if (!Files.exists(path)) return;
        try {
            String raw = Files.readString(path, StandardCharsets.UTF_8);
            Map<String, CareerRecord> parsed = GSON.fromJson(raw, MAP_TYPE);
            if (parsed != null) {
                RECORDS.clear();
                for (Map.Entry<String, CareerRecord> e : parsed.entrySet()) {
                    if (e.getKey() != null && e.getValue() != null) {
                        CareerRecord rec = e.getValue();
                        if (rec.uuid == null || rec.uuid.isEmpty()) {
                            rec.uuid = e.getKey();
                        }
                        if (rec.operators == null) {
                            rec.operators = new HashMap<>();
                        } else {
                            for (Map.Entry<String, OperatorRecord> oe : rec.operators.entrySet()) {
                                if (oe.getValue() != null && (oe.getValue().kitName == null || oe.getValue().kitName.isEmpty())) {
                                    oe.getValue().kitName = oe.getKey();
                                }
                            }
                        }
                        RECORDS.put(e.getKey(), rec);
                    }
                }
            }
        } catch (Exception ignored) {}
    }

    public static synchronized void save() {
        Path path = getFilePath();
        try {
            Files.createDirectories(path.getParent());
            Path tmp = path.resolveSibling(path.getFileName().toString() + ".tmp");
            Files.writeString(tmp, GSON.toJson(RECORDS), StandardCharsets.UTF_8);
            Files.move(tmp, path, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException ex) {
            try {
                Files.writeString(path, GSON.toJson(RECORDS), StandardCharsets.UTF_8);
            } catch (IOException ignored) {}
        }
    }

    public static synchronized void recordRoundForPlayer(
            UUID uuid,
            String name,
            int points,
            int kills,
            int deaths,
            int assists,
            int plants,
            int defuses,
            int damage,
            boolean wonRound,
            boolean roundMvp
    ) {
        recordRoundForPlayer(uuid, name, "", points, kills, deaths, assists, plants, defuses, damage, wonRound, roundMvp);
    }

    public static synchronized void recordRoundForPlayer(
            UUID uuid,
            String name,
            @Nullable String kitName,
            int points,
            int kills,
            int deaths,
            int assists,
            int plants,
            int defuses,
            int damage,
            boolean wonRound,
            boolean roundMvp
    ) {
        if (!Wave8Config.CAREER_STATS_ENABLED.get()) return;
        ensureLoaded();
        CareerRecord rec = getOrCreate(uuid, name);
        rec.points += Math.max(0, points);
        rec.kills += Math.max(0, kills);
        rec.deaths += Math.max(0, deaths);
        rec.assists += Math.max(0, assists);
        rec.plants += Math.max(0, plants);
        rec.defuses += Math.max(0, defuses);
        rec.damage += Math.max(0, damage);
        rec.roundsPlayed++;
        if (wonRound) rec.roundsWon++;
        if (roundMvp) rec.mvps++;

        if (kitName != null && !kitName.isBlank()) {
            String cleanKit = kitName.trim();
            if (rec.operators == null) rec.operators = new HashMap<>();
            OperatorRecord op = rec.operators.computeIfAbsent(cleanKit, k -> {
                OperatorRecord o = new OperatorRecord();
                o.kitName = k;
                return o;
            });
            op.roundsPlayed++;
            if (wonRound) op.roundsWon++;
            op.kills += Math.max(0, kills);
            op.deaths += Math.max(0, deaths);
            op.assists += Math.max(0, assists);
            op.damage += Math.max(0, damage);
            op.points += Math.max(0, points);
        }
    }

    public static synchronized void recordMatchEndForPlayer(
            UUID uuid,
            String name,
            boolean wonMatch,
            boolean matchMvp
    ) {
        if (!Wave8Config.CAREER_STATS_ENABLED.get()) return;
        ensureLoaded();
        CareerRecord rec = getOrCreate(uuid, name);
        rec.matchesPlayed++;
        if (wonMatch) rec.matchesWon++;
        if (matchMvp) rec.mvps++;
    }

    @Nullable
    public static synchronized CareerRecord getByUuid(UUID uuid) {
        ensureLoaded();
        return RECORDS.get(uuid.toString());
    }

    @Nullable
    public static synchronized CareerRecord findByName(String playerName) {
        ensureLoaded();
        if (playerName == null || playerName.isBlank()) return null;
        String needle = playerName.trim().toLowerCase(Locale.ROOT);
        for (CareerRecord rec : RECORDS.values()) {
            if (rec.name != null && rec.name.toLowerCase(Locale.ROOT).equals(needle)) {
                return rec;
            }
        }
        return null;
    }

    public static synchronized List<String> getKnownPlayerNames() {
        ensureLoaded();
        List<String> names = new ArrayList<>(RECORDS.size());
        for (CareerRecord rec : RECORDS.values()) {
            if (rec.name != null && !rec.name.isEmpty()) {
                names.add(rec.name);
            }
        }
        names.sort(String.CASE_INSENSITIVE_ORDER);
        return names;
    }

    public static synchronized List<CareerRecord> getSortedLeaderboard(String sortMode, int limit) {
        ensureLoaded();
        List<CareerRecord> list = new ArrayList<>(RECORDS.values());
        Comparator<CareerRecord> cmp = switch (normalizeSort(sortMode)) {
            case "KILLS" -> Comparator.comparingInt((CareerRecord r) -> r.kills).reversed()
                    .thenComparing(Comparator.comparingInt((CareerRecord r) -> r.points).reversed());
            case "KD" -> Comparator.comparingDouble(CareerRecord::kdRatio).reversed()
                    .thenComparing(Comparator.comparingInt((CareerRecord r) -> r.kills).reversed());
            case "WINS" -> Comparator.comparingInt((CareerRecord r) -> r.roundsWon).reversed()
                    .thenComparing(Comparator.comparingInt((CareerRecord r) -> r.matchesWon).reversed())
                    .thenComparing(Comparator.comparingInt((CareerRecord r) -> r.points).reversed());
            default -> Comparator.comparingInt((CareerRecord r) -> r.points).reversed()
                    .thenComparing(Comparator.comparingInt((CareerRecord r) -> r.kills).reversed());
        };
        list.sort(cmp.thenComparing(r -> r.name == null ? "" : r.name));
        if (limit > 0 && list.size() > limit) {
            return new ArrayList<>(list.subList(0, limit));
        }
        return list;
    }

    public static synchronized CareerStatsPayload buildPayload(UUID viewerUuid, String viewerName, String sortMode) {
        ensureLoaded();
        String normSort = normalizeSort(sortMode);
        CareerRecord self = RECORDS.get(viewerUuid.toString());
        CareerStatsPayload.PlayerRow selfRow;
        if (self != null) {
            selfRow = self.toRow();
        } else {
            selfRow = new CareerStatsPayload.PlayerRow(viewerName, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0);
        }

        List<CareerRecord> top = getSortedLeaderboard(normSort, 50);
        List<CareerStatsPayload.PlayerRow> rows = new ArrayList<>(top.size());
        for (CareerRecord r : top) {
            rows.add(r.toRow());
        }

        // Build Self Operator rows
        List<CareerStatsPayload.OperatorRow> selfOps = new ArrayList<>();
        if (self != null && self.operators != null) {
            for (OperatorRecord op : self.operators.values()) {
                if (op != null && op.roundsPlayed > 0) {
                    selfOps.add(op.toRow());
                }
            }
        }
        selfOps.sort(Comparator.comparingInt(CareerStatsPayload.OperatorRow::roundsPlayed).reversed()
                .thenComparing(CareerStatsPayload.OperatorRow::kitName, String.CASE_INSENSITIVE_ORDER));

        // Aggregate Global Operator stats across all players
        Map<String, OperatorRecord> globalMap = new HashMap<>();
        for (CareerRecord rec : RECORDS.values()) {
            if (rec.operators == null) continue;
            for (OperatorRecord op : rec.operators.values()) {
                if (op == null || op.kitName == null || op.kitName.isBlank() || op.roundsPlayed <= 0) continue;
                OperatorRecord agg = globalMap.computeIfAbsent(op.kitName, k -> {
                    OperatorRecord o = new OperatorRecord();
                    o.kitName = k;
                    return o;
                });
                agg.roundsPlayed += op.roundsPlayed;
                agg.roundsWon += op.roundsWon;
                agg.kills += op.kills;
                agg.deaths += op.deaths;
                agg.assists += op.assists;
                agg.damage += op.damage;
                agg.points += op.points;
            }
        }
        List<CareerStatsPayload.OperatorRow> globalOps = new ArrayList<>(globalMap.size());
        for (OperatorRecord agg : globalMap.values()) {
            globalOps.add(agg.toRow());
        }
        globalOps.sort(Comparator.comparingInt(CareerStatsPayload.OperatorRow::roundsPlayed).reversed()
                .thenComparing(CareerStatsPayload.OperatorRow::kitName, String.CASE_INSENSITIVE_ORDER));

        return new CareerStatsPayload(normSort, selfRow, rows, selfOps, globalOps);
    }

    public static synchronized int resetAll() {
        ensureLoaded();
        int count = RECORDS.size();
        RECORDS.clear();
        save();
        return count;
    }

    public static String normalizeSort(@Nullable String raw) {
        if (raw == null) return "POINTS";
        return switch (raw.trim().toUpperCase(Locale.ROOT)) {
            case "KILLS", "K" -> "KILLS";
            case "KD", "K/D" -> "KD";
            case "WINS", "W" -> "WINS";
            default -> "POINTS";
        };
    }

    private static CareerRecord getOrCreate(UUID uuid, String name) {
        String key = uuid.toString();
        CareerRecord rec = RECORDS.get(key);
        if (rec == null) {
            rec = new CareerRecord();
            rec.uuid = key;
            rec.name = (name == null || name.isEmpty()) ? "Player" : name;
            RECORDS.put(key, rec);
        } else if (name != null && !name.isEmpty()) {
            rec.name = name;
        }
        if (rec.operators == null) {
            rec.operators = new HashMap<>();
        }
        return rec;
    }
}
