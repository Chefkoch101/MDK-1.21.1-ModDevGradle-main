package com.example.breachable;

import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.entity.projectile.Projectile;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Tracks round and match stats (kills, deaths, assists, damage, plants, defuses, survival, MVP).
 * Keeps a 15s last-hit window so Medical System bleed-out kills still credit the shooter.
 */
public final class MatchStatsTracker {
    public static final int POINTS_KILL = 100;
    public static final int POINTS_ASSIST = 50;
    public static final int POINTS_PLANT = 100;
    public static final int POINTS_DEFUSE = 150;
    public static final int POINTS_SURVIVED = 25;

    private static final long KILL_ATTRIBUTION_TICKS = 300L; // 15s window covers Medical System bleed-outs
    private static final float ASSIST_MIN_DAMAGE = 4.0f;

    public static final class StatEntry {
        final UUID uuid;
        String name;
        String team;
        int kills = 0;
        int deaths = 0;
        int assists = 0;
        int plants = 0;
        int defuses = 0;
        float damage = 0.0f;
        int score = 0;

        StatEntry(UUID uuid, String name, String team) {
            this.uuid = uuid;
            this.name = name;
            this.team = team;
        }
    }

    private static final class HitRecord {
        float damage = 0.0f;
        long lastTick = 0L;
    }

    private static final class HitContext {
        String weaponHint;
        boolean headshot;
        boolean wallbang;
        long tick;

        HitContext(String weaponHint, boolean headshot, boolean wallbang, long tick) {
            this.weaponHint = weaponHint;
            this.headshot = headshot;
            this.wallbang = wallbang;
            this.tick = tick;
        }
    }

    public record KillCause(String weaponLabel, boolean headshot, boolean wallbang) {}

    public record KillOutcome(@Nullable String killerName, String killerTeam, List<String> assistNames) {}

    private static final Map<UUID, StatEntry> MATCH_STATS = new HashMap<>();
    private static final Map<UUID, StatEntry> ROUND_STATS = new HashMap<>();
    private static final Map<UUID, Map<UUID, HitRecord>> DAMAGE_HISTORY = new HashMap<>();
    private static final Map<UUID, HitContext> LAST_HIT_CONTEXT = new HashMap<>();

    private static final Comparator<StatEntry> RANK_ORDER = Comparator
            .comparingInt((StatEntry s) -> s.score).reversed()
            .thenComparing(Comparator.comparingInt((StatEntry s) -> s.kills).reversed())
            .thenComparing(Comparator.comparingDouble((StatEntry s) -> s.damage).reversed())
            .thenComparing(Comparator.comparingInt((StatEntry s) -> s.assists).reversed())
            .thenComparing(s -> s.name);

    private MatchStatsTracker() {}

    public static void beginMatch() {
        MATCH_STATS.clear();
        ROUND_STATS.clear();
        DAMAGE_HISTORY.clear();
        LAST_HIT_CONTEXT.clear();
    }

    public static void clearAll(@Nullable ServerLevel level) {
        MATCH_STATS.clear();
        ROUND_STATS.clear();
        DAMAGE_HISTORY.clear();
        LAST_HIT_CONTEXT.clear();
        if (level != null) {
            clearHudForAll(level);
        }
    }

    public static void clearHudForAll(ServerLevel level) {
        MatchSummaryPayload hide = MatchSummaryPayload.hide();
        for (ServerPlayer sp : level.getServer().getPlayerList().getPlayers()) {
            PacketDistributor.sendToPlayer(sp, hide);
        }
    }

    public static void beginRound(List<ServerPlayer> participants, Map<UUID, String> teamMap) {
        ROUND_STATS.clear();
        DAMAGE_HISTORY.clear();
        LAST_HIT_CONTEXT.clear();
        for (ServerPlayer sp : participants) {
            String team = teamMap.getOrDefault(sp.getUUID(), "SPEC");
            String name = sp.getGameProfile().getName();
            getOrCreate(ROUND_STATS, sp.getUUID(), name, team);
            getOrCreate(MATCH_STATS, sp.getUUID(), name, team);
        }
    }

