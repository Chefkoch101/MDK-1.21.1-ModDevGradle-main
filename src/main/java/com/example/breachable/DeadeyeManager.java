package com.example.breachable;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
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
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Server engine for the Deadeye Pistol Targeting Visor (Wave 28b):
 * - Activates automatically when wearing Deadeye Visor AND holding an allowed Pistol (TaCZ / SBW / config).
 * - 1.3s (26 ticks) Lock-On with strict Line-of-Sight.
 * - Immediately warns targeted victim with sound & HUD alerts.
 * - Syncs almost-transparent crimson targeting laser + live target head coordinates for soft Head Aim-Lock.
 */
public final class DeadeyeManager {
    private static final class LockState {
        @Nullable UUID targetId;
        int progressTicks;
        boolean locked;
        long lastVictimWarnSoundTick;
    }

    private static final Map<UUID, LockState> LOCKS = new HashMap<>();
    private static final Map<UUID, Long> EMP_DISABLED_UNTIL = new HashMap<>();
    private static final Set<UUID> ACTIVE_SYNC_PLAYERS = new HashSet<>();

    private DeadeyeManager() {}

    public static boolean isWearingVisor(LivingEntity ent) {
        return ent.getItemBySlot(EquipmentSlot.HEAD).is(Breachable.DEADEYE_VISOR_ITEM.get());
    }

    public static boolean isPistolDeadeyeReady(ServerPlayer player, long now) {
        if (!Wave8Config.DEADEYE_ENABLED.get()) return false;
        if (!player.isAlive() || player.isSpectator()) return false;
        if (!isWearingVisor(player)) return false;
        if (now < EMP_DISABLED_UNTIL.getOrDefault(player.getUUID(), 0L)) return false;
        return SilentStepManager.isAllowedPistol(player.getMainHandItem());
    }

    public static int onEmpPulse(ServerLevel level, Vec3 center, double radius, int disableTicks) {
        if (!Wave8Config.DEADEYE_ENABLED.get()) return 0;
        double rSq = radius * radius;
        long until = level.getServer().getTickCount() + disableTicks;
        int hit = 0;
        for (ServerPlayer sp : level.players()) {
            if (isWearingVisor(sp) && sp.position().distanceToSqr(center) <= rSq) {
                EMP_DISABLED_UNTIL.put(sp.getUUID(), Math.max(EMP_DISABLED_UNTIL.getOrDefault(sp.getUUID(), 0L), until));
                LOCKS.remove(sp.getUUID());
                hit++;
            }
        }
        return hit;
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        if (!Wave8Config.DEADEYE_ENABLED.get()) return;
        MinecraftServer server = event.getServer();
        long now = server.getTickCount();

        int lockNeeded = Math.max(6, Wave8Config.DEADEYE_LOCK_TICKS.get());
        double maxRange = Math.max(6.0, Wave8Config.DEADEYE_RANGE.get());
        double coneDot = Mth.clamp(Wave8Config.DEADEYE_CONE_MIN_DOT.get(), 0.70, 0.995);

        Map<ServerLevel, List<DeadeyeSyncPayload.LaserBeam>> lasersByLevel = new HashMap<>();
        Map<UUID, UUID> victimToAttacker = new HashMap<>();
        Set<UUID> activeNow = new HashSet<>();

        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            UUID pid = player.getUUID();
            if (!isPistolDeadeyeReady(player, now)) {
                LOCKS.remove(pid);
                continue;
            }
            activeNow.add(pid);
            ServerLevel level = player.serverLevel();
            LockState st = LOCKS.computeIfAbsent(pid, k -> new LockState());

            // Acquire or maintain target in crosshair cone with clear Line-of-Sight
            LivingEntity bestTarget = findSightlineTarget(level, player, st.targetId, maxRange, coneDot);
            if (bestTarget != null) {
                if (!bestTarget.getUUID().equals(st.targetId)) {
                    st.targetId = bestTarget.getUUID();
                    st.progressTicks = 0;
                    st.locked = false;
                }
                boolean wasLocked = st.locked;
                st.progressTicks = Math.min(lockNeeded, st.progressTicks + 1);
                if (st.progressTicks >= lockNeeded) {
                    st.locked = true;
                    if (!wasLocked) {
                        player.playNotifySound(SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS, 0.65F, 1.85F);
                        if (bestTarget instanceof ServerPlayer vp) {
                            vp.playNotifySound(SoundEvents.NOTE_BLOCK_PLING.value(), SoundSource.PLAYERS, 0.95F, 1.95F);
                            vp.playNotifySound(SoundEvents.BEACON_DEACTIVATE, SoundSource.PLAYERS, 0.55F, 1.65F);
                        }
                    }
                } else if (bestTarget instanceof ServerPlayer vp && (now - st.lastVictimWarnSoundTick) >= 12) {
                    st.lastVictimWarnSoundTick = now;
                    float pitch = 1.15F + 0.65F * (st.progressTicks / (float) lockNeeded);
                    vp.playNotifySound(SoundEvents.NOTE_BLOCK_HAT.value(), SoundSource.PLAYERS, 0.65F, pitch);
                }

                Vec3 eye = LeanManager.getLeanedEyePosition(player);
                Vec3 head = resolveHeadAimPos(bestTarget);
                lasersByLevel.computeIfAbsent(level, k -> new ArrayList<>())
                        .add(new DeadeyeSyncPayload.LaserBeam(pid, bestTarget.getUUID(), eye.x, eye.y - 0.06, eye.z, head.x, head.y, head.z, st.locked));
                victimToAttacker.put(bestTarget.getUUID(), pid);
            } else {
                // Soft decay when briefly off-target or LoS breaks
                st.locked = false;
                st.progressTicks = Math.max(0, st.progressTicks - 2);
                if (st.progressTicks == 0) {
                    st.targetId = null;
                }
            }
        }

