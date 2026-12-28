package com.example.breachable;

import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Guaranteed Curving-Shot Homing Engine for the Deadeye Visor (Wave 32c — Native Projectile Speed):
 * - Mirrors Deadeye Visor lock-on using Wave8Config.DEADEYE_* + 0.8s curve grace window once locked!
 * - Hooks EntityJoinLevelEvent (TaCZ bullets, Superb Warfare bullets, vanilla/modded arrows):
 *   * Preserves the projectile's EXACT native velocity (no artificial speed cap or slow-down!).
 *   * Adapts curve sharpness dynamically to native projectile speed & distance so fast TaCZ bullets hit on-time
 *     without overshooting, while still bending around corners via obstacle-avoidance waypoints!
 *   * Tracks hits via LivingIncomingDamageEvent + Guaranteed-Hit Failsafe so locked shots ALWAYS hit with zero double-damage!
 */
public final class DeadeyeHomingManager {
    private static final DustParticleOptions CURVE_TRACER =
            new DustParticleOptions(new Vector3f(1.00F, 0.12F, 0.16F), 0.78F);

    private static final class LockMirror {
        UUID targetUuid;
        int lockTicks;
        long lastValidTick;
        LockMirror(UUID targetUuid, long now) {
            this.targetUuid = targetUuid;
            this.lockTicks = 0;
            this.lastValidTick = now;
        }
    }

    private static final class HomingShot {
        final ServerLevel level;
        final UUID projUuid;
        final UUID shooterUuid;
        final UUID targetUuid;
        final float capturedDamage;
        final double bulletSpeed;
        int ageTicks = 0;
        boolean nativeHitRecorded = false;
        Vec3 lastPos;

        HomingShot(ServerLevel level, UUID projUuid, UUID shooterUuid, UUID targetUuid, float capturedDamage, double bulletSpeed, Vec3 startPos) {
            this.level = level;
            this.projUuid = projUuid;
            this.shooterUuid = shooterUuid;
            this.targetUuid = targetUuid;
            this.capturedDamage = capturedDamage;
            this.bulletSpeed = bulletSpeed;
            this.lastPos = startPos;
        }
    }

    private static final Map<UUID, LockMirror> LOCKS = new HashMap<>();
    private static final Map<UUID, Long> EMP_UNTIL = new HashMap<>();
    private static final List<HomingShot> ACTIVE_SHOTS = new ArrayList<>();

    private DeadeyeHomingManager() {}

    public static void onEntityJoinLevel(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide() || !(event.getLevel() instanceof ServerLevel sl)) return;
        if (!Wave8Config.DEADEYE_ENABLED.get() || !Wave8Config.DEADEYE_CURVE_HOMING_ENABLED.get()) return;

        Entity proj = event.getEntity();
        // Identify projectile owner (works for Vanilla Projectile, TaCZ EntityKineticBullet, Superb Warfare ProjectileEntity!)
        Entity owner = extractProjectileOwner(proj);
        if (!(owner instanceof ServerPlayer shooter)) return;
        if (!isWearingDeadeye(shooter)) return;
        if (!SilentStepManager.isAllowedDeadeyeWeapon(shooter.getMainHandItem())) return;

        long now = sl.getServer().getTickCount();
        if (now < EMP_UNTIL.getOrDefault(shooter.getUUID(), 0L)) return;

        LockMirror lm = LOCKS.get(shooter.getUUID());
        int reqTicks = Math.max(6, Wave8Config.DEADEYE_LOCK_TICKS.get());
        int graceTicks = Math.max(0, Wave8Config.DEADEYE_CURVE_GRACE_TICKS.get());
        if (lm == null || lm.lockTicks < reqTicks || (now - lm.lastValidTick) > graceTicks) return;

        Entity targetEnt = sl.getEntity(lm.targetUuid);
        if (!(targetEnt instanceof LivingEntity target) || !target.isAlive() || target.isSpectator()) return;

        Vec3 vel = proj.getDeltaMovement();
        double rawSpeed = vel.length();
        if (rawSpeed < 0.25) return;