    public static void registerBotParticipant(UUID botId, String botName, String team) {
        getOrCreate(ROUND_STATS, botId, botName, team);
        getOrCreate(MATCH_STATS, botId, botName, team);
    }

    public static void recordEntityDamage(
            UUID atkId,
            String atkName,
            String atkTeam,
            UUID vicId,
            String vicTeam,
            float damage,
            long gameTime
    ) {
        if (damage <= 0.01f || atkId.equals(vicId)) return;
        if (!atkTeam.equals("ATK") && !atkTeam.equals("DEF")) return;
        if (atkTeam.equals(vicTeam)) return;

        float capped = Math.min(damage, 100.0f);
        StatEntry r = getOrCreate(ROUND_STATS, atkId, atkName, atkTeam);
        StatEntry m = getOrCreate(MATCH_STATS, atkId, atkName, atkTeam);
        r.damage += capped;
        m.damage += capped;

        Map<UUID, HitRecord> hits = DAMAGE_HISTORY.computeIfAbsent(vicId, k -> new HashMap<>());
        HitRecord rec = hits.computeIfAbsent(atkId, k -> new HitRecord());
        rec.damage += capped;
        rec.lastTick = gameTime;
    }

    public static KillOutcome recordEntityElimination(
            ServerLevel level,
            UUID vicId,
            String vicName,
            String vicTeam,
            DamageSource source,
            Map<UUID, String> teamMap,
            long gameTime
    ) {
        getOrCreate(ROUND_STATS, vicId, vicName, vicTeam).deaths++;
        getOrCreate(MATCH_STATS, vicId, vicName, vicTeam).deaths++;

        UUID killerId = null;
        Entity directAttacker = resolveAttackerEntity(source);
        if (directAttacker != null && !directAttacker.getUUID().equals(vicId)) {
            String atkTeam = teamMap.getOrDefault(directAttacker.getUUID(), "SPEC");
            if ((atkTeam.equals("ATK") || atkTeam.equals("DEF")) && !atkTeam.equals(vicTeam)) {
                killerId = directAttacker.getUUID();
            }
        }

        Map<UUID, HitRecord> history = DAMAGE_HISTORY.remove(vicId);
        if (killerId == null && history != null && !history.isEmpty()) {
            long newestTick = -1L;
            for (Map.Entry<UUID, HitRecord> e : history.entrySet()) {
                if (gameTime - e.getValue().lastTick <= KILL_ATTRIBUTION_TICKS && e.getValue().lastTick > newestTick) {
                    String t = teamMap.getOrDefault(e.getKey(), "SPEC");
                    if (!t.equals(vicTeam) && (t.equals("ATK") || t.equals("DEF"))) {
                        newestTick = e.getValue().lastTick;
                        killerId = e.getKey();
                    }
                }
            }
        }

        String killerName = null;
        String killerTeam = "";
        if (killerId != null) {
            ServerPlayer killerPlayer = level.getServer().getPlayerList().getPlayer(killerId);
            killerTeam = teamMap.getOrDefault(killerId, "SPEC");
            killerName = killerPlayer != null ? killerPlayer.getGameProfile().getName() : findKnownName(killerId);
            StatEntry rk = getOrCreate(ROUND_STATS, killerId, killerName, killerTeam);
            StatEntry mk = getOrCreate(MATCH_STATS, killerId, killerName, killerTeam);
            rk.kills++;
            rk.score += POINTS_KILL;
            mk.kills++;
            mk.score += POINTS_KILL;
        }

        List<String> assistNames = new ArrayList<>();
        if (history != null) {
            for (Map.Entry<UUID, HitRecord> e : history.entrySet()) {
                UUID aid = e.getKey();
                if (aid.equals(killerId) || aid.equals(vicId)) continue;
                HitRecord hr = e.getValue();
                if (hr.damage < ASSIST_MIN_DAMAGE || (gameTime - hr.lastTick) > KILL_ATTRIBUTION_TICKS) continue;
                String aTeam = teamMap.getOrDefault(aid, "SPEC");
                if (aTeam.equals(vicTeam) || (!aTeam.equals("ATK") && !aTeam.equals("DEF"))) continue;

                ServerPlayer ap = level.getServer().getPlayerList().getPlayer(aid);
                String aName = ap != null ? ap.getGameProfile().getName() : findKnownName(aid);
                StatEntry ra = getOrCreate(ROUND_STATS, aid, aName, aTeam);
                StatEntry ma = getOrCreate(MATCH_STATS, aid, aName, aTeam);
                ra.assists++;
                ra.score += POINTS_ASSIST;
                ma.assists++;
                ma.score += POINTS_ASSIST;
                assistNames.add(aName);
            }
        }

        return new KillOutcome(killerName, killerTeam, assistNames);
    }

