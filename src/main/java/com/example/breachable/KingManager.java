package com.example.breachable;

import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Server engine for the Chess King Kit (Wave 26):
 * 1. King's Crown (Strong 3D Helmet) + Instant Checkmate Match Rule:
 *    - Any combatant wearing or carrying the King's Crown during a match round is locked in as that team's KING.
 *    - If a King dies during PREP / ACTION / PLANTED, their team IMMEDIATELY loses the round ("CHECKMATE!").
 * 2. Grandmaster Command Console (Idee 4):
 *    - Mode 0 — Gambit Tempo (Opferzug): King anchors briefly (2.5s slow) -> ALL living teammates get 8s Speed II,
 *      steady hands (+Sanity), and optional Absorption boost.
 *    - Mode 1 — Tactical Pin (Fesselung): King targets a wall/sector up to 42 blocks away -> creates a 6.5-block
 *      Pin Zone (6s) that slows enemies inside and pings them through walls in 3D whenever they move!
 *    - Royal Synergy: Wearing King's Crown grants -25% cooldown and +20% Pin radius.
 */
public final class KingManager {
    private static final class ActiveTempo {
        final ServerLevel level;
        final UUID kingUuid;
        final String kingName;
        final String teamSide;      // "ATK", "DEF", or ""
        final String scoreTeam;
        final long endsAtTick;
        final int totalTicks;

        ActiveTempo(ServerLevel level, UUID kingUuid, String kingName, String teamSide, String scoreTeam, long endsAtTick, int totalTicks) {
            this.level = level;
            this.kingUuid = kingUuid;
            this.kingName = kingName;
            this.teamSide = teamSide;
            this.scoreTeam = scoreTeam;
            this.endsAtTick = endsAtTick;
            this.totalTicks = totalTicks;
        }
    }

    private static final class ActivePinMarker {
        double x, y, z;
        final String targetName;
        long expiresAtTick;
        final int maxTicks;

        ActivePinMarker(double x, double y, double z, String targetName, long now, int maxTicks) {
            this.x = x; this.y = y; this.z = z;
            this.targetName = targetName;
            this.expiresAtTick = now + maxTicks;
            this.maxTicks = maxTicks;
        }
    }

    private static final class ActivePinZone {
        final ServerLevel level;
        final UUID kingUuid;
        final String kingName;
        final String teamSide;
        final String scoreTeam;
        final Vec3 center;
        final double radius;
        final long endsAtTick;
        final int totalTicks;
        final Map<UUID, Vec3> trackedPositions = new HashMap<>();
        final Map<UUID, ActivePinMarker> markers = new HashMap<>();

        ActivePinZone(ServerLevel level, UUID kingUuid, String kingName, String teamSide, String scoreTeam,
                      Vec3 center, double radius, long endsAtTick, int totalTicks) {
            this.level = level;
            this.kingUuid = kingUuid;
            this.kingName = kingName;
            this.teamSide = teamSide;
            this.scoreTeam = scoreTeam;
            this.center = center;
            this.radius = radius;
            this.endsAtTick = endsAtTick;
            this.totalTicks = totalTicks;
        }
    }

    // Tracks everyone locked in as a King during the current match round (bound strictly to roundNumber + combat phase!)
    private static final Map<UUID, String> ROUND_KINGS = new HashMap<>();
    private static int trackedRoundNumber = -1;

    private static boolean isCombatPhase() {
        MatchManager.Phase ph = MatchManager.getPhase();
        return ph == MatchManager.Phase.PREP || ph == MatchManager.Phase.ACTION || ph == MatchManager.Phase.PLANTED;
    }
    // Per-player selected command mode on Grandmaster Console: 0 = TEMPO, 1 = PIN
    private static final Map<UUID, Integer> SELECTED_MODE = new HashMap<>();
    // EMP jamming timestamps per player
    private static final Map<UUID, Long> EMP_JAMMED_UNTIL = new HashMap<>();
    // Active team commands
    private static final List<ActiveTempo> ACTIVE_TEMPOS = new ArrayList<>();
    private static final List<ActivePinZone> ACTIVE_PINS = new ArrayList<>();

    private KingManager() {}

