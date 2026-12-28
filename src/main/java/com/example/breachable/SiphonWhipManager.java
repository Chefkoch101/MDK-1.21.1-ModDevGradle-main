package com.example.breachable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Server engine for the Life Siphon Whip — "Siphon Breacher" (Wave 31):
 * - Normal Latch: Requires Line-of-Sight (prevents blind wallhack spam).
 * - Intel Synergy (5s Window): Enemies marked by team intel (Drone, Motion Scanner, Footprint Visor,
 *   Tactical Scanner, King Pin) can be latched directly THROUGH breachable soft walls for 5.0 seconds!
 * - Siphon Breacher Carving: While tethered through soft walls/barricades, the beam stays locked and carves
 *   a shoot-through Chisels & Bits hole directly along the beam — allowing the victim to shoot back through the hole!
 * - Strict Counterplay: Reinforced Walls, Mira Windows, Deployable Shields & blocks above maxBreachHardness ALWAYS block the beam!
 */
public final class SiphonWhipManager {
    private static final DustParticleOptions CRIMSON_DUST =
            new DustParticleOptions(new Vector3f(0.88F, 0.03F, 0.07F), 1.10F);

    private enum PathStatus {
        CLEAR,
        BREACHABLE,
        BLOCKED
    }

    private record BeamPathResult(PathStatus status, @Nullable Vec3 firstWallPoint, Set<BlockPos> wallBlocks) {}

    private static final class ActiveTether {
        final UUID casterId;
        final UUID targetId;
        final long startTick;
        long lastChannelTick;
        long lastYankFxTick;
        long lastCarveTick;
        long lastCarveSoundTick;
        int latchedTicks;

        ActiveTether(UUID casterId, UUID targetId, long now) {
            this.casterId = casterId;
            this.targetId = targetId;
            this.startTick = now;
            this.lastChannelTick = now;
            this.lastYankFxTick = -100L;
            this.lastCarveTick = -100L;
            this.lastCarveSoundTick = -100L;
            this.latchedTicks = 0;
        }
    }

    private static final class IntelMark {
        final UUID targetId;
        @Nullable final UUID scannerUuid;
        final String teamSide; // "ATK", "DEF", or "" for freeplay
        long expiresAtTick;

        IntelMark(UUID targetId, @Nullable UUID scannerUuid, String teamSide, long expiresAtTick) {
            this.targetId = targetId;
            this.scannerUuid = scannerUuid;
            this.teamSide = teamSide == null ? "" : teamSide;
            this.expiresAtTick = expiresAtTick;
        }
    }

    private static final Map<UUID, ActiveTether> ACTIVE_TETHERS = new HashMap<>();
    private static final Map<UUID, Long> EMP_DISABLED_UNTIL = new HashMap<>();
    private static final Map<UUID, Long> LAST_LASH_SOUND_TICK = new HashMap<>();
    private static final Set<UUID> CHANNELING_PLAYERS = new HashSet<>();
    // Key = targetId + "|" + teamKey -> latest 5s mark expiration
    private static final Map<String, IntelMark> INTEL_MARKS = new HashMap<>();

    private SiphonWhipManager() {}

    /**
     * Records a team-wide intel mark (Drone, Lion Motion Scanner, Jackal Footprint Visor, Tactical Scanner, King Pin).
     * Grants Siphon Whip wielders on that team a configurable 5-second window to latch through breachable soft walls!
     */
    public static void recordIntelMark(ServerLevel level, @Nullable UUID scannerUuid, @Nullable String scannerSide, UUID targetUuid) {
        if (targetUuid == null) return;
        int windowTicks = Wave8Config.SIPHON_WHIP_MARKED_WALL_LATCH_TICKS.get();
        if (windowTicks <= 0) return;

        String side = ("ATK".equals(scannerSide) || "DEF".equals(scannerSide)) ? scannerSide : "";
        String teamKey = !side.isEmpty() ? side : (scannerUuid != null ? scannerUuid.toString() : "FREE");
        String mapKey = targetUuid.toString() + "|" + teamKey;
        long expires = level.getServer().getTickCount() + windowTicks;

        IntelMark existing = INTEL_MARKS.get(mapKey);
        if (existing != null) {
            existing.expiresAtTick = Math.max(existing.expiresAtTick, expires);
        } else {
            INTEL_MARKS.put(mapKey, new IntelMark(targetUuid, scannerUuid, side, expires));
        }
    }