    public static void recordBotPlant(UUID botId, String botName, String team) {
        StatEntry r = getOrCreate(ROUND_STATS, botId, botName, team);
        StatEntry m = getOrCreate(MATCH_STATS, botId, botName, team);
        r.plants++;
        r.score += POINTS_PLANT;
        m.plants++;
        m.score += POINTS_PLANT;
    }

    public static void recordBotDefuse(UUID botId, String botName, String team) {
        StatEntry r = getOrCreate(ROUND_STATS, botId, botName, team);
        StatEntry m = getOrCreate(MATCH_STATS, botId, botName, team);
        r.defuses++;
        r.score += POINTS_DEFUSE;
        m.defuses++;
        m.score += POINTS_DEFUSE;
    }

    public static void syncPlayerTeam(ServerPlayer sp, String team) {
        StatEntry m = MATCH_STATS.get(sp.getUUID());
        if (m != null) m.team = team;
        StatEntry r = ROUND_STATS.get(sp.getUUID());
        if (r != null) r.team = team;
    }

    public static void recordDamage(
            ServerPlayer attacker,
            ServerPlayer victim,
            float damage,
            Map<UUID, String> teamMap,
            long gameTime
    ) {
        if (damage <= 0.01f) return;
        UUID atkId = attacker.getUUID();
        UUID vicId = victim.getUUID();
        if (atkId.equals(vicId)) return;

        String atkTeam = teamMap.getOrDefault(atkId, "SPEC");
        String vicTeam = teamMap.getOrDefault(vicId, "SPEC");
        if (!atkTeam.equals("ATK") && !atkTeam.equals("DEF")) return;
        if (atkTeam.equals(vicTeam)) return; // Ignore friendly fire for damage stats

        float capped = Math.min(damage, 100.0f);
        StatEntry r = getOrCreate(ROUND_STATS, atkId, attacker.getGameProfile().getName(), atkTeam);
        StatEntry m = getOrCreate(MATCH_STATS, atkId, attacker.getGameProfile().getName(), atkTeam);
        r.damage += capped;
        m.damage += capped;

        Map<UUID, HitRecord> hits = DAMAGE_HISTORY.computeIfAbsent(vicId, k -> new HashMap<>());
        HitRecord rec = hits.computeIfAbsent(atkId, k -> new HitRecord());
        rec.damage += capped;
        rec.lastTick = gameTime;
    }