        // Read actual bullet damage (TaCZ / SBW / Vanilla fallback) before steering
        float dmg = extractBulletDamage(proj, 9.0F);
        // Keep the projectile's exact native speed (no speed cap / no slow-down!)
        double nativeSpeed = rawSpeed;

        Vec3 startPos = proj.position();
        Vec3 head = target.getEyePosition();
        double distToHead = startPos.distanceTo(head);
        Vec3 steerTarget = pickObstacleAvoidancePoint(sl, startPos, head, proj);
        boolean directClear = (steerTarget == head);

        Vec3 launchDir;
        if (directClear && distToHead <= nativeSpeed * 1.15 + 0.65) {
            // Fast bullet can reach target head within 1 tick -> aim directly at head at full native speed!
            launchDir = head.subtract(startPos).normalize();
        } else {
            // Multi-tick flight or corner-curve -> scale initial curve blend with speed so fast bullets never overshoot!
            Vec3 toSteer = steerTarget.subtract(startPos).normalize();
            double estTicks = Math.max(1.0, distToHead / nativeSpeed);
            double initBlend = directClear
                    ? Mth.clamp(0.45 + (1.0 / estTicks) * 0.45, 0.45, 0.90)
                    : 0.85;
            Vec3 blended = vel.normalize().scale(1.0 - initBlend).add(toSteer.scale(initBlend));
            launchDir = blended.lengthSqr() > 1e-6 ? blended.normalize() : toSteer;
        }

        proj.setDeltaMovement(launchDir.scale(nativeSpeed));
        proj.setNoGravity(true);

        ACTIVE_SHOTS.add(new HomingShot(sl, proj.getUUID(), shooter.getUUID(), target.getUUID(), dmg, nativeSpeed, startPos));