    public static boolean isWearingCrown(LivingEntity entity) {
        return entity.getItemBySlot(EquipmentSlot.HEAD).is(Breachable.KING_CROWN_ITEM.get());
    }

    /**
     * Returns true if a friendly King's Gambit Tempo command is currently active for the given player.
     * Used by BadCompositionManager to let Tempo-buffed players resist/bypass SCP-012 compulsion.
     */
    public static boolean isTempoActiveForPlayer(@Nullable ServerPlayer player) {
        if (player == null || !Wave8Config.KING_KIT_ENABLED.get() || ACTIVE_TEMPOS.isEmpty()) {
            return false;
        }
        long now = player.serverLevel().getServer().getTickCount();
        for (ActiveTempo t : ACTIVE_TEMPOS) {
            if (now >= t.endsAtTick || t.level != player.serverLevel()) continue;
            if (isTeammate(t.kingUuid, t.teamSide, t.scoreTeam, player)) {
                return true;
            }
        }
        return false;
    }

    /** Returns true if the given combatant is currently locked in as a round King or wearing/carrying the Crown. */
    public static boolean isActiveRoundKing(UUID uuid, @Nullable LivingEntity entity) {
        if (!Wave8Config.KING_KIT_ENABLED.get()) return false;
        if (isCombatPhase() && trackedRoundNumber == MatchManager.getRoundNumber() && ROUND_KINGS.containsKey(uuid)) {
            return true;
        }
        return entity != null && isCarryingOrWearingCrown(entity);
    }

    public static boolean isCarryingOrWearingCrown(LivingEntity entity) {
        if (isWearingCrown(entity)) return true;
        if (entity instanceof Player p) {
            if (p.getMainHandItem().is(Breachable.KING_CROWN_ITEM.get())
                    || p.getOffhandItem().is(Breachable.KING_CROWN_ITEM.get())) {
                return true;
            }
            for (int i = 0; i < p.getInventory().getContainerSize(); i++) {
                if (p.getInventory().getItem(i).is(Breachable.KING_CROWN_ITEM.get())) {
                    return true;
                }
            }
        }
        return false;
    }

    public static void clearRoundState(@Nullable ServerLevel level) {
        ROUND_KINGS.clear();
        trackedRoundNumber = -1;
        ACTIVE_TEMPOS.clear();
        ACTIVE_PINS.clear();
        EMP_JAMMED_UNTIL.clear();
        if (level != null) {
            MinecraftServer srv = level.getServer();
            for (ServerPlayer sp : srv.getPlayerList().getPlayers()) {
                PacketDistributor.sendToPlayer(sp, GrandmasterSyncPayload.empty());
            }
        }
    }

    public static void clearAll() {
        ROUND_KINGS.clear();
        trackedRoundNumber = -1;
        ACTIVE_TEMPOS.clear();
        ACTIVE_PINS.clear();
        EMP_JAMMED_UNTIL.clear();
    }

    /** Called ONLY during active combat phases (PREP/ACTION/PLANTED) to register living Crown wearers as Kings. */
    public static void scanRoundKings(ServerLevel level) {
        if (!Wave8Config.KING_KIT_ENABLED.get() || !Wave8Config.KING_CHECKMATE_ON_DEATH.get()) return;
        if (!isCombatPhase()) {
            ROUND_KINGS.clear();
            trackedRoundNumber = -1;
            return;
        }
        int curRound = MatchManager.getRoundNumber();
        if (curRound != trackedRoundNumber) {
            ROUND_KINGS.clear();
            trackedRoundNumber = curRound;
        }
        for (ServerPlayer sp : level.players()) {
            if (!sp.isAlive() || sp.isSpectator()) continue;
            if (!MatchManager.isPlayerAliveInRound(sp.getUUID())) continue;
            String side = MatchManager.getPlayerTeam(sp.getUUID());
            if (!"ATK".equals(side) && !"DEF".equals(side)) continue;
            if (isCarryingOrWearingCrown(sp) && !ROUND_KINGS.containsKey(sp.getUUID())) {
                ROUND_KINGS.put(sp.getUUID(), side);
                sp.displayClientMessage(Component.translatable("msg.breachable.king_designated"), true);
            }
        }
        for (Entity e : level.getAllEntities()) {
            if (e instanceof SquadMinionEntity bot && bot.isMatchBot() && bot.isAlive()) {
                if (!MatchManager.isPlayerAliveInRound(bot.getUUID())) continue;
                String side = bot.getMatchSide();
                if (("ATK".equals(side) || "DEF".equals(side)) && isCarryingOrWearingCrown(bot)) {
                    ROUND_KINGS.putIfAbsent(bot.getUUID(), side);
                }
            }
        }
    }