    public static KillOutcome recordElimination(
            ServerLevel level,
            ServerPlayer victim,
            DamageSource source,
            Map<UUID, String> teamMap,
            long gameTime
    ) {
        UUID vicId = victim.getUUID();
        String vicTeam = teamMap.getOrDefault(vicId, "SPEC");
        String vicName = victim.getGameProfile().getName();

        getOrCreate(ROUND_STATS, vicId, vicName, vicTeam).deaths++;
        getOrCreate(MATCH_STATS, vicId, vicName, vicTeam).deaths++;

        // Resolve direct attacker (player, match bot, projectile, or explosion)
        Entity directAttacker = resolveAttackerEntity(source);
        UUID killerId = null;
        if (directAttacker != null && !directAttacker.getUUID().equals(vicId)) {
            String atkTeam = teamMap.getOrDefault(directAttacker.getUUID(), "SPEC");
            if ((atkTeam.equals("ATK") || atkTeam.equals("DEF")) && !atkTeam.equals(vicTeam)) {
                killerId = directAttacker.getUUID();
            }
        }

        // Fallback to last enemy hit within 15s (handles Medical System bleed-out deaths)
        Map<UUID, HitRecord> history = DAMAGE_HISTORY.remove(vicId);
        if (killerId == null && history != null && !history.isEmpty()) {
            long newestTick = -1L;
            for (Map.Entry<UUID, HitRecord> e : history.entrySet()) {
                if (gameTime - e.getValue().lastTick <= KILL_ATTRIBUTION_TICKS && e.getValue().lastTick > newestTick) {
                    String t = teamMap.getOrDefault(e.getKey(), "SPEC");
                    if (!t.equals(vicTeam) && (t.equals("ATK") || t.equals("DEF"))) {
                        newestTick = e.getValue().lastTick;
                        killerId = e.getKey();
                    }
                }
            }
        }

        String killerName = null;
        String killerTeam = "";
        if (killerId != null) {
            ServerPlayer killerPlayer = level.getServer().getPlayerList().getPlayer(killerId);
            killerTeam = teamMap.getOrDefault(killerId, "SPEC");
            killerName = killerPlayer != null ? killerPlayer.getGameProfile().getName() : findKnownName(killerId);
            StatEntry rk = getOrCreate(ROUND_STATS, killerId, killerName, killerTeam);
            StatEntry mk = getOrCreate(MATCH_STATS, killerId, killerName, killerTeam);
            rk.kills++;
            rk.score += POINTS_KILL;
            mk.kills++;
            mk.score += POINTS_KILL;
        }

        // Award assists to other enemies who dealt >= 4.0 damage in the last 15s
        List<String> assistNames = new ArrayList<>();
        if (history != null) {
            for (Map.Entry<UUID, HitRecord> e : history.entrySet()) {
                UUID aid = e.getKey();
                if (aid.equals(killerId) || aid.equals(vicId)) continue;
                HitRecord hr = e.getValue();
                if (hr.damage < ASSIST_MIN_DAMAGE || (gameTime - hr.lastTick) > KILL_ATTRIBUTION_TICKS) continue;
                String aTeam = teamMap.getOrDefault(aid, "SPEC");
                if (aTeam.equals(vicTeam) || (!aTeam.equals("ATK") && !aTeam.equals("DEF"))) continue;

                ServerPlayer ap = level.getServer().getPlayerList().getPlayer(aid);
                String aName = ap != null ? ap.getGameProfile().getName() : findKnownName(aid);
                StatEntry ra = getOrCreate(ROUND_STATS, aid, aName, aTeam);
                StatEntry ma = getOrCreate(MATCH_STATS, aid, aName, aTeam);
                ra.assists++;
                ra.score += POINTS_ASSIST;
                ma.assists++;
                ma.score += POINTS_ASSIST;
                assistNames.add(aName);
            }
        }

        return new KillOutcome(killerName, killerTeam, assistNames);
    }

    public static void recordPlant(ServerPlayer player, String team) {
        String name = player.getGameProfile().getName();
        StatEntry r = getOrCreate(ROUND_STATS, player.getUUID(), name, team);
        StatEntry m = getOrCreate(MATCH_STATS, player.getUUID(), name, team);
        r.plants++;
        r.score += POINTS_PLANT;
        m.plants++;
        m.score += POINTS_PLANT;
    }

    public static void recordDefuse(ServerPlayer player, String team) {
        String name = player.getGameProfile().getName();
        StatEntry r = getOrCreate(ROUND_STATS, player.getUUID(), name, team);
        StatEntry m = getOrCreate(MATCH_STATS, player.getUUID(), name, team);
        r.defuses++;
        r.score += POINTS_DEFUSE;
        m.defuses++;
        m.score += POINTS_DEFUSE;
    }

