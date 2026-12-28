package com.example.breachable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Server engine for Regicide (DEF King Hard-Counter — Wave 28a):
 * 1. Hold Right-Click on Regicide Gambit Link (3.0s) with LoS (including transparent side of intact Mira windows!)
 *    -> target receives immediate targeting warning; Mira glass emits a subtle crimson-gold glint.
 * 2. Soft decay on brief sight break; max 1 completed lock per live match round.
 * 3. Shift + Right-Click while locked triggers a 2.5s Sacrifice Sequence (global chess gong, glowing beacon,
 *    interruptible by killing Regicide or EMP grenade).
 * 4. On completion, both Regicide and target die with deterministic 1v1 + King rules:
 *    - Target is King -> DEF ALWAYS wins (Checkmate overrides 1v1 & planted bomb!).
 *    - 1v1 & no plant -> DRAW (round scoreboard unchanged!).
 *    - 1v1 & bomb planted -> ATK wins!
 */
public final class RegicideManager {
    private static final DustParticleOptions CRIMSON_GLINT = new DustParticleOptions(new Vector3f(1.0F, 0.18F, 0.22F), 0.9F);
    private static final DustParticleOptions GOLD_BEACON = new DustParticleOptions(new Vector3f(1.0F, 0.78F, 0.16F), 1.35F);

    private static final class RegicideSession {
        final ResourceKey<Level> dimension;
        final UUID regicideUuid;
        String regicideName;

        // Current locking candidate
        @Nullable UUID lockingTargetUuid = null;
        String lockingTargetName = "";
        int lockTicks = 0;
        boolean lockingThroughMira = false;
        boolean lockingTargetIsKing = false;
        long lastChannelTick = -100L;

        // Completed lock
        @Nullable UUID lockedTargetUuid = null;
        String lockedTargetName = "";
        boolean lockedTargetIsKing = false;
        boolean lockSpentThisRound = false;

        // Active 2.5s sacrifice sequence
        boolean sacrificing = false;
        int sacrificeRemTicks = 0;
        int sacrificeMaxTicks = 50;

        RegicideSession(ResourceKey<Level> dimension, UUID regicideUuid, String regicideName) {
            this.dimension = dimension;
            this.regicideUuid = regicideUuid;
            this.regicideName = regicideName;
        }
    }

    private record LosResult(boolean visible, boolean throughMira, @Nullable Vec3 miraGlintPos) {}

    private static final Map<UUID, RegicideSession> SESSIONS = new HashMap<>();
    private static final Map<UUID, Long> EMP_JAMMED_UNTIL = new HashMap<>();
    private static final Set<UUID> ACTIVE_RECEIVERS = new HashSet<>();

    private RegicideManager() {}

    public static boolean hasCompletedLock(UUID regicideUuid) {
        RegicideSession s = SESSIONS.get(regicideUuid);
        return s != null && s.lockedTargetUuid != null;
    }

    public static boolean isSacrificing(UUID regicideUuid) {
        RegicideSession s = SESSIONS.get(regicideUuid);
        return s != null && s.sacrificing;
    }

    public static boolean canStartLock(ServerPlayer player) {
        if (!Wave8Config.REGICIDE_ENABLED.get()) return false;
        ServerLevel level = player.serverLevel();
        long now = level.getServer().getTickCount();
        if (now < EMP_JAMMED_UNTIL.getOrDefault(player.getUUID(), 0L)) {
            player.displayClientMessage(Component.translatable("msg.breachable.regicide.emp_jammed"), true);
            return false;
        }
        RegicideSession s = SESSIONS.get(player.getUUID());
        if (s != null && s.sacrificing) {
            return false;
        }
        if (s != null && s.lockSpentThisRound && Wave8Config.REGICIDE_ONE_LOCK_PER_ROUND.get() && isLiveMatchRound()) {
            player.displayClientMessage(Component.translatable("msg.breachable.regicide.lock_spent"), true);
            return false;
        }
        return true;
    }