        if (Wave8Config.DEADEYE_RESET_LOCK_AFTER_SHOT.get()) {
            lm.lockTicks = Math.max(0, reqTicks / 3);
        }
    }

    /** Marks native hit immediately so guaranteed-hit failsafe NEVER causes double damage! */
    public static void onLivingIncomingDamage(LivingIncomingDamageEvent event) {
        if (ACTIVE_SHOTS.isEmpty()) return;
        Entity direct = event.getSource().getDirectEntity();
        UUID vicId = event.getEntity().getUUID();
        for (HomingShot s : ACTIVE_SHOTS) {
            if (!s.nativeHitRecorded && s.targetUuid.equals(vicId) && (direct == null || direct.getUUID().equals(s.projUuid))) {
                s.nativeHitRecorded = true;
                spawnCurveTrail(s.level, s.lastPos, event.getEntity().getEyePosition());
            }
        }
    }

    public static void onServerTickPre(ServerTickEvent.Pre event) {
        if (ACTIVE_SHOTS.isEmpty()) return;
        long now = event.getServer().getTickCount();

        Iterator<HomingShot> it = ACTIVE_SHOTS.iterator();
        while (it.hasNext()) {
            HomingShot s = it.next();
            s.ageTicks++;
            Entity targetEnt = s.level.getEntity(s.targetUuid);
            if (!(targetEnt instanceof LivingEntity target) || !target.isAlive() || target.isSpectator() || s.nativeHitRecorded) {
                it.remove();
                continue;
            }

            Vec3 head = target.getEyePosition();
            Entity proj = s.level.getEntity(s.projUuid);
            int maxAge = Mth.clamp((int) Math.ceil(48.0 / Math.max(0.5, s.bulletSpeed)) + 12, 24, 80);

            if (proj == null || !proj.isAlive() || s.ageTicks > maxAge) {
                // Guaranteed-Hit Failsafe: if the bullet despawned/clipped a corner mid-curve, complete the red curve & land the shot!
                if (!s.nativeHitRecorded && Wave8Config.DEADEYE_GUARANTEED_HIT.get() && s.lastPos.distanceToSqr(head) <= 42.0 * 42.0) {
                    deliverGuaranteedHit(s, target, head, now);
                }
                it.remove();
                continue;
            }

            Vec3 curPos = proj.position();
            spawnCurveTrail(s.level, s.lastPos, curPos);
            s.lastPos = curPos;

            double distToHead = curPos.distanceTo(head);
            Vec3 steerTarget = pickObstacleAvoidancePoint(s.level, curPos, head, proj);
            boolean directClear = (steerTarget == head);

            if (distToHead <= s.bulletSpeed * 1.15 + 0.65 && (directClear || distToHead <= 2.2)) {
                // Direct arrival right at the target's head at native bullet speed!
                Vec3 snapDir = head.subtract(curPos).normalize();
                proj.setDeltaMovement(snapDir.scale(Math.max(s.bulletSpeed, distToHead + 0.35)));
                proj.hurtMarked = true;
                if (distToHead <= 1.25 && Wave8Config.DEADEYE_GUARANTEED_HIT.get()) {
                    deliverGuaranteedHit(s, target, head, now);
                    proj.discard();
                    it.remove();
                }
                continue;
            }

            // Compute curved steering direction — with corner-avoidance offsets if a wall edge is between projectile & head!
            Vec3 desiredDir = steerTarget.subtract(curPos).normalize();
            Vec3 curDir = proj.getDeltaMovement().lengthSqr() > 1e-4 ? proj.getDeltaMovement().normalize() : desiredDir;

            // Speed-adaptive homing turn so fast bullets track crisply while slower projectiles arc smoothly
            double remTicks = Math.max(1.0, distToHead / Math.max(0.25, s.bulletSpeed));
            float turn = Mth.clamp((float) (0.45 + s.ageTicks * 0.14 + (0.35 / remTicks)), 0.45F, 0.96F);
            Vec3 blended = curDir.scale(1.0 - turn).add(desiredDir.scale(turn));
            Vec3 newDir = blended.lengthSqr() > 1e-6 ? blended.normalize() : desiredDir;
            proj.setDeltaMovement(newDir.scale(s.bulletSpeed));
            proj.setNoGravity(true);
            proj.hurtMarked = true;
        }
    }

    public static void onServerTickPost(ServerTickEvent.Post event) {
        if (!Wave8Config.DEADEYE_ENABLED.get()) return;
        MinecraftServer server = event.getServer();
        long now = server.getTickCount();

        int reqTicks = Math.max(6, Wave8Config.DEADEYE_LOCK_TICKS.get());
        int graceTicks = Math.max(0, Wave8Config.DEADEYE_CURVE_GRACE_TICKS.get());
        double range = Math.max(6.0, Wave8Config.DEADEYE_RANGE.get());
        double rangeSq = range * range;
        double minDot = Wave8Config.DEADEYE_CONE_MIN_DOT.get();

        for (ServerLevel level : server.getAllLevels()) {
            for (ServerPlayer caster : level.players()) {
                UUID cid = caster.getUUID();
                if (!caster.isAlive() || caster.isSpectator()
                        || !isWearingDeadeye(caster)
                        || !SilentStepManager.isAllowedDeadeyeWeapon(caster.getMainHandItem())
                        || now < EMP_UNTIL.getOrDefault(cid, 0L)) {
                    LOCKS.remove(cid);
                    continue;
                }

                LockMirror cur = LOCKS.get(cid);
                boolean alreadyLocked = cur != null && cur.lockTicks >= reqTicks;
                // Once locked, widen tracking cone (~50° = 0.64 dot) so player can intentionally curve around edges!
                double effMinDot = alreadyLocked ? Math.min(minDot, 0.64) : minDot;

                LivingEntity bestTarget = findTarget(level, caster, rangeSq, effMinDot, cur != null ? cur.targetUuid : null);
                if (bestTarget != null) {
                    if (cur == null || !cur.targetUuid.equals(bestTarget.getUUID())) {
                        cur = new LockMirror(bestTarget.getUUID(), now);
                        LOCKS.put(cid, cur);
                    }
                    cur.lockTicks = Math.min(reqTicks, cur.lockTicks + 1);
                    cur.lastValidTick = now;
                } else if (cur != null) {
                    if (cur.lockTicks >= reqTicks && (now - cur.lastValidTick) <= graceTicks) {
                        // Hold lock briefly during curve grace window (lets shots bend around corners!)
                        continue;
                    }
                    LOCKS.remove(cid);
                }
            }
        }
    }

    @Nullable
    private static LivingEntity findTarget(ServerLevel level, ServerPlayer caster, double rangeSq, double minDot, @Nullable UUID preferredId) {
        Vec3 eye = caster.getEyePosition();
        Vec3 look = caster.getLookAngle().normalize();
        LivingEntity best = null;
        double bestScore = -1.0;

        for (ServerPlayer sp : level.players()) {
            if (sp == caster || !sp.isAlive() || sp.isSpectator() || isFriendly(caster, sp)) continue;
            double sc = scoreCandidate(level, caster, eye, look, sp, rangeSq, minDot, preferredId);
            if (sc > bestScore) { bestScore = sc; best = sp; }
        }
        for (Entity e : level.getAllEntities()) {
            if (e instanceof SquadMinionEntity bot && bot.isAlive() && !isFriendly(caster, bot)) {
                double sc = scoreCandidate(level, caster, eye, look, bot, rangeSq, minDot, preferredId);
                if (sc > bestScore) { bestScore = sc; best = bot; }
            }
        }
        return best;
    }

    private static double scoreCandidate(
            ServerLevel level, ServerPlayer caster, Vec3 eye, Vec3 look,
            LivingEntity cand, double rangeSq, double minDot, @Nullable UUID preferredId
    ) {
        Vec3 head = cand.getEyePosition();
        double dSq = eye.distanceToSqr(head);
        if (dSq > rangeSq || dSq < 0.25) return -2.0;
        double dot = head.subtract(eye).normalize().dot(look);
        if (dot < minDot) return -2.0;

        BlockHitResult clip = level.clip(new ClipContext(eye, head, ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, caster));
        if (clip.getType() == HitResult.Type.BLOCK && clip.getLocation().distanceToSqr(head) > 0.65) {
            return -2.0;
        }
        return dot + (cand.getUUID().equals(preferredId) ? 0.08 : 0.0);
    }

    private static Vec3 pickObstacleAvoidancePoint(ServerLevel level, Vec3 cur, Vec3 head, Entity proj) {
        BlockHitResult direct = level.clip(new ClipContext(cur, head, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, proj));
        if (direct.getType() == HitResult.Type.MISS || direct.getLocation().distanceToSqr(head) <= 0.65) {
            return head;
        }
        // Wall edge in the way -> test curved detour points (up, left, right) so bullet bends around the corner!
        Vec3 mid = cur.lerp(head, 0.5);
        Vec3 dir = head.subtract(cur).normalize();
        Vec3 right = dir.cross(new Vec3(0, 1, 0));
        if (right.lengthSqr() < 1e-4) right = new Vec3(1, 0, 0);
        else right = right.normalize();

        Vec3[] detours = {
                mid.add(0.0, 1.25, 0.0),
                mid.add(right.scale(1.35)),
                mid.add(right.scale(-1.35)),
                mid.add(right.scale(2.1)).add(0.0, 0.8, 0.0),
                mid.add(right.scale(-2.1)).add(0.0, 0.8, 0.0)
        };
        for (Vec3 wp : detours) {
            BlockHitResult c1 = level.clip(new ClipContext(cur, wp, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, proj));
            if (c1.getType() == HitResult.Type.MISS) {
                return wp;
            }
        }
        return head;
    }

    private static void deliverGuaranteedHit(HomingShot s, LivingEntity target, Vec3 head, long now) {
        s.nativeHitRecorded = true;
        spawnCurveTrail(s.level, s.lastPos, head);

        ServerPlayer shooter = s.level.getServer().getPlayerList().getPlayer(s.shooterUuid);
        MatchStatsTracker.tagHitContext(target.getUUID(), "Deadeye Curve", true, false, now);
        target.invulnerableTime = 0;
        target.hurt(shooter != null ? s.level.damageSources().playerAttack(shooter) : s.level.damageSources().generic(), s.capturedDamage);

        s.level.sendParticles(ParticleTypes.CRIT, head.x, head.y, head.z, 12, 0.14, 0.14, 0.14, 0.10);
        if (shooter != null) {
            shooter.playNotifySound(SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS, 0.85F, 1.70F);
        }
    }

    private static void spawnCurveTrail(ServerLevel level, Vec3 a, Vec3 b) {
        double dist = a.distanceTo(b);
        int steps = Mth.clamp((int) Math.ceil(dist * 3.0), 2, 28);
        for (int i = 0; i <= steps; i++) {
            double t = i / (double) steps;
            level.sendParticles(CURVE_TRACER,
                    Mth.lerp(t, a.x, b.x), Mth.lerp(t, a.y, b.y), Mth.lerp(t, a.z, b.z),
                    1, 0, 0, 0, 0);
        }
    }

    @Nullable
    private static Entity extractProjectileOwner(Entity proj) {
        if (proj instanceof net.minecraft.world.entity.projectile.Projectile p) {
            return p.getOwner();
        }
        try {
            Method m = proj.getClass().getMethod("getOwner");
            Object res = m.invoke(proj);
            if (res instanceof Entity e) return e;
        } catch (Throwable ignored) {}
        return null;
    }

    private static float extractBulletDamage(Entity proj, float fallback) {
        // 1. TaCZ EntityKineticBullet#getDamage(Vec3)
        try {
            Method m = proj.getClass().getMethod("getDamage", Vec3.class);
            Object res = m.invoke(proj, proj.position());
            if (res instanceof Number n && n.floatValue() > 0.5F) return n.floatValue() * 1.45F; // Headshot guaranteed!
        } catch (Throwable ignored) {}
        // 2. Reflection field fallback (damageAmount / damage / baseDamage)
        for (Class<?> c = proj.getClass(); c != null; c = c.getSuperclass()) {
            for (String fn : new String[]{"damageAmount", "damage", "baseDamage"}) {
                try {
                    Field f = c.getDeclaredField(fn);
                    if (f.getType() == float.class) {
                        f.setAccessible(true);
                        float v = f.getFloat(proj);
                        if (v > 0.5F) return v * 1.45F;
                    }
                } catch (Throwable ignored) {}
            }
        }
        return fallback;
    }

    private static boolean isWearingDeadeye(Player p) {
        return p.getItemBySlot(EquipmentSlot.HEAD).is(Breachable.DEADEYE_VISOR_ITEM.get());
    }

    private static boolean isFriendly(ServerPlayer a, LivingEntity b) {
        String sa = MatchManager.getCombatantTeam(a.getUUID());
        if ("ATK".equals(sa) || "DEF".equals(sa)) {
            if (sa.equals(MatchManager.getCombatantTeam(b.getUUID()))) return true;
        }
        return a.getTeam() != null && b.getTeam() != null && a.getTeam().equals(b.getTeam());
    }

    public static void onEmpPulse(ServerLevel level, Vec3 center, double radius, int disableTicks) {
        double rSq = radius * radius;
        long until = level.getServer().getTickCount() + disableTicks;
        for (ServerPlayer sp : level.players()) {
            if (sp.position().distanceToSqr(center) <= rSq && isWearingDeadeye(sp)) {
                EMP_UNTIL.put(sp.getUUID(), Math.max(EMP_UNTIL.getOrDefault(sp.getUUID(), 0L), until));
                LOCKS.remove(sp.getUUID());
            }
        }
    }

    public static void onCombatantEliminated(UUID id) {
        LOCKS.remove(id);
        LOCKS.values().removeIf(l -> l.targetUuid.equals(id));
    }

    public static void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        UUID id = event.getEntity().getUUID();
        LOCKS.remove(id);
        EMP_UNTIL.remove(id);
    }

    public static void clearAll(@Nullable ServerLevel level) {
        LOCKS.clear();
        EMP_UNTIL.clear();
        ACTIVE_SHOTS.clear();
    }
}