    /**
     * Called from MatchManager.onPlayerDeath(...) right before checkEliminationWin(...).
     * Returns the winning side ("ATK" or "DEF") if a King just fell (CHECKMATE!), or null otherwise.
     */
    @Nullable
    public static String onCombatantEliminated(
            ServerLevel level, LivingEntity victim, UUID victimId, String victimName, String victimSide
    ) {
        if (!Wave8Config.KING_KIT_ENABLED.get() || !Wave8Config.KING_CHECKMATE_ON_DEATH.get()) {
            return null;
        }
        if (!"ATK".equals(victimSide) && !"DEF".equals(victimSide)) {
            return null;
        }
        if (!isCombatPhase()) {
            ROUND_KINGS.clear();
            trackedRoundNumber = -1;
            return null;
        }
        int curRound = MatchManager.getRoundNumber();
        if (curRound != trackedRoundNumber) {
            ROUND_KINGS.clear();
            trackedRoundNumber = curRound;
        }
        String registeredSide = ROUND_KINGS.remove(victimId);
        boolean wasKing = victimSide.equals(registeredSide) || isCarryingOrWearingCrown(victim);
        if (!wasKing) {
            return null;
        }

        // Dramatic Checkmate audiovisual burst!
        Vec3 pos = victim.position().add(0.0, 1.2, 0.0);
        level.sendParticles(ParticleTypes.TOTEM_OF_UNDYING, pos.x, pos.y, pos.z, 36, 0.55, 0.75, 0.55, 0.35);
        level.sendParticles(ParticleTypes.END_ROD, pos.x, pos.y + 0.4, pos.z, 22, 0.45, 0.65, 0.45, 0.14);
        for (ServerPlayer sp : level.getServer().getPlayerList().getPlayers()) {
            sp.playNotifySound(SoundEvents.BELL_RESONATE, SoundSource.MASTER, 1.0F, 0.78F);
            sp.playNotifySound(SoundEvents.WITHER_DEATH, SoundSource.MASTER, 0.45F, 1.25F);
            sp.sendSystemMessage(Component.translatable(
                    "ATK".equals(victimSide) ? "msg.breachable.checkmate_atk_king" : "msg.breachable.checkmate_def_king",
                    victimName
            ));
        }

        return "ATK".equals(victimSide) ? "DEF" : "ATK";
    }

    public static void cycleCommandMode(ServerPlayer player) {
        int next = (SELECTED_MODE.getOrDefault(player.getUUID(), 0) + 1) % 2;
        SELECTED_MODE.put(player.getUUID(), next);
        player.playNotifySound(SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.PLAYERS, 0.75F, next == 0 ? 1.35F : 1.05F);
        player.displayClientMessage(
                Component.translatable(next == 0 ? "msg.breachable.grandmaster_mode_tempo" : "msg.breachable.grandmaster_mode_pin"),
                true
        );
    }