    public static void onChannelLockTick(ServerPlayer player) {
        if (!Wave8Config.REGICIDE_ENABLED.get()) return;
        if (!player.isAlive() || player.isSpectator()) return;
        ServerLevel level = player.serverLevel();
        long now = level.getServer().getTickCount();

        if (now < EMP_JAMMED_UNTIL.getOrDefault(player.getUUID(), 0L)) {
            player.displayClientMessage(Component.translatable("msg.breachable.regicide.emp_jammed"), true);
            player.stopUsingItem();
            return;
        }

        RegicideSession session = SESSIONS.computeIfAbsent(
                player.getUUID(),
                id -> new RegicideSession(level.dimension(), id, player.getGameProfile().getName())
        );
        session.regicideName = player.getGameProfile().getName();
        session.lastChannelTick = now;

        if (session.sacrificing || session.lockedTargetUuid != null) {
            return;
        }
        if (session.lockSpentThisRound && Wave8Config.REGICIDE_ONE_LOCK_PER_ROUND.get() && isLiveMatchRound()) {
            player.displayClientMessage(Component.translatable("msg.breachable.regicide.lock_spent"), true);
            player.stopUsingItem();
            return;
        }

        // Slight movement slowdown while aiming through the Gambit Link
        if (now % 5 == 0) {
            player.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 10, 0, false, false, false));
        }

        double maxRange = Wave8Config.REGICIDE_LOCK_RANGE.get();
        int requiredTicks = Math.max(10, Wave8Config.REGICIDE_LOCK_TICKS.get());

        LivingEntity bestTarget = null;
        LosResult bestLos = null;
        double bestScore = -1.0;

        Vec3 eye = player.getEyePosition();
        Vec3 look = player.getLookAngle().normalize();
        double minDot = Math.cos(Math.toRadians(13.5));

        AABB search = new AABB(eye, eye).inflate(maxRange);
        for (LivingEntity cand : level.getEntitiesOfClass(LivingEntity.class, search)) {
            if (cand == player || !cand.isAlive() || cand.isSpectator()) continue;
            if (!isValidTarget(player, cand)) continue;

            Vec3 chest = cand.position().add(0.0, cand.getBbHeight() * 0.62, 0.0);
            Vec3 to = chest.subtract(eye);
            double dist = to.length();
            if (dist > maxRange || dist < 0.4) continue;
            double dot = to.scale(1.0 / dist).dot(look);
            if (dot < minDot) continue;

            LosResult los = checkLineOfSightWithMira(level, player, eye, cand);
            if (!los.visible()) continue;

            // Prefer staying locked on the current candidate if close
            double bonus = cand.getUUID().equals(session.lockingTargetUuid) ? 0.08 : 0.0;
            double score = dot + bonus;
            if (score > bestScore) {
                bestScore = score;
                bestTarget = cand;
                bestLos = los;
            }
        }

        if (bestTarget != null && bestLos != null) {
            boolean switched = !bestTarget.getUUID().equals(session.lockingTargetUuid);
            if (switched) {
                session.lockingTargetUuid = bestTarget.getUUID();
                session.lockingTargetName = resolveEntityName(bestTarget);
                session.lockTicks = 1;
                if (bestTarget instanceof ServerPlayer tp) {
                    tp.displayClientMessage(Component.translatable("msg.breachable.regicide.target_locking_alert"), true);
                    tp.playNotifySound(SoundEvents.NOTE_BLOCK_PLING.value(), SoundSource.PLAYERS, 0.75F, 0.58F);
                }
            } else {
                session.lockTicks++;
            }
            session.lockingThroughMira = bestLos.throughMira();
            session.lockingTargetIsKing = isTargetKing(bestTarget);

            // Emit subtle crimson glint on the outside of the Mira glass so the target has fair counterplay!
            if (bestLos.throughMira() && bestLos.miraGlintPos() != null && now % 3 == 0) {
                Vec3 g = bestLos.miraGlintPos();
                level.sendParticles(CRIMSON_GLINT, g.x, g.y, g.z, 2, 0.05, 0.05, 0.05, 0.0);
            }

            // Rhythmic lock-on tick audio for both Regicide and target
            if (session.lockTicks % 10 == 0) {
                float pitch = 0.85F + 0.85F * Math.min(1.0F, session.lockTicks / (float) requiredTicks);
                player.playNotifySound(SoundEvents.NOTE_BLOCK_HAT.value(), SoundSource.PLAYERS, 0.45F, pitch);
                if (bestTarget instanceof ServerPlayer tp) {
                    tp.playNotifySound(SoundEvents.NOTE_BLOCK_BASS.value(), SoundSource.PLAYERS, 0.55F, 0.65F + 0.35F * (session.lockTicks / (float) requiredTicks));
                }
            }

            if (session.lockTicks >= requiredTicks) {
                completeLock(level, player, session, bestTarget);
                player.stopUsingItem();
            }
        } else {
            // Soft decay when target slips briefly behind cover
            decayLock(session);
        }
    }

    public static void onStopChanneling(ServerPlayer player) {
        RegicideSession session = SESSIONS.get(player.getUUID());
        if (session != null && session.lockedTargetUuid == null) {
            session.lastChannelTick = -100L;
        }
    }

    private static void completeLock(ServerLevel level, ServerPlayer regicide, RegicideSession session, LivingEntity target) {
        session.lockedTargetUuid = target.getUUID();
        session.lockedTargetName = resolveEntityName(target);
        session.lockedTargetIsKing = isTargetKing(target);
        session.lockingTargetUuid = null;
        session.lockTicks = 0;
        session.lockingThroughMira = false;
        if (isLiveMatchRound()) {
            session.lockSpentThisRound = true;
        }

        regicide.playNotifySound(SoundEvents.ANVIL_PLACE, SoundSource.PLAYERS, 0.75F, 1.45F);
        regicide.playNotifySound(SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS, 0.9F, 1.35F);
        regicide.displayClientMessage(Component.translatable("msg.breachable.regicide.lock_complete", session.lockedTargetName), true);

        if (target instanceof ServerPlayer tp) {
            tp.playNotifySound(SoundEvents.ELDER_GUARDIAN_CURSE, SoundSource.PLAYERS, 0.55F, 1.45F);
            tp.sendSystemMessage(Component.translatable("msg.breachable.regicide.you_are_locked"));
            tp.displayClientMessage(Component.translatable("msg.breachable.regicide.you_are_locked_short"), true);
        }
    }

    public static void tryTriggerSacrifice(ServerPlayer regicide) {
        if (!Wave8Config.REGICIDE_ENABLED.get()) return;
        if (!regicide.isAlive() || regicide.isSpectator()) return;
        ServerLevel level = regicide.serverLevel();
        long now = level.getServer().getTickCount();

        if (now < EMP_JAMMED_UNTIL.getOrDefault(regicide.getUUID(), 0L)) {
            regicide.displayClientMessage(Component.translatable("msg.breachable.regicide.emp_jammed"), true);
            return;
        }

        RegicideSession session = SESSIONS.get(regicide.getUUID());
        if (session == null || session.lockedTargetUuid == null) {
            regicide.displayClientMessage(Component.translatable("msg.breachable.regicide.no_lock"), true);
            regicide.playNotifySound(SoundEvents.NOTE_BLOCK_BASS.value(), SoundSource.PLAYERS, 0.65F, 0.55F);
            return;
        }
        if (session.sacrificing) return;

        LivingEntity target = findLivingByUuid(level, session.lockedTargetUuid);
        if (target == null || !target.isAlive() || target.isSpectator()) {
            clearLock(session);
            regicide.displayClientMessage(Component.translatable("msg.breachable.regicide.target_dead"), true);
            return;
        }

        session.lockedTargetIsKing = isTargetKing(target);
        session.sacrificing = true;
        session.sacrificeMaxTicks = Math.max(10, Wave8Config.REGICIDE_SACRIFICE_TICKS.get());
        session.sacrificeRemTicks = session.sacrificeMaxTicks;

        // Dramatic global GothamChess-style chess sacrifice announcement!
        Component announce = Component.translatable(
                "msg.breachable.regicide.sacrifice_started",
                regicide.getGameProfile().getName(),
                session.lockedTargetName
        );
        for (ServerPlayer sp : level.getServer().getPlayerList().getPlayers()) {
            sp.sendSystemMessage(announce);
            sp.playNotifySound(SoundEvents.BELL_RESONATE, SoundSource.MASTER, 0.95F, 0.72F);
        }
        regicide.addEffect(new MobEffectInstance(MobEffects.GLOWING, session.sacrificeMaxTicks + 10, 0, false, false, true));
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        if (!Wave8Config.REGICIDE_ENABLED.get()) return;
        MinecraftServer server = event.getServer();
        long now = server.getTickCount();

        if (SESSIONS.isEmpty() && ACTIVE_RECEIVERS.isEmpty()) return;

        Iterator<Map.Entry<UUID, RegicideSession>> it = SESSIONS.entrySet().iterator();
        while (it.hasNext()) {
            RegicideSession s = it.next().getValue();
            ServerPlayer regicide = server.getPlayerList().getPlayer(s.regicideUuid);
            ServerLevel level = server.getLevel(s.dimension);

            if (regicide == null || level == null || !regicide.isAlive() || regicide.isSpectator()
                    || !regicide.serverLevel().dimension().equals(s.dimension)) {
                if (s.sacrificing && level != null) {
                    notifySacrificeAborted(level, s, "msg.breachable.regicide.sacrifice_aborted_death");
                }
                if (isLiveMatchRound() && s.lockSpentThisRound) {
                    clearLock(s);
                    s.sacrificing = false;
                } else {
                    it.remove();
                }
                continue;
            }

            // Decay active lock-on progress smoothly when not actively channeling
            if (s.lockedTargetUuid == null && s.lockTicks > 0 && (now - s.lastChannelTick) > 1) {
                decayLock(s);
            }

            // Validate locked target still alive
            if (s.lockedTargetUuid != null) {
                LivingEntity target = findLivingByUuid(level, s.lockedTargetUuid);
                if (target == null || !target.isAlive() || target.isSpectator()) {
                    if (s.sacrificing) {
                        s.sacrificing = false;
                        s.sacrificeRemTicks = 0;
                    }
                    clearLock(s);
                    continue;
                }
                s.lockedTargetIsKing = isTargetKing(target);
            }

            // Tick active 2.5s Sacrifice Sequence
            if (s.sacrificing) {
                // Anchor Regicide strongly during the sacrifice countdown
                if (now % 4 == 0) {
                    regicide.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 10, 4, false, false, false));
                }
                // Dramatic crimson-gold vertical rook pillar VFX
                if (now % 2 == 0) {
                    Vec3 pos = regicide.position();
                    level.sendParticles(GOLD_BEACON, pos.x, pos.y + 1.0, pos.z, 5, 0.35, 0.75, 0.35, 0.02);
                    level.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, pos.x, pos.y + 0.2, pos.z, 3, 0.3, 0.2, 0.3, 0.04);
                }
                if (s.sacrificeRemTicks % 10 == 0 && s.sacrificeRemTicks > 0) {
                    float pitch = 1.0F + 0.6F * (1.0F - (s.sacrificeRemTicks / (float) Math.max(1, s.sacrificeMaxTicks)));
                    level.playSound(null, regicide.blockPosition(), SoundEvents.BEACON_AMBIENT, SoundSource.PLAYERS, 0.85F, pitch);
                }

                s.sacrificeRemTicks--;
                if (s.sacrificeRemTicks <= 0) {
                    LivingEntity target = s.lockedTargetUuid != null ? findLivingByUuid(level, s.lockedTargetUuid) : null;
                    s.sacrificing = false;
                    s.sacrificeRemTicks = 0;
                    clearLock(s);
                    if (target != null && target.isAlive() && !target.isSpectator()) {
                        executeSacrifice(level, regicide, target);
                    }
                }
            }
        }

        // Sync Regicide HUD & victim warnings every 2 ticks
        if (now % 2 == 0) {
            broadcastTelemetry(server);
        }
    }

    private static void executeSacrifice(ServerLevel level, ServerPlayer regicide, LivingEntity target) {
        // Dramatic VFX & audio on both combatants
        Vec3 rPos = regicide.position().add(0.0, 1.0, 0.0);
        Vec3 tPos = target.position().add(0.0, 1.0, 0.0);
        level.sendParticles(ParticleTypes.TOTEM_OF_UNDYING, rPos.x, rPos.y, rPos.z, 28, 0.45, 0.65, 0.45, 0.3);
        level.sendParticles(ParticleTypes.TOTEM_OF_UNDYING, tPos.x, tPos.y, tPos.z, 36, 0.55, 0.75, 0.55, 0.35);
        level.sendParticles(ParticleTypes.EXPLOSION, rPos.x, rPos.y, rPos.z, 2, 0.2, 0.2, 0.2, 0.0);
        level.sendParticles(ParticleTypes.EXPLOSION, tPos.x, tPos.y, tPos.z, 2, 0.2, 0.2, 0.2, 0.0);
        for (ServerPlayer sp : level.getServer().getPlayerList().getPlayers()) {
            sp.playNotifySound(SoundEvents.WITHER_DEATH, SoundSource.MASTER, 0.45F, 1.35F);
            sp.playNotifySound(SoundEvents.LIGHTNING_BOLT_THUNDER, SoundSource.MASTER, 0.55F, 1.15F);
        }

        if (isLiveMatchRound()) {
            MatchManager.handleRegicideSacrifice(level, regicide, target);
        } else {
            // Freeplay / test mode: cleanly kill both
            target.hurt(level.damageSources().magic(), 9999.0F);
            if (target.isAlive()) target.kill();
            regicide.hurt(level.damageSources().magic(), 9999.0F);
            if (regicide.isAlive()) regicide.kill();
        }
    }

    public static int onEmpPulse(ServerLevel level, Vec3 center, double radius, int disableTicks) {
        if (!Wave8Config.REGICIDE_ENABLED.get()) return 0;
        double rSq = radius * radius;
        long now = level.getServer().getTickCount();
        long until = now + Math.max(40, disableTicks);
        int affected = 0;

        for (ServerPlayer sp : level.players()) {
            if (!sp.isAlive() || sp.isSpectator()) continue;
            if (sp.position().distanceToSqr(center) > rSq) continue;
            boolean holds = sp.getMainHandItem().is(Breachable.REGICIDE_LINK_ITEM.get())
                    || sp.getOffhandItem().is(Breachable.REGICIDE_LINK_ITEM.get());
            RegicideSession s = SESSIONS.get(sp.getUUID());
            if (!holds && s == null) continue;

            EMP_JAMMED_UNTIL.put(sp.getUUID(), Math.max(EMP_JAMMED_UNTIL.getOrDefault(sp.getUUID(), 0L), until));
            affected++;
            if (s != null && s.sacrificing) {
                s.sacrificing = false;
                s.sacrificeRemTicks = 0;
                clearLock(s);
                notifySacrificeAborted(level, s, "msg.breachable.regicide.sacrifice_aborted_emp");
            } else if (s != null && s.lockingTargetUuid != null) {
                s.lockingTargetUuid = null;
                s.lockTicks = 0;
            }
            sp.displayClientMessage(Component.translatable("msg.breachable.regicide.emp_jammed"), true);
        }
        return affected;
    }

    public static void onCombatantEliminated(ServerLevel level, UUID deadId) {
        RegicideSession own = SESSIONS.get(deadId);
        if (own != null) {
            if (own.sacrificing) {
                own.sacrificing = false;
                own.sacrificeRemTicks = 0;
                notifySacrificeAborted(level, own, "msg.breachable.regicide.sacrifice_aborted_death");
            }
            clearLock(own);
        }
        for (RegicideSession s : SESSIONS.values()) {
            if (deadId.equals(s.lockedTargetUuid)) {
                s.sacrificing = false;
                s.sacrificeRemTicks = 0;
                clearLock(s);
            }
            if (deadId.equals(s.lockingTargetUuid)) {
                s.lockingTargetUuid = null;
                s.lockTicks = 0;
            }
        }
    }

    public static void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer sp) {
            UUID id = sp.getUUID();
            RegicideSession s = SESSIONS.remove(id);
            if (s != null && s.sacrificing) {
                notifySacrificeAborted(sp.serverLevel(), s, "msg.breachable.regicide.sacrifice_aborted_death");
            }
            EMP_JAMMED_UNTIL.remove(id);
            ACTIVE_RECEIVERS.remove(id);
        }
    }

    public static void clearRoundState(@Nullable ServerLevel level) {
        SESSIONS.clear();
        EMP_JAMMED_UNTIL.clear();
        ACTIVE_RECEIVERS.clear();
        if (level != null) {
            for (ServerPlayer sp : level.getServer().getPlayerList().getPlayers()) {
                PacketDistributor.sendToPlayer(sp, RegicideSyncPayload.empty());
            }
        }
    }

    public static void clearAll() {
        SESSIONS.clear();
        EMP_JAMMED_UNTIL.clear();
        ACTIVE_RECEIVERS.clear();
    }

    private static void notifySacrificeAborted(ServerLevel level, RegicideSession s, String key) {
        Component msg = Component.translatable(key, s.regicideName, s.lockedTargetName);
        for (ServerPlayer sp : level.getServer().getPlayerList().getPlayers()) {
            sp.sendSystemMessage(msg);
            sp.playNotifySound(SoundEvents.SHIELD_BREAK, SoundSource.PLAYERS, 0.85F, 1.1F);
        }
    }

    private static void decayLock(RegicideSession s) {
        if (s.lockTicks > 0) {
            s.lockTicks = Math.max(0, s.lockTicks - 2);
            if (s.lockTicks == 0) {
                s.lockingTargetUuid = null;
                s.lockingTargetName = "";
                s.lockingThroughMira = false;
                s.lockingTargetIsKing = false;
            }
        }
    }

    private static void clearLock(RegicideSession s) {
        s.lockedTargetUuid = null;
        s.lockedTargetName = "";
        s.lockedTargetIsKing = false;
        s.lockingTargetUuid = null;
        s.lockingTargetName = "";
        s.lockTicks = 0;
        s.lockingThroughMira = false;
        s.lockingTargetIsKing = false;
    }

    private static void broadcastTelemetry(MinecraftServer server) {
        int requiredTicks = Math.max(10, Wave8Config.REGICIDE_LOCK_TICKS.get());
        Set<UUID> stillActive = new HashSet<>();

        for (ServerPlayer viewer : server.getPlayerList().getPlayers()) {
            UUID vid = viewer.getUUID();
            RegicideSession own = SESSIONS.get(vid);

            int ownState = 0;
            String targetName = "";
            float lockProg = 0.0F;
            int sacRem = 0;
            int sacMax = 50;
            boolean targetIsKing = false;
            boolean throughMira = false;
            boolean spent = own != null && own.lockSpentThisRound;

            if (own != null) {
                if (own.sacrificing) {
                    ownState = 3;
                    targetName = own.lockedTargetName;
                    lockProg = 1.0F;
                    sacRem = own.sacrificeRemTicks;
                    sacMax = own.sacrificeMaxTicks;
                    targetIsKing = own.lockedTargetIsKing;
                } else if (own.lockedTargetUuid != null) {
                    ownState = 2;
                    targetName = own.lockedTargetName;
                    lockProg = 1.0F;
                    targetIsKing = own.lockedTargetIsKing;
                } else if (own.lockingTargetUuid != null && own.lockTicks > 0) {
                    ownState = 1;
                    targetName = own.lockingTargetName;
                    lockProg = Math.min(1.0F, own.lockTicks / (float) requiredTicks);
                    targetIsKing = own.lockingTargetIsKing;
                    throughMira = own.lockingThroughMira;
                }
            }

            // Check if viewer is targeted/locked by any enemy Regicide OR can see an enemy Regicide sacrificing!
            boolean beingLocked = false;
            float enemyLockProg = 0.0F;
            boolean lockedBy = false;
            boolean enemySac = false;
            int enemySacRem = 0;
            int enemySacMax = 50;
            String enemyName = "";
            boolean hasBeacon = false;
            double bx = 0.0, by = 0.0, bz = 0.0;

            for (RegicideSession s : SESSIONS.values()) {
                if (s.regicideUuid.equals(vid)) continue;
                if (vid.equals(s.lockingTargetUuid) && s.lockTicks > 0) {
                    beingLocked = true;
                    enemyLockProg = Math.min(1.0F, s.lockTicks / (float) requiredTicks);
                    enemyName = s.regicideName;
                }
                if (vid.equals(s.lockedTargetUuid)) {
                    lockedBy = true;
                    enemyName = s.regicideName;
                }
                if (s.sacrificing) {
                    ServerPlayer regPlayer = server.getPlayerList().getPlayer(s.regicideUuid);
                    if (regPlayer != null && regPlayer.serverLevel().dimension().equals(viewer.serverLevel().dimension())) {
                        // Show pulsing beacon to ALL opposing players (and the locked target) during the 2.5s sacrifice window!
                        if (vid.equals(s.lockedTargetUuid) || !isFriendly(regPlayer, viewer)) {
                            enemySac = true;
                            enemySacRem = s.sacrificeRemTicks;
                            enemySacMax = s.sacrificeMaxTicks;
                            enemyName = s.regicideName;
                            hasBeacon = true;
                            bx = regPlayer.getX();
                            by = regPlayer.getY() + regPlayer.getBbHeight() + 0.45;
                            bz = regPlayer.getZ();
                        }
                    }
                }
            }

            RegicideSyncPayload payload = new RegicideSyncPayload(
                    ownState, targetName, lockProg, sacRem, sacMax,
                    targetIsKing, throughMira, spent,
                    beingLocked, enemyLockProg, lockedBy, enemySac, enemySacRem, enemySacMax, enemyName,
                    hasBeacon, bx, by, bz
            );

            if (payload.isAnyActive() || spent) {
                stillActive.add(vid);
                PacketDistributor.sendToPlayer(viewer, payload);
            } else if (ACTIVE_RECEIVERS.contains(vid)) {
                PacketDistributor.sendToPlayer(viewer, RegicideSyncPayload.empty());
            }
        }

        ACTIVE_RECEIVERS.clear();
        ACTIVE_RECEIVERS.addAll(stillActive);
    }

    /**
     * Direct Line-of-Sight raycast that uniquely penetrates intact Mira One-Way Windows ONLY
     * from the Defender / transparent viewing side (frontFace)!
     */
    private static LosResult checkLineOfSightWithMira(ServerLevel level, ServerPlayer viewer, Vec3 eye, LivingEntity target) {
        Vec3[] samplePoints = {
                target.getEyePosition(),
                target.position().add(0.0, target.getBbHeight() * 0.58, 0.0)
        };
        boolean allowMira = Wave8Config.REGICIDE_ALLOW_MIRA_SYNERGY.get();
        MiraData miraData = allowMira ? MiraData.get(level) : null;

        for (Vec3 dest : samplePoints) {
            Vec3 curStart = eye;
            Vec3 dir = dest.subtract(eye).normalize();
            boolean usedMira = false;
            Vec3 glintPos = null;
            boolean blocked = false;

            for (int step = 0; step < 5; step++) {
                BlockHitResult hit = level.clip(new ClipContext(
                        curStart, dest, ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, viewer
                ));
                if (hit.getType() == HitResult.Type.MISS) {
                    break;
                }
                if (hit.getLocation().distanceToSqr(dest) <= 0.36) {
                    break;
                }

                BlockPos hitPos = hit.getBlockPos();
                MiraData.MiraWindow win = miraData != null ? miraData.getAt(hitPos) : null;
                if (win != null && !win.popped()) {
                    // Transparent side is frontFace(): viewer must look from frontFace side toward opposite side!
                    Direction front = win.frontFace();
                    Vec3 frontNormal = Vec3.atLowerCornerOf(front.getNormal());
                    Vec3 blockCenter = Vec3.atCenterOf(hitPos);
                    boolean viewerOnTransparentSide = eye.subtract(blockCenter).dot(frontNormal) > 0.05;
                    boolean aimingThroughMirror = dir.dot(frontNormal) < -0.05;

                    if (viewerOnTransparentSide && aimingThroughMirror) {
                        usedMira = true;
                        if (glintPos == null) {
                            Vec3 outsideNormal = Vec3.atLowerCornerOf(front.getOpposite().getNormal());
                            glintPos = blockCenter.add(outsideNormal.scale(0.56));
                        }
                        // Step past the 1-block Mira wall and continue raycasting
                        curStart = hit.getLocation().add(dir.scale(1.15));
                        if (curStart.distanceToSqr(eye) >= dest.distanceToSqr(eye)) {
                            break;
                        }
                        continue;
                    }
                }

                blocked = true;
                break;
            }

            if (!blocked) {
                return new LosResult(true, usedMira, glintPos);
            }
        }
        return new LosResult(false, false, null);
    }

    private static boolean isValidTarget(ServerPlayer viewer, LivingEntity cand) {
        boolean isPlayer = cand instanceof ServerPlayer;
        boolean isBot = cand instanceof SquadMinionEntity bot && bot.isAlive();
        if (!isPlayer && !isBot) return false;
        return !isFriendly(viewer, cand);
    }

    private static boolean isFriendly(ServerPlayer viewer, LivingEntity other) {
        if (other.getUUID().equals(viewer.getUUID())) return true;
        String vSide = MatchManager.getCombatantTeam(viewer.getUUID());
        if ("ATK".equals(vSide) || "DEF".equals(vSide)) {
            return vSide.equals(MatchManager.getCombatantTeam(other.getUUID()));
        }
        if (viewer.getTeam() != null && other.getTeam() != null) {
            return viewer.getTeam().equals(other.getTeam());
        }
        return false;
    }

    private static boolean isTargetKing(LivingEntity target) {
        return KingManager.isActiveRoundKing(target.getUUID(), target);
    }

    private static boolean isLiveMatchRound() {
        MatchManager.Phase p = MatchManager.getPhase();
        return p == MatchManager.Phase.PREP || p == MatchManager.Phase.ACTION || p == MatchManager.Phase.PLANTED;
    }

    @Nullable
    private static LivingEntity findLivingByUuid(ServerLevel level, UUID uuid) {
        ServerPlayer sp = level.getServer().getPlayerList().getPlayer(uuid);
        if (sp != null && sp.serverLevel().dimension().equals(level.dimension())) return sp;
        Entity e = level.getEntity(uuid);
        return (e instanceof LivingEntity liv) ? liv : null;
    }

    private static String resolveEntityName(LivingEntity e) {
        if (e instanceof ServerPlayer sp) return sp.getGameProfile().getName();
        return e.getDisplayName().getString();
    }
}