    public static void tagHitContext(UUID victimId, @Nullable String weaponHint, boolean headshot, boolean wallbang, long gameTime) {
        LAST_HIT_CONTEXT.put(victimId, new HitContext(weaponHint == null ? "" : weaponHint, headshot, wallbang, gameTime));
    }

    public static KillCause resolveKillCause(
            ServerLevel level,
            UUID victimId,
            DamageSource source,
            long gameTime
    ) {
        HitContext ctx = LAST_HIT_CONTEXT.remove(victimId);
        boolean recent = ctx != null && (gameTime - ctx.tick) <= 12L;
        boolean headshot = recent && ctx.headshot;
        boolean wallbang = recent && ctx.wallbang;

        if (recent && ctx.weaponHint != null && !ctx.weaponHint.isEmpty()) {
            return new KillCause(ctx.weaponHint, headshot, wallbang);
        }

        if (source.is(DamageTypes.EXPLOSION) || source.is(DamageTypes.PLAYER_EXPLOSION)) {
            return new KillCause("Explosion", false, false);
        }
        if (source.is(DamageTypes.IN_FIRE) || source.is(DamageTypes.ON_FIRE) || source.is(DamageTypes.LAVA)) {
            return new KillCause("Burn", false, false);
        }
        if (source.is(DamageTypes.LIGHTNING_BOLT)) {
            return new KillCause("Shock", false, false);
        }
        if (source.is(DamageTypes.FALL)) {
            return new KillCause("Fall", false, false);
        }
        if (source.is(DamageTypes.MAGIC) || source.is(DamageTypes.WITHER)) {
            return new KillCause("Gas", false, false);
        }

        Entity attacker = resolveAttackerEntity(source);
        if (attacker instanceof LivingEntity le) {
            ItemStack main = le.getMainHandItem();
            if (!main.isEmpty()) {
                String label = main.getHoverName().getString().replaceAll("§.", "").trim();
                if (label.length() > 26) {
                    label = label.substring(0, 26);
                }
                if (!label.isEmpty()) {
                    return new KillCause(label, headshot, wallbang);
                }
            }
        }
        return new KillCause("Elim", headshot, wallbang);
    }