    /** Returns true if the target was marked by the caster's team within the configured wall-latch window (default 5s). */
    public static boolean isTargetMarkedFor(ServerPlayer caster, UUID targetUuid, long now) {
        int windowTicks = Wave8Config.SIPHON_WHIP_MARKED_WALL_LATCH_TICKS.get();
        if (windowTicks <= 0 || INTEL_MARKS.isEmpty()) return false;

        String cSide = MatchManager.getPlayerTeam(caster.getUUID());
        if ("ATK".equals(cSide) || "DEF".equals(cSide)) {
            IntelMark m = INTEL_MARKS.get(targetUuid.toString() + "|" + cSide);
            if (m != null && now <= m.expiresAtTick) return true;
        }
        // Freeplay fallback: check personal mark or scoreboard team match
        IntelMark selfMark = INTEL_MARKS.get(targetUuid.toString() + "|" + caster.getUUID().toString());
        if (selfMark != null && now <= selfMark.expiresAtTick) return true;

        if (caster.getTeam() != null) {
            String scoreName = caster.getTeam().getName();
            for (IntelMark m : INTEL_MARKS.values()) {
                if (m.targetId.equals(targetUuid) && now <= m.expiresAtTick && m.scannerUuid != null) {
                    ServerPlayer sp = caster.serverLevel().getServer().getPlayerList().getPlayer(m.scannerUuid);
                    if (sp != null && sp.getTeam() != null && scoreName.equals(sp.getTeam().getName())) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    public static void beginLash(ServerLevel level, ServerPlayer caster) {
        if (!Wave8Config.SIPHON_WHIP_ENABLED.get()) return;
        long now = level.getServer().getTickCount();
        if (now < EMP_DISABLED_UNTIL.getOrDefault(caster.getUUID(), 0L)) {
            caster.displayClientMessage(Component.translatable("msg.breachable.siphon_whip.emp_jammed"), true);
            caster.stopUsingItem();
            return;
        }

        CHANNELING_PLAYERS.add(caster.getUUID());

        if (now - LAST_LASH_SOUND_TICK.getOrDefault(caster.getUUID(), -100L) >= 8) {
            LAST_LASH_SOUND_TICK.put(caster.getUUID(), now);
            level.playSound(null, caster.blockPosition(), Breachable.WHIP_CRACK_SOUND.get(), SoundSource.PLAYERS, 1.05F, 0.94F + level.random.nextFloat() * 0.14F);
        }

        TargetAcquisition acq = findLookTarget(level, caster, now);
        if (acq != null) {
            latchOntoTarget(level, caster, acq.target, acq.throughWall, now);
        }
    }

    public static void tickChannel(ServerLevel level, ServerPlayer caster) {
        if (!Wave8Config.SIPHON_WHIP_ENABLED.get()) return;
        long now = level.getServer().getTickCount();
        if (now < EMP_DISABLED_UNTIL.getOrDefault(caster.getUUID(), 0L)) {
            stopTether(level, caster, true);
            caster.stopUsingItem();
            return;
        }

        ActiveTether tether = ACTIVE_TETHERS.get(caster.getUUID());
        if (tether != null) {
            tether.lastChannelTick = now;
            return;
        }

        if (now % 2 == 0) {
            TargetAcquisition acq = findLookTarget(level, caster, now);
            if (acq != null) {
                latchOntoTarget(level, caster, acq.target, acq.throughWall, now);
            }
        }
    }

    private static void latchOntoTarget(ServerLevel level, ServerPlayer caster, LivingEntity target, boolean throughWall, long now) {
        ActiveTether tether = new ActiveTether(caster.getUUID(), target.getUUID(), now);
        ACTIVE_TETHERS.put(caster.getUUID(), tether);

        Vec3 eye = caster.getEyePosition();
        Vec3 chest = target.position().add(0.0, target.getBbHeight() * 0.56, 0.0);
        level.sendParticles(CRIMSON_DUST, chest.x, chest.y, chest.z, 14, 0.25, 0.30, 0.25, 0.05);

        if (now - LAST_LASH_SOUND_TICK.getOrDefault(caster.getUUID(), -100L) >= 10) {
            LAST_LASH_SOUND_TICK.put(caster.getUUID(), now);
            level.playSound(null, caster.blockPosition(), Breachable.WHIP_CRACK_SOUND.get(), SoundSource.PLAYERS, 0.98F, 1.06F);
        }
        if (target instanceof ServerPlayer vic) {
            vic.playNotifySound(Breachable.WHIP_CRACK_SOUND.get(), SoundSource.PLAYERS, 0.85F, 1.08F);
        }

        // Immediate initial wall carve when latching through a soft wall on a marked target!
        if (throughWall && Wave8Config.SIPHON_WHIP_WALL_BREACH_ENABLED.get()) {
            BeamPathResult path = evaluateBeamPath(level, caster, eye, chest);
            if (path.status == PathStatus.BREACHABLE) {
                carveAlongBeam(level, caster, tether, eye, chest, path, now);
            }
            caster.displayClientMessage(Component.translatable("msg.breachable.siphon_whip.marked_breach_latch"), true);
        }

        broadcastSync(level.getServer());
    }

    public static void stopTether(ServerLevel level, ServerPlayer caster, boolean notifyBreak) {
        CHANNELING_PLAYERS.remove(caster.getUUID());
        ActiveTether removed = ACTIVE_TETHERS.remove(caster.getUUID());
        if (removed != null) {
            if (notifyBreak) {
                caster.displayClientMessage(Component.translatable("msg.breachable.siphon_whip.broken"), true);
                level.playSound(null, caster.blockPosition(), SoundEvents.TRIPWIRE_CLICK_OFF, SoundSource.PLAYERS, 0.8F, 0.75F);
            }
            broadcastSync(level.getServer());
        }
    }

    public static int onEmpPulse(ServerLevel level, Vec3 center, double radius, int disableTicks) {
        if (!Wave8Config.SIPHON_WHIP_ENABLED.get()) return 0;
        double rSq = radius * radius;
        long until = level.getServer().getTickCount() + disableTicks;
        int hit = 0;
        for (ServerPlayer sp : level.players()) {
            if (sp.position().distanceToSqr(center) <= rSq
                    && (ACTIVE_TETHERS.containsKey(sp.getUUID())
                    || sp.getMainHandItem().is(Breachable.SIPHON_WHIP_ITEM.get())
                    || sp.getOffhandItem().is(Breachable.SIPHON_WHIP_ITEM.get()))) {
                EMP_DISABLED_UNTIL.put(sp.getUUID(), Math.max(EMP_DISABLED_UNTIL.getOrDefault(sp.getUUID(), 0L), until));
                stopTether(level, sp, true);
                sp.stopUsingItem();
                hit++;
            }
        }
        return hit;
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        if (!Wave8Config.SIPHON_WHIP_ENABLED.get()) return;
        MinecraftServer server = event.getServer();
        long now = server.getTickCount();

        // Periodically prune expired intel marks
        if (now % 20 == 0 && !INTEL_MARKS.isEmpty()) {
            INTEL_MARKS.values().removeIf(m -> now > m.expiresAtTick);
        }

        // Catch whip cancels via hotbar slot-swap / GUI open so players cannot bypass release cooldown
        if (!CHANNELING_PLAYERS.isEmpty()) {
            int cd = Math.max(0, Wave8Config.SIPHON_WHIP_RELEASE_COOLDOWN_TICKS.get());
            Iterator<UUID> cit = CHANNELING_PLAYERS.iterator();
            while (cit.hasNext()) {
                UUID pid = cit.next();
                ServerPlayer sp = server.getPlayerList().getPlayer(pid);
                if (sp == null) {
                    cit.remove();
                    continue;
                }
                if (!sp.isUsingItem() || !sp.getUseItem().is(Breachable.SIPHON_WHIP_ITEM.get())) {
                    cit.remove();
                    if (cd > 0 && !sp.getCooldowns().isOnCooldown(Breachable.SIPHON_WHIP_ITEM.get())) {
                        sp.getCooldowns().addCooldown(Breachable.SIPHON_WHIP_ITEM.get(), cd);
                    }
                }
            }
        }

        if (ACTIVE_TETHERS.isEmpty()) return;

        double maxRange = Math.max(3.0, Wave8Config.SIPHON_WHIP_RANGE.get());
        boolean preventEscape = Wave8Config.SIPHON_WHIP_PREVENT_ESCAPE.get();
        double pullStrength = Mth.clamp(Wave8Config.SIPHON_WHIP_LEASH_PULL_STRENGTH.get(), 0.15, 2.5);
        boolean reqLos = Wave8Config.SIPHON_WHIP_REQUIRE_LOS.get();
        boolean wallBreach = Wave8Config.SIPHON_WHIP_WALL_BREACH_ENABLED.get();
        int carveInterval = Math.max(1, Wave8Config.SIPHON_WHIP_CARVE_INTERVAL_TICKS.get());
        float baseDps = Wave8Config.SIPHON_WHIP_BASE_DPS.get().floatValue();
        float maxDps = Math.max(baseDps, Wave8Config.SIPHON_WHIP_MAX_DPS.get().floatValue());
        int rampTicks = Math.max(10, Wave8Config.SIPHON_WHIP_RAMP_TICKS.get());
        float healPerSec = Wave8Config.SIPHON_WHIP_HEAL_PER_SEC.get().floatValue();

        Iterator<Map.Entry<UUID, ActiveTether>> it = ACTIVE_TETHERS.entrySet().iterator();
        while (it.hasNext()) {
            ActiveTether t = it.next().getValue();
            ServerPlayer caster = server.getPlayerList().getPlayer(t.casterId);
            if (caster == null || !caster.isAlive() || caster.isSpectator()
                    || !caster.isUsingItem()
                    || !caster.getUseItem().is(Breachable.SIPHON_WHIP_ITEM.get())
                    || (now - t.lastChannelTick) > 5) {
                it.remove();
                continue;
            }

            ServerLevel level = caster.serverLevel();
            Entity ent = level.getEntity(t.targetId);
            if (!(ent instanceof LivingEntity target) || !target.isAlive() || target.isSpectator()
                    || target.level() != level) {
                it.remove();
                continue;
            }

            Vec3 eye = caster.getEyePosition();
            Vec3 chest = target.position().add(0.0, target.getBbHeight() * 0.56, 0.0);
            double dist = eye.distanceTo(chest);

            if ((!preventEscape && dist > maxRange) || dist > (maxRange + 14.0)) {
                it.remove();
                caster.displayClientMessage(Component.translatable("msg.breachable.siphon_whip.out_of_range"), true);
                level.playSound(null, caster.blockPosition(), SoundEvents.TRIPWIRE_CLICK_OFF, SoundSource.PLAYERS, 0.7F, 0.85F);
                continue;
            }

            // Siphon Breacher wall check & Chisels & Bits shoot-through hole carving!
            if (wallBreach) {
                BeamPathResult path = evaluateBeamPath(level, caster, eye, chest);
                if (path.status == PathStatus.BLOCKED) {
                    it.remove();
                    caster.displayClientMessage(Component.translatable("msg.breachable.siphon_whip.blocked_reinforced"), true);
                    level.playSound(null, caster.blockPosition(), SoundEvents.SHIELD_BLOCK, SoundSource.PLAYERS, 0.75F, 1.35F);
                    if (path.firstWallPoint != null) {
                        level.sendParticles(ParticleTypes.ELECTRIC_SPARK, path.firstWallPoint.x, path.firstWallPoint.y, path.firstWallPoint.z, 8, 0.12, 0.12, 0.12, 0.10);
                    }
                    continue;
                } else if (path.status == PathStatus.BREACHABLE) {
                    if ((now - t.lastCarveTick) >= carveInterval) {
                        carveAlongBeam(level, caster, t, eye, chest, path, now);
                    }
                }
            } else if (reqLos && !hasClearLos(level, caster, eye, target)) {
                it.remove();
                caster.displayClientMessage(Component.translatable("msg.breachable.siphon_whip.los_broken"), true);
                level.playSound(null, caster.blockPosition(), SoundEvents.TRIPWIRE_CLICK_OFF, SoundSource.PLAYERS, 0.7F, 0.75F);
                continue;
            }

            // ESCAPE-PROOF WHIP LEASH
            if (preventEscape && dist >= (maxRange * 0.92)) {
                Vec3 casterBody = caster.position().add(0.0, caster.getBbHeight() * 0.50, 0.0);
                Vec3 toCaster = casterBody.subtract(chest);
                double len = toCaster.length();
                if (len > 0.05) {
                    Vec3 pullDir = toCaster.scale(1.0 / len);
                    double excess = Math.max(0.0, dist - maxRange);

                    Vec3 curVel = target.getDeltaMovement();
                    double alongPull = curVel.dot(pullDir);
                    Vec3 tangVel = alongPull < 0.0 ? curVel.subtract(pullDir.scale(alongPull)) : curVel;

                    double yankSpeed = pullStrength * (dist >= maxRange ? 1.0 : 0.45) + Math.min(1.15, excess * 0.42);
                    double liftY = target.onGround() ? 0.16 : Math.max(0.0, pullDir.y * 0.25);

                    Vec3 newVel = new Vec3(
                            tangVel.x * 0.35 + pullDir.x * yankSpeed,
                            Math.max(curVel.y * 0.5, liftY + pullDir.y * yankSpeed * 0.55),
                            tangVel.z * 0.35 + pullDir.z * yankSpeed
                    );
                    target.setDeltaMovement(newVel);
                    target.hasImpulse = true;
                    target.hurtMarked = true;

                    if (dist >= maxRange * 0.97 && (now - t.lastYankFxTick) >= 12) {
                        t.lastYankFxTick = now;
                        level.playSound(null, target.blockPosition(), Breachable.WHIP_CRACK_SOUND.get(), SoundSource.PLAYERS, 0.75F, 1.25F);
                        level.sendParticles(CRIMSON_DUST, chest.x, chest.y, chest.z, 10, 0.24, 0.28, 0.24, 0.06);
                        if (target instanceof ServerPlayer vic) {
                            vic.displayClientMessage(Component.translatable("msg.breachable.siphon_whip.yanked"), true);
                        }
                    }
                }
            }

            t.latchedTicks++;
            float rampFrac = Mth.clamp(t.latchedTicks / (float) rampTicks, 0.0F, 1.0F);

            if (t.latchedTicks % 10 == 0) {
                float curDps = Mth.lerp(rampFrac, baseDps, maxDps);
                float halfSecDmg = curDps * 0.5F;
                if (halfSecDmg > 0.05F) {
                    MatchStatsTracker.tagHitContext(target.getUUID(), "Life Siphon Whip", false, false, now);
                    target.invulnerableTime = 0;
                    target.hurt(level.damageSources().indirectMagic(caster, caster), halfSecDmg);
                }

                float halfSecHeal = healPerSec * 0.5F;
                if (halfSecHeal > 0.01F) {
                    if (caster.getHealth() < caster.getMaxHealth()) {
                        caster.heal(halfSecHeal);
                    }
                    MedSystemCompat.healPlayerAmount(caster, halfSecHeal);
                    level.sendParticles(ParticleTypes.HEART, caster.getX(), caster.getY() + 1.85, caster.getZ(), 1, 0.18, 0.1, 0.18, 0.01);
                }

                Vec3 mid = chest.lerp(eye, 0.45);
                level.sendParticles(CRIMSON_DUST, chest.x, chest.y, chest.z, 6, 0.2, 0.25, 0.2, 0.03);
                level.sendParticles(CRIMSON_DUST, mid.x, mid.y, mid.z, 4, 0.12, 0.12, 0.12, 0.02);
                level.playSound(null, target.blockPosition(), SoundEvents.WITHER_AMBIENT, SoundSource.PLAYERS, 0.25F, 1.85F + rampFrac * 0.35F);
            }
        }

        broadcastSync(server);
    }

    /** Carves a shoot-through C&B hole along the beam through breachable soft blocks and plays slicing FX. */
    private static void carveAlongBeam(
            ServerLevel level, ServerPlayer caster, ActiveTether tether,
            Vec3 eye, Vec3 chest, BeamPathResult path, long now
    ) {
        tether.lastCarveTick = now;
        double maxHard = Wave8Config.SIPHON_WHIP_MAX_BREACH_HARDNESS.get();
        double holeBits = Wave8Config.SIPHON_WHIP_HOLE_RADIUS_BITS.get();
        boolean allowBar = Wave8Config.SIPHON_WHIP_BREACH_BARRICADES.get();
        boolean allowCastle = Wave8Config.SIPHON_WHIP_BREACH_CASTLE.get();
        boolean allowUnconf = Wave8Config.SIPHON_WHIP_BREACH_UNCONFIGURED.get();

        boolean carved = false;
        if (BreachConfig.ENABLE_CHISEL_HOLES.get() && ModList.get().isLoaded("chiselsandbits")) {
            carved = ChiselCompat.carveSiphonWhipBeam(
                    level, eye, chest, holeBits, maxHard, allowBar, allowCastle, allowUnconf, caster
            );
        } else if (tether.latchedTicks % 8 == 0) {
            // Clean fallback when Chisels & Bits is not installed: shatter soft blocks in beam path
            BarricadeData barData = BarricadeData.get(level);
            for (BlockPos bp : path.wallBlocks) {
                ResetData.recordOriginal(level, bp);
                BarricadeData.BarricadeGroup grp = barData.getAt(bp);
                if (grp != null) barData.removeBlock(bp);
                level.destroyBlock(bp, false, caster);
                carved = true;
            }
        }

        if (carved && path.firstWallPoint != null) {
            Vec3 fx = path.firstWallPoint;
            level.sendParticles(CRIMSON_DUST, fx.x, fx.y, fx.z, 6, 0.16, 0.16, 0.16, 0.04);
            level.sendParticles(ParticleTypes.ELECTRIC_SPARK, fx.x, fx.y, fx.z, 4, 0.12, 0.12, 0.12, 0.08);
            if ((now - tether.lastCarveSoundTick) >= 7) {
                tether.lastCarveSoundTick = now;
                level.playSound(null, fx.x, fx.y, fx.z, SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 0.55F, 1.55F);
            }
        }
    }

    /**
     * Evaluates all colliding blocks along the beam segment eye -> dest:
     * - CLEAR: zero colliding wall blocks (unobstructed LoS)
     * - BREACHABLE: 1..maxWallBlocks solid blocks, ALL passing Reinforcement/Mira/Shield/Hardness checks
     * - BLOCKED: hit a Reinforced Wall, Mira Window, Deployable Shield, block > maxHardness, or > maxWallBlocks
     */
    private static BeamPathResult evaluateBeamPath(ServerLevel level, ServerPlayer caster, Vec3 eye, Vec3 dest) {
        BlockHitResult quick = level.clip(new ClipContext(eye, dest, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, caster));
        if (quick.getType() == HitResult.Type.MISS || quick.getLocation().distanceToSqr(dest) <= 0.36) {
            return new BeamPathResult(PathStatus.CLEAR, null, Set.of());
        }

        Vec3 delta = dest.subtract(eye);
        double totalLen = delta.length();
        if (totalLen < 0.05) return new BeamPathResult(PathStatus.CLEAR, null, Set.of());
        Vec3 dir = delta.scale(1.0 / totalLen);

        double maxHard = Wave8Config.SIPHON_WHIP_MAX_BREACH_HARDNESS.get();
        int maxWallBlocks = Math.max(1, Wave8Config.SIPHON_WHIP_MAX_WALL_BLOCKS.get());
        boolean allowBar = Wave8Config.SIPHON_WHIP_BREACH_BARRICADES.get();
        boolean allowCastle = Wave8Config.SIPHON_WHIP_BREACH_CASTLE.get();
        boolean allowUnconf = Wave8Config.SIPHON_WHIP_BREACH_UNCONFIGURED.get();
        boolean hasChisel = BreachConfig.ENABLE_CHISEL_HOLES.get() && ModList.get().isLoaded("chiselsandbits");

        Set<BlockPos> wallBlocks = new LinkedHashSet<>();
        Vec3 firstWallPt = quick.getLocation();

        int steps = Math.max(4, (int) Math.ceil(totalLen / 0.20));
        BlockPos lastChecked = null;
        for (int i = 1; i < steps; i++) {
            double t = (i / (double) steps) * totalLen;
            Vec3 sample = eye.add(dir.scale(t));
            BlockPos bp = BlockPos.containing(sample);
            if (bp.equals(lastChecked)) continue;
            lastChecked = bp;

            BlockState state = level.getBlockState(bp);
            if (state.isAir() || state.getCollisionShape(level, bp).isEmpty()) continue;

            // Check if this colliding block is breachable (Reinforcements, Mira & Shields ALWAYS return false!)
            boolean ok = hasChisel
                    ? ChiselCompat.canWhipBreachBlock(level, bp, sample, dir, maxHard, allowBar, allowCastle, allowUnconf)
                    : canWhipBreachBlockFallback(level, bp, state, maxHard, allowBar, allowCastle, allowUnconf);
            if (!ok) {
                return new BeamPathResult(PathStatus.BLOCKED, sample, wallBlocks);
            }
            wallBlocks.add(bp);
            if (wallBlocks.size() > maxWallBlocks) {
                return new BeamPathResult(PathStatus.BLOCKED, firstWallPt, wallBlocks);
            }
        }

        if (wallBlocks.isEmpty()) {
            return new BeamPathResult(PathStatus.CLEAR, null, Set.of());
        }
        return new BeamPathResult(PathStatus.BREACHABLE, firstWallPt, wallBlocks);
    }

    private static boolean canWhipBreachBlockFallback(
            ServerLevel level, BlockPos pos, BlockState state,
            double maxHardness, boolean allowBarricade, boolean allowCastle, boolean allowUnconfigured
    ) {
        if (state.getDestroySpeed(level, pos) < 0f) return false;
        if (ReinforcementManager.isValidReinforcedBlock(level, pos)) return false;
        if (MiraData.get(level).isMiraBlock(pos) || ShieldData.get(level).isShieldBlock(pos)) return false;
        BarricadeData.BarricadeGroup barGroup = BarricadeData.get(level).getAt(pos);
        if (barGroup != null) {
            return barGroup.armored() ? allowCastle : allowBarricade;
        }
        if (KineticBarrierData.get(level).isBarrierBlock(pos)) {
            return KineticBarrierManager.getBarrierSpec().hardness() <= maxHardness;
        }
        if (FoamData.get(level).isFoamBlock(pos)) {
            return FoamManager.getFoamSpec().hardness() <= maxHardness;
        }
        BreachConfig.BlockSpec spec = BreachConfig.getBlockSpec(state);
        if (spec != null) {
            return spec.hardness() <= maxHardness;
        }
        return allowUnconfigured && state.getDestroySpeed(level, pos) <= (float) maxHardness;
    }

    private record TargetAcquisition(LivingEntity target, boolean throughWall) {}

    @Nullable
    private static TargetAcquisition findLookTarget(ServerLevel level, ServerPlayer caster, long now) {
        double range = Math.max(3.0, Wave8Config.SIPHON_WHIP_RANGE.get());
        boolean reqLos = Wave8Config.SIPHON_WHIP_REQUIRE_LOS.get();
        boolean wallBreach = Wave8Config.SIPHON_WHIP_WALL_BREACH_ENABLED.get();
        Vec3 eye = caster.getEyePosition();
        Vec3 look = caster.getLookAngle().normalize();
        Vec3 rayEnd = eye.add(look.scale(range));

        LivingEntity best = null;
        boolean bestThroughWall = false;
        double bestScore = Double.MAX_VALUE;

        AABB box = new AABB(eye, rayEnd).inflate(1.6);
        for (LivingEntity cand : level.getEntitiesOfClass(LivingEntity.class, box)) {
            if (cand == caster || !cand.isAlive() || cand.isSpectator()) continue;
            if (isFriendly(caster, cand)) continue;

            Vec3 chest = cand.position().add(0.0, cand.getBbHeight() * 0.56, 0.0);
            Vec3 to = chest.subtract(eye);
            double dist = to.length();
            if (dist > range || dist < 0.35) continue;

            double dot = to.scale(1.0 / dist).dot(look);
            if (dot < 0.90) continue; // ~25-degree forgiving whip cone in open sight

            Optional<Vec3> directHit = cand.getBoundingBox().inflate(0.55).clip(eye, rayEnd);
            if (directHit.isEmpty() && dot < 0.95) continue;

            boolean clearLos = hasClearLos(level, caster, eye, cand);
            boolean viaWall = false;
            if (reqLos && !clearLos) {
                // Only allow latching through walls if target was marked by team intel within the 5s window AND path is breachable!
                if (!wallBreach || dot < 0.94 || !isTargetMarkedFor(caster, cand.getUUID(), now)) {
                    continue;
                }
                BeamPathResult path = evaluateBeamPath(level, caster, eye, chest);
                if (path.status == PathStatus.BLOCKED) {
                    continue;
                }
                viaWall = (path.status == PathStatus.BREACHABLE);
            }

            double score = (1.0 - dot) * 20.0 + dist * 0.08 + (viaWall ? 0.5 : 0.0);
            if (score < bestScore) {
                bestScore = score;
                best = cand;
                bestThroughWall = viaWall;
            }
        }
        return best != null ? new TargetAcquisition(best, bestThroughWall) : null;
    }

    private static boolean hasClearLos(ServerLevel level, ServerPlayer caster, Vec3 eye, LivingEntity target) {
        Vec3[] pts = {
                target.position().add(0.0, target.getBbHeight() * 0.58, 0.0),
                target.getEyePosition()
        };
        for (Vec3 dest : pts) {
            BlockHitResult hit = level.clip(new ClipContext(
                    eye, dest, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, caster
            ));
            if (hit.getType() == HitResult.Type.MISS || hit.getLocation().distanceToSqr(dest) <= 0.45) {
                return true;
            }
        }
        return false;
    }

    private static boolean isFriendly(ServerPlayer caster, LivingEntity other) {
        String cSide = MatchManager.getCombatantTeam(caster.getUUID());
        if ("ATK".equals(cSide) || "DEF".equals(cSide)) {
            if (cSide.equals(MatchManager.getCombatantTeam(other.getUUID()))) return true;
        }
        return caster.getTeam() != null && other.getTeam() != null && caster.getTeam().equals(other.getTeam());
    }

    private static void broadcastSync(MinecraftServer server) {
        int rampTicks = Math.max(10, Wave8Config.SIPHON_WHIP_RAMP_TICKS.get());

        Map<ServerLevel, List<SiphonWhipSyncPayload.TetherArc>> perLevel = new HashMap<>();
        for (ActiveTether t : ACTIVE_TETHERS.values()) {
            ServerPlayer caster = server.getPlayerList().getPlayer(t.casterId);
            if (caster == null) continue;
            ServerLevel level = caster.serverLevel();
            Entity target = level.getEntity(t.targetId);
            if (!(target instanceof LivingEntity liv)) continue;

            Vec3 right = caster.getLookAngle().cross(new Vec3(0, 1, 0));
            if (right.lengthSqr() > 1e-4) right = right.normalize();
            Vec3 start = caster.getEyePosition().add(right.scale(0.32)).add(0.0, -0.32, 0.0).add(caster.getLookAngle().scale(0.45));
            Vec3 end = liv.position().add(0.0, liv.getBbHeight() * 0.56, 0.0);
            float ramp = Mth.clamp(t.latchedTicks / (float) rampTicks, 0.0F, 1.0F);
            perLevel.computeIfAbsent(level, k -> new ArrayList<>())
                    .add(new SiphonWhipSyncPayload.TetherArc(t.casterId, t.targetId, start.x, start.y, start.z, end.x, end.y, end.z, ramp));
        }

        for (ServerPlayer viewer : server.getPlayerList().getPlayers()) {
            List<SiphonWhipSyncPayload.TetherArc> arcs = perLevel.getOrDefault(viewer.serverLevel(), List.of());
            boolean isCaster = false;
            boolean isVictim = false;
            float myRamp = 0.0F;
            String otherName = "";

            ActiveTether myCast = ACTIVE_TETHERS.get(viewer.getUUID());
            if (myCast != null) {
                isCaster = true;
                myRamp = Mth.clamp(myCast.latchedTicks / (float) rampTicks, 0.0F, 1.0F);
                Entity tgt = viewer.serverLevel().getEntity(myCast.targetId);
                otherName = tgt != null ? tgt.getDisplayName().getString() : "Target";
            } else {
                for (ActiveTether t : ACTIVE_TETHERS.values()) {
                    if (t.targetId.equals(viewer.getUUID())) {
                        isVictim = true;
                        myRamp = Mth.clamp(t.latchedTicks / (float) rampTicks, 0.0F, 1.0F);
                        ServerPlayer cp = server.getPlayerList().getPlayer(t.casterId);
                        otherName = cp != null ? cp.getGameProfile().getName() : "Enemy";
                        break;
                    }
                }
            }
            PacketDistributor.sendToPlayer(viewer, new SiphonWhipSyncPayload(isCaster, isVictim, myRamp, otherName, arcs));
        }
    }

    public static void onCombatantEliminated(ServerLevel level, UUID entityId) {
        boolean changed = ACTIVE_TETHERS.remove(entityId) != null;
        changed |= ACTIVE_TETHERS.values().removeIf(t -> t.targetId.equals(entityId));
        INTEL_MARKS.values().removeIf(m -> m.targetId.equals(entityId));
        if (changed) {
            broadcastSync(level.getServer());
        }
    }

    public static void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        UUID id = event.getEntity().getUUID();
        ACTIVE_TETHERS.remove(id);
        EMP_DISABLED_UNTIL.remove(id);
        LAST_LASH_SOUND_TICK.remove(id);
        CHANNELING_PLAYERS.remove(id);
        INTEL_MARKS.values().removeIf(m -> m.targetId.equals(id));
    }

    public static void clearAll(@Nullable ServerLevel level) {
        ACTIVE_TETHERS.clear();
        EMP_DISABLED_UNTIL.clear();
        CHANNELING_PLAYERS.clear();
        INTEL_MARKS.clear();
        if (level != null) {
            for (ServerPlayer sp : level.getServer().getPlayerList().getPlayers()) {
                PacketDistributor.sendToPlayer(sp, SiphonWhipSyncPayload.empty());
            }
        }
    }
}