    public static void triggerCommand(ServerPlayer king, ItemStack stack) {
        ServerLevel level = king.serverLevel();
        long now = level.getServer().getTickCount();

        if (Wave8Config.KING_REQUIRE_CROWN_FOR_COMMANDS.get() && !isWearingCrown(king)) {
            king.displayClientMessage(Component.translatable("msg.breachable.grandmaster_need_crown"), true);
            return;
        }
        if (now < EMP_JAMMED_UNTIL.getOrDefault(king.getUUID(), 0L)) {
            king.displayClientMessage(Component.translatable("msg.breachable.grandmaster_emp_jammed"), true);
            level.playSound(null, king.blockPosition(), SoundEvents.FIRE_EXTINGUISH, SoundSource.PLAYERS, 0.6F, 1.4F);
            return;
        }
        if (king.getCooldowns().isOnCooldown(stack.getItem())) {
            return;
        }

        boolean hasCrown = isWearingCrown(king);
        int baseCd = Math.max(40, Wave8Config.KING_COMMAND_COOLDOWN_TICKS.get());
        int finalCd = hasCrown
                ? Math.max(40, (int) Math.round(baseCd * (1.0 - Wave8Config.KING_CROWN_COOLDOWN_REDUCTION.get())))
                : baseCd;

        String teamSide = MatchManager.getPlayerTeam(king.getUUID());
        if (!"ATK".equals(teamSide) && !"DEF".equals(teamSide)) teamSide = "";
        String scoreTeam = king.getTeam() != null ? king.getTeam().getName() : "";
        String kingName = king.getGameProfile().getName();

        int mode = SELECTED_MODE.getOrDefault(king.getUUID(), 0);
        if (mode == 0) {
            executeTempoCommand(level, king, kingName, teamSide, scoreTeam, now);
        } else {
            executePinCommand(level, king, kingName, teamSide, scoreTeam, hasCrown, now);
        }

        king.getCooldowns().addCooldown(stack.getItem(), finalCd);
    }