    public static void finalizeRoundAndBroadcast(
            ServerLevel level,
            boolean isMatchEnd,
            int roundNumber,
            String winnerSide,
            String reasonKey,
            int atkScore,
            int defScore,
            int displayDurationMs,
            Set<UUID> aliveThisRound,
            Map<UUID, String> teamMap
    ) {
        // Survival bonus (+25 pts) for living players
        for (UUID id : aliveThisRound) {
            String team = teamMap.getOrDefault(id, "SPEC");
            if (!team.equals("ATK") && !team.equals("DEF")) continue;
            ServerPlayer sp = level.getServer().getPlayerList().getPlayer(id);
            String name = sp != null ? sp.getGameProfile().getName() : findKnownName(id);
            getOrCreate(ROUND_STATS, id, name, team).score += POINTS_SURVIVED;
            getOrCreate(MATCH_STATS, id, name, team).score += POINTS_SURVIVED;
        }

        // Refresh current team rosters
        for (Map.Entry<UUID, StatEntry> e : MATCH_STATS.entrySet()) {
            String curTeam = teamMap.get(e.getKey());
            if (curTeam != null && (curTeam.equals("ATK") || curTeam.equals("DEF"))) {
                e.getValue().team = curTeam;
            }
        }

        // Commit THIS round's stats (and match results on match end) to persistent Lifetime Career Stats.
        // Only human players in active match rounds are counted (bots & lobby/freeplay are excluded).
        List<StatEntry> roundSorted = new ArrayList<>(ROUND_STATS.values());
        roundSorted.sort(RANK_ORDER);
        UUID roundMvpId = (!roundSorted.isEmpty() && roundSorted.get(0).score > 0) ? roundSorted.get(0).uuid : null;

        boolean anyCareerSaved = false;
        for (StatEntry rs : ROUND_STATS.values()) {
            if (MatchManager.isMatchBotId(rs.uuid)) continue;
            if (!"ATK".equals(rs.team) && !"DEF".equals(rs.team)) continue;
            boolean wonRound = rs.team.equals(winnerSide);
            boolean isRoundMvp = roundMvpId != null && roundMvpId.equals(rs.uuid);
            String activeKit = MatchManager.getActiveRoundKit(rs.uuid);
            CareerStatsStore.recordRoundForPlayer(
                    rs.uuid, rs.name, activeKit, rs.score, rs.kills, rs.deaths, rs.assists,
                    rs.plants, rs.defuses, Math.round(rs.damage), wonRound, isRoundMvp
            );
            anyCareerSaved = true;
        }
        if (isMatchEnd) {
            List<StatEntry> matchSorted = new ArrayList<>(MATCH_STATS.values());
            matchSorted.sort(RANK_ORDER);
            UUID matchMvpId = (!matchSorted.isEmpty() && matchSorted.get(0).score > 0) ? matchSorted.get(0).uuid : null;
            for (StatEntry ms : MATCH_STATS.values()) {
                if (MatchManager.isMatchBotId(ms.uuid)) continue;
                if (!"ATK".equals(ms.team) && !"DEF".equals(ms.team)) continue;
                boolean wonMatch = ms.team.equals(winnerSide);
                boolean isMatchMvp = matchMvpId != null && matchMvpId.equals(ms.uuid);
                CareerStatsStore.recordMatchEndForPlayer(ms.uuid, ms.name, wonMatch, isMatchMvp);
                anyCareerSaved = true;
            }
        }
        if (anyCareerSaved) {
            CareerStatsStore.save();
            for (ServerPlayer sp : level.getServer().getPlayerList().getPlayers()) {
                PacketDistributor.sendToPlayer(sp, CareerStatsStore.buildPayload(sp.getUUID(), sp.getGameProfile().getName(), "POINTS"));
            }
        }

        Map<UUID, StatEntry> sourceMap = isMatchEnd ? MATCH_STATS : ROUND_STATS;
        List<StatEntry> sorted = new ArrayList<>(sourceMap.values());
        sorted.sort(RANK_ORDER);

        StatEntry mvp = (!sorted.isEmpty() && sorted.get(0).score > 0) ? sorted.get(0) : null;
        StatEntry topKiller = findTopKiller(sorted);

        List<MatchSummaryPayload.PlayerRow> rows = new ArrayList<>(sorted.size());
        for (StatEntry s : sorted) {
            rows.add(new MatchSummaryPayload.PlayerRow(
                    s.name,
                    s.team,
                    s.kills,
                    s.deaths,
                    s.assists,
                    s.plants,
                    s.defuses,
                    Math.round(s.damage),
                    s.score,
                    aliveThisRound.contains(s.uuid)
            ));
        }

        MatchSummaryPayload payload = new MatchSummaryPayload(
                true,
                isMatchEnd,
                roundNumber,
                winnerSide,
                reasonKey,
                atkScore,
                defScore,
                displayDurationMs,
                mvp != null ? mvp.name : "",
                mvp != null ? mvp.team : "",
                mvp != null ? mvp.score : 0,
                mvp != null ? mvp.kills : 0,
                mvp != null ? mvp.assists : 0,
                mvp != null ? mvp.plants : 0,
                mvp != null ? mvp.defuses : 0,
                rows
        );

        for (ServerPlayer sp : level.getServer().getPlayerList().getPlayers()) {
            if (!MatchManager.isParticipating(sp.getUUID())) continue;
            PacketDistributor.sendToPlayer(sp, payload);
        }

        // Send compact localized chat summary
        sendChatSummary(level, isMatchEnd, roundNumber, mvp, topKiller, sorted);
    }