        // Send personalized sync packet every 2 ticks (10 Hz) to anyone wearing Deadeye, being targeted, or in a level with lasers
        if (now % 2 != 0) return;

        for (ServerPlayer viewer : server.getPlayerList().getPlayers()) {
            UUID vid = viewer.getUUID();
            List<DeadeyeSyncPayload.LaserBeam> lvlLasers = lasersByLevel.getOrDefault(viewer.serverLevel(), List.of());
            boolean isCasterActive = activeNow.contains(vid);
            UUID attackingMeId = victimToAttacker.get(vid);
            boolean relevant = isCasterActive || attackingMeId != null || !lvlLasers.isEmpty();

            if (!relevant) {
                if (ACTIVE_SYNC_PLAYERS.remove(vid)) {
                    PacketDistributor.sendToPlayer(viewer, DeadeyeSyncPayload.empty());
                }
                continue;
            }
            ACTIVE_SYNC_PLAYERS.add(vid);

            boolean casterLocked = false;
            float casterProg = 0.0F;
            boolean hasTarget = false;
            UUID tUuid = DeadeyeSyncPayload.ZERO_UUID;
            String tName = "";
            double hx = 0.0, hy = 0.0, hz = 0.0;

            if (isCasterActive) {
                LockState st = LOCKS.get(vid);
                if (st != null && st.targetId != null && st.progressTicks > 0) {
                    Entity te = viewer.serverLevel().getEntity(st.targetId);
                    if (te instanceof LivingEntity liv && liv.isAlive()) {
                        casterLocked = st.locked;
                        casterProg = Mth.clamp(st.progressTicks / (float) lockNeeded, 0.0F, 1.0F);
                        hasTarget = true;
                        tUuid = liv.getUUID();
                        tName = liv.getDisplayName().getString();
                        Vec3 hp = resolveHeadAimPos(liv);
                        hx = hp.x; hy = hp.y; hz = hp.z;
                    }
                }
            }

            boolean isVictim = false;
            boolean vLocked = false;
            float vProg = 0.0F;
            String atkName = "";
            if (attackingMeId != null) {
                LockState ast = LOCKS.get(attackingMeId);
                ServerPlayer atk = server.getPlayerList().getPlayer(attackingMeId);
                if (ast != null && atk != null) {
                    isVictim = true;
                    vLocked = ast.locked;
                    vProg = Mth.clamp(ast.progressTicks / (float) lockNeeded, 0.0F, 1.0F);
                    atkName = atk.getGameProfile().getName();
                }
            }

            PacketDistributor.sendToPlayer(viewer, new DeadeyeSyncPayload(
                    isCasterActive, casterLocked, casterProg, hasTarget, tUuid, tName, hx, hy, hz,
                    isVictim, vLocked, vProg, atkName, lvlLasers
            ));
        }
    }

    @Nullable
    private static LivingEntity findSightlineTarget(
            ServerLevel level, ServerPlayer caster, @Nullable UUID currentTargetId, double maxRange, double minDot
    ) {
        Vec3 eye = LeanManager.getLeanedEyePosition(caster);
        Vec3 look = caster.getLookAngle().normalize();
        Vec3 end = eye.add(look.scale(maxRange));

        LivingEntity best = null;
        double bestScore = Double.MAX_VALUE;

        AABB box = new AABB(eye, end).inflate(2.2);
        for (LivingEntity cand : level.getEntitiesOfClass(LivingEntity.class, box)) {
            if (cand == caster || !cand.isAlive() || cand.isSpectator()) continue;
            if (!(cand instanceof ServerPlayer) && !(cand instanceof SquadMinionEntity)) continue;
            if (isFriendly(caster, cand)) continue;

            Vec3 head = resolveHeadAimPos(cand);
            Vec3 to = head.subtract(eye);
            double dist = to.length();
            if (dist > maxRange || dist < 0.5) continue;

            double dot = to.scale(1.0 / dist).dot(look);
            // Slightly wider sticky hysteresis if already locking onto this target
            double reqDot = cand.getUUID().equals(currentTargetId) ? Math.max(0.84, minDot - 0.04) : minDot;
            if (dot < reqDot) continue;

            if (!hasDirectLos(level, caster, eye, head)) continue;

            double score = (1.0 - dot) * 35.0 + dist * 0.04;
            if (cand.getUUID().equals(currentTargetId)) score -= 0.6;
            if (score < bestScore) {
                bestScore = score;
                best = cand;
            }
        }
        return best;
    }

    private static boolean hasDirectLos(ServerLevel level, ServerPlayer caster, Vec3 eye, Vec3 headPos) {
        BlockHitResult hit = level.clip(new ClipContext(
                eye, headPos, ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, caster
        ));
        return hit.getType() == HitResult.Type.MISS || hit.getLocation().distanceToSqr(headPos) <= 0.36;
    }

    private static Vec3 resolveHeadAimPos(LivingEntity target) {
        return target.getEyePosition();
    }

    private static boolean isFriendly(ServerPlayer caster, LivingEntity other) {
        String cSide = MatchManager.getCombatantTeam(caster.getUUID());
        if ("ATK".equals(cSide) || "DEF".equals(cSide)) {
            if (cSide.equals(MatchManager.getCombatantTeam(other.getUUID()))) return true;
        }
        return caster.getTeam() != null && other.getTeam() != null && caster.getTeam().equals(other.getTeam());
    }

    public static void onCombatantEliminated(UUID entityId) {
        LOCKS.remove(entityId);
        LOCKS.values().removeIf(st -> entityId.equals(st.targetId));
    }

    public static void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        UUID id = event.getEntity().getUUID();
        LOCKS.remove(id);
        EMP_DISABLED_UNTIL.remove(id);
        ACTIVE_SYNC_PLAYERS.remove(id);
    }

    public static void clearAll(@Nullable ServerLevel level) {
        LOCKS.clear();
        EMP_DISABLED_UNTIL.clear();
        ACTIVE_SYNC_PLAYERS.clear();
        if (level != null) {
            for (ServerPlayer sp : level.getServer().getPlayerList().getPlayers()) {
                PacketDistributor.sendToPlayer(sp, DeadeyeSyncPayload.empty());
            }
        }
    }
}