    private static void executeTempoCommand(
            ServerLevel level, ServerPlayer king, String kingName, String teamSide, String scoreTeam, long now
    ) {
        int duration = Math.max(40, Wave8Config.KING_TEMPO_DURATION_TICKS.get());
        int selfSlow = Math.max(0, Wave8Config.KING_TEMPO_SELF_SLOW_TICKS.get());
        float sanityBoost = Wave8Config.KING_TEMPO_SANITY_BOOST.get().floatValue();
        boolean grantAbs = Wave8Config.KING_TEMPO_GRANT_ABSORPTION.get();

        // Gambit sacrifice: the King briefly plants their feet
        if (selfSlow > 0) {
            king.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, selfSlow, 2, false, true, true));
        }
        level.sendParticles(ParticleTypes.END_ROD, king.getX(), king.getY() + 1.1, king.getZ(), 20, 0.4, 0.5, 0.4, 0.08);
        level.playSound(null, king.blockPosition(), SoundEvents.BELL_BLOCK, SoundSource.PLAYERS, 0.9F, 1.35F);

        int buffedCount = 0;
        for (ServerPlayer sp : level.players()) {
            if (!sp.isAlive() || sp.isSpectator()) continue;
            if (!isTeammate(king.getUUID(), teamSide, scoreTeam, sp)) continue;

            // Boost all teammates (and give King steady hands too, while teammates get full Speed II!)
            if (!sp.getUUID().equals(king.getUUID())) {
                sp.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED, duration, 1, false, true, true));
                if (grantAbs) {
                    sp.addEffect(new MobEffectInstance(MobEffects.ABSORPTION, duration, 0, false, true, true));
                }
                buffedCount++;
            } else if (grantAbs) {
                sp.addEffect(new MobEffectInstance(MobEffects.ABSORPTION, duration, 0, false, true, true));
            }

            if (sanityBoost > 0.0F) {
                SanityManager.addSanity(sp, sanityBoost);
            }
            // Bad Doctor Counter: King's Gambit Tempo cures all diseases across the team!
            BadDoctorManager.cureEntity(level, sp, "msg.breachable.bad_doctor.cured_king");
            sp.playNotifySound(SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 0.9F, 1.25F);
            sp.displayClientMessage(Component.translatable("msg.breachable.grandmaster_tempo_triggered", kingName), true);
            level.sendParticles(ParticleTypes.GLOW, sp.getX(), sp.getY() + 1.1, sp.getZ(), 10, 0.3, 0.5, 0.3, 0.04);
        }

        // Also buff friendly Squad/Match Bots!
        for (Entity e : level.getAllEntities()) {
            if (e instanceof SquadMinionEntity bot && bot.isAlive()) {
                if (isTeammateEntity(king.getUUID(), teamSide, scoreTeam, bot)) {
                    bot.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED, duration, 1, false, true, true));
                    BadDoctorManager.cureEntity(level, bot, "msg.breachable.bad_doctor.cured_king");
                    buffedCount++;
                }
            }
        }

        ACTIVE_TEMPOS.removeIf(t -> t.kingUuid.equals(king.getUUID()));
        ACTIVE_TEMPOS.add(new ActiveTempo(level, king.getUUID(), kingName, teamSide, scoreTeam, now + duration, duration));
    }

    private static void executePinCommand(
            ServerLevel level, ServerPlayer king, String kingName, String teamSide, String scoreTeam, boolean hasCrown, long now
    ) {
        double range = Math.max(8.0, Wave8Config.KING_PIN_RANGE_BLOCKS.get());
        Vec3 eye = king.getEyePosition();
        Vec3 end = eye.add(king.getLookAngle().normalize().scale(range));
        BlockHitResult hit = level.clip(new ClipContext(eye, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, king));
        Vec3 targetCenter = hit.getType() == HitResult.Type.BLOCK ? hit.getLocation() : end;

        double baseRadius = Math.max(2.0, Wave8Config.KING_PIN_RADIUS_BLOCKS.get());
        double radius = hasCrown ? baseRadius * (1.0 + Wave8Config.KING_CROWN_PIN_RADIUS_BONUS.get()) : baseRadius;
        int duration = Math.max(40, Wave8Config.KING_PIN_DURATION_TICKS.get());

        ActivePinZone zone = new ActivePinZone(level, king.getUUID(), kingName, teamSide, scoreTeam, targetCenter, radius, now + duration, duration);

        // Immediately snapshot & slow enemies inside the Pin Zone!
        int slowTicks = Math.max(20, Wave8Config.KING_PIN_SLOW_TICKS.get());
        int caught = 0;
        AABB box = new AABB(targetCenter, targetCenter).inflate(radius);
        for (LivingEntity ent : level.getEntitiesOfClass(LivingEntity.class, box)) {
            if (!ent.isAlive() || ent.isSpectator()) continue;
            if (ent.position().distanceToSqr(targetCenter) > radius * radius) continue;
            if (!isEnemyEntity(king.getUUID(), teamSide, scoreTeam, ent)) continue;

            ent.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, slowTicks, 1, false, true, true));
            zone.trackedPositions.put(ent.getUUID(), ent.position());
            caught++;
            if (ent instanceof ServerPlayer esp) {
                esp.playNotifySound(SoundEvents.ELDER_GUARDIAN_CURSE, SoundSource.PLAYERS, 0.45F, 1.55F);
                esp.displayClientMessage(Component.translatable("msg.breachable.grandmaster_you_pinned"), true);
            }
        }

        ACTIVE_PINS.removeIf(p -> p.kingUuid.equals(king.getUUID()));
        ACTIVE_PINS.add(zone);

        spawnPinRingParticles(level, targetCenter, radius);
        level.playSound(null, king.blockPosition(), SoundEvents.BEACON_ACTIVATE, SoundSource.PLAYERS, 0.85F, 1.45F);
        king.displayClientMessage(Component.translatable("msg.breachable.grandmaster_pin_deployed", caught), true);
    }

    public static int onEmpPulse(ServerLevel level, Vec3 center, double radius, int disableTicks) {
        double rSq = radius * radius;
        long until = level.getServer().getTickCount() + disableTicks;
        int affected = 0;
        for (ServerPlayer sp : level.players()) {
            if (!sp.isAlive() || sp.isSpectator()) continue;
            if (sp.position().distanceToSqr(center) > rSq) continue;
            boolean hasConsole = sp.getMainHandItem().is(Breachable.GRANDMASTER_CONSOLE_ITEM.get())
                    || sp.getOffhandItem().is(Breachable.GRANDMASTER_CONSOLE_ITEM.get());
            if (!hasConsole) {
                for (int i = 0; i < sp.getInventory().getContainerSize(); i++) {
                    if (sp.getInventory().getItem(i).is(Breachable.GRANDMASTER_CONSOLE_ITEM.get())) {
                        hasConsole = true;
                        break;
                    }
                }
            }
            if (hasConsole) {
                EMP_JAMMED_UNTIL.put(sp.getUUID(), Math.max(EMP_JAMMED_UNTIL.getOrDefault(sp.getUUID(), 0L), until));
                affected++;
            }
        }
        return affected;
    }

    public static void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        UUID id = event.getEntity().getUUID();
        SELECTED_MODE.remove(id);
        EMP_JAMMED_UNTIL.remove(id);
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        if (!Wave8Config.KING_KIT_ENABLED.get()) return;
        long now = event.getServer().getTickCount();
        if (now % 5 != 0) return;

        // Strictly clear stale Kings outside combat phases; only scan during active PREP/ACTION/PLANTED rounds!
        if (!isCombatPhase()) {
            if (!ROUND_KINGS.isEmpty()) {
                ROUND_KINGS.clear();
                trackedRoundNumber = -1;
            }
        } else if (now % 20 == 0) {
            for (ServerLevel level : event.getServer().getAllLevels()) {
                scanRoundKings(level);
            }
        }

        // Expire finished Tempos
        ACTIVE_TEMPOS.removeIf(t -> now >= t.endsAtTick);

        // Update active Pin Zones: check movement of pinned enemies -> fire 3D wall-ping!
        int markerDur = Math.max(20, Wave8Config.KING_PIN_MARKER_DURATION_TICKS.get());
        Iterator<ActivePinZone> pit = ACTIVE_PINS.iterator();
        while (pit.hasNext()) {
            ActivePinZone zone = pit.next();
            boolean zoneActive = now < zone.endsAtTick;

            if (zoneActive) {
                if (now % 15 == 0) {
                    spawnPinRingParticles(zone.level, zone.center, zone.radius);
                }
                AABB box = new AABB(zone.center, zone.center).inflate(zone.radius + 1.0);
                for (LivingEntity ent : zone.level.getEntitiesOfClass(LivingEntity.class, box)) {
                    if (!ent.isAlive() || ent.isSpectator()) continue;
                    if (ent.position().distanceToSqr(zone.center) > zone.radius * zone.radius) continue;
                    if (!isEnemyEntity(zone.kingUuid, zone.teamSide, zone.scoreTeam, ent)) continue;

                    Vec3 prev = zone.trackedPositions.get(ent.getUUID());
                    Vec3 cur = ent.position();
                    if (prev == null) {
                        zone.trackedPositions.put(ent.getUUID(), cur);
                        ent.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 30, 1, false, true, true));
                    } else {
                        double horizDistSq = (cur.x - prev.x) * (cur.x - prev.x) + (cur.z - prev.z) * (cur.z - prev.z);
                        if (horizDistSq > 0.025) { // Moved > ~0.16 blocks while Pinned!
                            zone.trackedPositions.put(ent.getUUID(), cur);
                            String tName = ent instanceof ServerPlayer sp ? sp.getGameProfile().getName() : ent.getDisplayName().getString();
                            zone.markers.put(ent.getUUID(), new ActivePinMarker(
                                    cur.x, cur.y + ent.getBbHeight() * 0.72, cur.z, tName, now, markerDur
                            ));
                            // Pin-Zone movement ping also activates the 5s Siphon Breacher wall-latch window!
                            SiphonWhipManager.recordIntelMark(zone.level, zone.kingUuid, zone.teamSide, ent.getUUID());
                        }
                    }
                }
            }

            zone.markers.values().removeIf(m -> now >= m.expiresAtTick);
            if (!zoneActive && zone.markers.isEmpty()) {
                pit.remove();
            }
        }

        // Sync HUD + 3D Pin Markers to relevant players
        if (ACTIVE_TEMPOS.isEmpty() && ACTIVE_PINS.isEmpty()) {
            return;
        }
        for (ServerPlayer viewer : event.getServer().getPlayerList().getPlayers()) {
            if (!viewer.isAlive()) continue;
            int bannerMode = 0;
            int remTicks = 0;
            int totTicks = 1;
            String kingName = "";
            List<GrandmasterSyncPayload.PinMarker> pinMarkers = new ArrayList<>();

            // Check if viewer is currently inside an enemy Pin Zone
            for (ActivePinZone z : ACTIVE_PINS) {
                if (now >= z.endsAtTick || z.level != viewer.serverLevel()) continue;
                if (isEnemyEntity(z.kingUuid, z.teamSide, z.scoreTeam, viewer)
                        && viewer.position().distanceToSqr(z.center) <= z.radius * z.radius) {
                    bannerMode = 3;
                    remTicks = (int) Math.max(1, z.endsAtTick - now);
                    totTicks = z.totalTicks;
                    kingName = z.kingName;
                    break;
                }
            }

            // Collect friendly 3D Pin Markers + friendly Pin banner
            for (ActivePinZone z : ACTIVE_PINS) {
                if (z.level != viewer.serverLevel()) continue;
                if (!isTeammate(z.kingUuid, z.teamSide, z.scoreTeam, viewer)) continue;
                for (ActivePinMarker m : z.markers.values()) {
                    int rem = (int) Math.max(1, m.expiresAtTick - now);
                    pinMarkers.add(new GrandmasterSyncPayload.PinMarker(m.x, m.y, m.z, m.targetName, rem, m.maxTicks));
                }
                if (bannerMode == 0 && now < z.endsAtTick) {
                    bannerMode = 2;
                    remTicks = (int) Math.max(1, z.endsAtTick - now);
                    totTicks = z.totalTicks;
                    kingName = z.kingName;
                }
            }

            // Check friendly Tempo Buff banner
            if (bannerMode == 0) {
                for (ActiveTempo t : ACTIVE_TEMPOS) {
                    if (t.level != viewer.serverLevel()) continue;
                    if (!isTeammate(t.kingUuid, t.teamSide, t.scoreTeam, viewer)) continue;
                    bannerMode = 1;
                    remTicks = (int) Math.max(1, t.endsAtTick - now);
                    totTicks = t.totalTicks;
                    kingName = t.kingName;
                    break;
                }
            }

            if (bannerMode != 0 || !pinMarkers.isEmpty()) {
                PacketDistributor.sendToPlayer(viewer, new GrandmasterSyncPayload(bannerMode, remTicks, totTicks, kingName, pinMarkers));
            }
        }
    }

    private static void spawnPinRingParticles(ServerLevel level, Vec3 center, double radius) {
        int pts = 24;
        for (int i = 0; i < pts; i++) {
            double ang = (Math.PI * 2.0 * i) / pts;
            double px = center.x + Math.cos(ang) * radius;
            double pz = center.z + Math.sin(ang) * radius;
            level.sendParticles(ParticleTypes.FLAME, px, center.y + 0.15, pz, 1, 0.02, 0.08, 0.02, 0.01);
        }
        level.sendParticles(ParticleTypes.END_ROD, center.x, center.y + 0.6, center.z, 6, 0.25, 0.6, 0.25, 0.02);
    }

    private static boolean isTeammate(UUID kingUuid, String kingSide, String kingScoreTeam, ServerPlayer candidate) {
        if (candidate.getUUID().equals(kingUuid)) return true;
        if ("ATK".equals(kingSide) || "DEF".equals(kingSide)) {
            return kingSide.equals(MatchManager.getPlayerTeam(candidate.getUUID()));
        }
        if (!kingScoreTeam.isEmpty() && candidate.getTeam() != null) {
            return kingScoreTeam.equals(candidate.getTeam().getName());
        }
        return false;
    }

    private static boolean isTeammateEntity(UUID kingUuid, String kingSide, String kingScoreTeam, LivingEntity candidate) {
        if (candidate.getUUID().equals(kingUuid)) return true;
        if ("ATK".equals(kingSide) || "DEF".equals(kingSide)) {
            return kingSide.equals(MatchManager.getCombatantTeam(candidate.getUUID()));
        }
        if (!kingScoreTeam.isEmpty() && candidate.getTeam() != null) {
            return kingScoreTeam.equals(candidate.getTeam().getName());
        }
        return false;
    }

    private static boolean isEnemyEntity(UUID kingUuid, String kingSide, String kingScoreTeam, LivingEntity candidate) {
        if (candidate.getUUID().equals(kingUuid)) return false;
        if ("ATK".equals(kingSide) || "DEF".equals(kingSide)) {
            String cSide = MatchManager.getCombatantTeam(candidate.getUUID());
            if ("ATK".equals(cSide) || "DEF".equals(cSide)) {
                return !kingSide.equals(cSide);
            }
            return false;
        }
        if (!kingScoreTeam.isEmpty() && candidate.getTeam() != null) {
            return !kingScoreTeam.equals(candidate.getTeam().getName());
        }
        // In Freeplay (no match/scoreboard team): target other players & hostile/squad entities!
        return candidate instanceof Player || candidate instanceof SquadMinionEntity;
    }
}