    private static void sendChatSummary(
            ServerLevel level,
            boolean isMatchEnd,
            int roundNumber,
            @Nullable StatEntry mvp,
            @Nullable StatEntry topKiller,
            List<StatEntry> sorted
    ) {
        if (sorted.isEmpty()) return;

        List<Component> lines = new ArrayList<>();
        if (isMatchEnd) {
            lines.add(Component.translatable("msg.breachable.summary_match_header"));
            if (mvp != null) {
                lines.add(Component.translatable(
                        "msg.breachable.summary_match_mvp",
                        mvp.name, mvp.kills, mvp.deaths, mvp.assists, mvp.score
                ));
            }
            if (topKiller != null && topKiller.kills > 0) {
                lines.add(Component.translatable(
                        "msg.breachable.summary_top_kills",
                        topKiller.name, topKiller.kills, Math.round(topKiller.damage)
                ));
            }
            int limit = Math.min(sorted.size(), 8);
            for (int i = 0; i < limit; i++) {
                StatEntry s = sorted.get(i);
                String tCol = s.team.equals("ATK") ? "§6" : (s.team.equals("DEF") ? "§b" : "§7");
                lines.add(Component.literal(
                        "§7#" + (i + 1) + " " + tCol + "[" + s.team + "] §f" + s.name
                                + " §7— §a" + s.kills + "§7/§c" + s.deaths + "§7/§e" + s.assists
                                + " §7| §f" + Math.round(s.damage) + " DMG §7| §e" + s.score + " PTS"
                ));
            }
        } else {
            if (mvp != null) {
                lines.add(Component.translatable(
                        "msg.breachable.summary_round_mvp",
                        roundNumber, mvp.name, mvp.kills, mvp.assists, mvp.score
                ));
            }
            if (topKiller != null && topKiller.kills > 0 && (mvp == null || !topKiller.uuid.equals(mvp.uuid))) {
                lines.add(Component.translatable(
                        "msg.breachable.summary_top_kills",
                        topKiller.name, topKiller.kills, Math.round(topKiller.damage)
                ));
            }
        }

        for (ServerPlayer sp : level.getServer().getPlayerList().getPlayers()) {
            for (Component line : lines) {
                sp.sendSystemMessage(line);
            }
        }
    }

    @Nullable
    public static Entity resolveAttackerEntity(DamageSource source) {
        Entity attacker = source.getEntity();
        if (attacker instanceof ServerPlayer || attacker instanceof SquadMinionEntity) return attacker;
        Entity direct = source.getDirectEntity();
        if (direct instanceof ServerPlayer || direct instanceof SquadMinionEntity) return direct;
        if (direct instanceof Projectile proj) {
            Entity owner = proj.getOwner();
            if (owner instanceof ServerPlayer || owner instanceof SquadMinionEntity) return owner;
        }
        return null;
    }

    @Nullable
    public static ServerPlayer resolveAttacker(DamageSource source) {
        Entity attacker = source.getEntity();
        if (attacker instanceof ServerPlayer sp) return sp;
        Entity direct = source.getDirectEntity();
        if (direct instanceof ServerPlayer sp) return sp;
        if (direct instanceof Projectile proj && proj.getOwner() instanceof ServerPlayer sp) {
            return sp;
        }
        return null;
    }

    @Nullable
    private static StatEntry findTopKiller(List<StatEntry> sorted) {
        StatEntry best = null;
        for (StatEntry s : sorted) {
            if (best == null || s.kills > best.kills || (s.kills == best.kills && s.damage > best.damage)) {
                best = s;
            }
        }
        return best;
    }

    private static StatEntry getOrCreate(Map<UUID, StatEntry> map, UUID uuid, String name, String team) {
        StatEntry entry = map.get(uuid);
        if (entry == null) {
            entry = new StatEntry(uuid, name, team);
            map.put(uuid, entry);
        } else {
            if (name != null && !name.isEmpty()) entry.name = name;
            if (team != null && (team.equals("ATK") || team.equals("DEF"))) entry.team = team;
        }
        return entry;
    }

    private static String findKnownName(UUID uuid) {
        StatEntry m = MATCH_STATS.get(uuid);
        if (m != null && m.name != null && !m.name.isEmpty()) return m.name;
        StatEntry r = ROUND_STATS.get(uuid);
        if (r != null && r.name != null && !r.name.isEmpty()) return r.name;
        return "Player";
    }
}
