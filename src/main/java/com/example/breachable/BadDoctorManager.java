package com.example.breachable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.Locale;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Server engine for "The Bad Doctor" (Wave 32 DEF Operator):
 * - Places cloaked Biotoxin Traps on any solid floor (invisible >2.5 blocks to enemies; shimmer up close & on drones).
 * - Triggering inflicts 1 random non-lethal Disease from 6 tactical debuffs:
 *   1. COUGH            (Reizhusten): Loud 3D spatial cough clips every 4-6s + brief sprint stutter!
 *   2. SENSITIVITY      (Nervenzucken): Shifts mouse sensitivity +/-5% every 5s in RAM (never modifies options.txt)!
 *   3. MIGRAINE         (Migräne): Pulsing tunnel-vision vignette, subtle FOV sway & local tinnitus ring!
 *   4. WEAKNESS         (Muskelschwäche): Slowness I + jumping disabled (aiming & shooting stay 100% normal)!
 *   5. DELIRIUM         (Wahn): Phantom 3D footsteps, reload clicks & barricade creaks played locally!
 *   6. FEVER_AURA       (Fieber-Aura): Warm red haze + spreads disease to teammates standing too close (<2.6m)!
 * - Counterplay & Cures:
 *   * Traps destroyed by gunfire, melee, explosions, or EMP.
 *   * Diseases are NEVER lethal and are instantly cured by Tactical Scanner Heal-Scan or King's Gambit Tempo!
 */
public final class BadDoctorManager {
    public static final byte DISEASE_NONE = 0;
    public static final byte DISEASE_COUGH = 1;
    public static final byte DISEASE_SENSITIVITY = 2;
    public static final byte DISEASE_MIGRAINE = 3;
    public static final byte DISEASE_WEAKNESS = 4;
    public static final byte DISEASE_DELIRIUM = 5;
    public static final byte DISEASE_FEVER_AURA = 6;

    private static final DustParticleOptions TOXIN_DUST =
            new DustParticleOptions(new Vector3f(0.24F, 0.94F, 0.28F), 1.0F);
    private static final DustParticleOptions FEVER_DUST =
            new DustParticleOptions(new Vector3f(0.95F, 0.28F, 0.14F), 0.95F);
    private static final DustParticleOptions CURE_DUST =
            new DustParticleOptions(new Vector3f(0.26F, 0.92F, 0.96F), 1.15F);

    private static final class PlacedTrap {
        final ServerLevel level;
        final BlockPos floorPos;
        final BlockPos trapPos;
        final Vec3 pos;
        final UUID ownerUuid;
        final String ownerTeam;
        final String ownerScoreTeam;
        final long armedAtTick;

        PlacedTrap(ServerLevel level, BlockPos floorPos, BlockPos trapPos, Vec3 pos,
                   UUID ownerUuid, String ownerTeam, String ownerScoreTeam, long armedAtTick) {
            this.level = level;
            this.floorPos = floorPos.immutable();
            this.trapPos = trapPos.immutable();
            this.pos = pos;
            this.ownerUuid = ownerUuid;
            this.ownerTeam = ownerTeam;
            this.ownerScoreTeam = ownerScoreTeam;
            this.armedAtTick = armedAtTick;
        }
    }

    private static final class ActiveInfection {
        final ServerLevel level;
        final UUID victimId;
        final byte diseaseId;
        final byte symptomVariant; // 0 or 1 (50/50 roll on infection)
        final long startedTick;
        final long expiresAtTick;
        float sensitivityMult = 1.0F;
        long nextCoughTick = 0L;
        long nextSensShiftTick = 0L;
        final Map<UUID, Integer> contagionExposure = new HashMap<>();

        ActiveInfection(ServerLevel level, UUID victimId, byte diseaseId, byte symptomVariant, long now, long expiresAtTick) {
            this.level = level;
            this.victimId = victimId;
            this.diseaseId = diseaseId;
            this.symptomVariant = symptomVariant;
            this.startedTick = now;
            this.expiresAtTick = expiresAtTick;
        }
    }

    private static final List<PlacedTrap> TRAPS = new ArrayList<>();
    private static final Map<UUID, ActiveInfection> INFECTIONS = new HashMap<>();
    private static boolean hadActiveSync = false;

    private BadDoctorManager() {}

    public static boolean isInfected(UUID entityId) {
        return INFECTIONS.containsKey(entityId);
    }

    public static byte getDiseaseId(UUID entityId) {
        ActiveInfection inf = INFECTIONS.get(entityId);
        return inf != null ? inf.diseaseId : DISEASE_NONE;
    }

    public static boolean tryPlaceTrap(ServerLevel level, ServerPlayer owner, BlockPos floorPos, BlockPos trapPos, Vec3 clickLoc) {
        if (!Wave8Config.BAD_DOCTOR_ENABLED.get()) return false;
        if (!level.getBlockState(floorPos).isFaceSturdy(level, floorPos, Direction.UP)) {
            owner.displayClientMessage(Component.translatable("msg.breachable.bad_doctor.floor_only"), true);
            return false;
        }
        if (!level.getBlockState(trapPos).canBeReplaced()) {
            owner.displayClientMessage(Component.translatable("msg.breachable.bad_doctor.blocked"), true);
            return false;
        }

        for (PlacedTrap t : TRAPS) {
            if (t.level == level && t.trapPos.equals(trapPos)) {
                owner.displayClientMessage(Component.translatable("msg.breachable.bad_doctor.already_here"), true);
                return false;
            }
        }

        int maxTraps = Math.max(1, Wave8Config.BAD_DOCTOR_MAX_ACTIVE_TRAPS.get());
        List<PlacedTrap> mine = new ArrayList<>();
        for (PlacedTrap t : TRAPS) {
            if (t.ownerUuid.equals(owner.getUUID())) mine.add(t);
        }
        if (mine.size() >= maxTraps) {
            TRAPS.remove(mine.get(0));
        }

        long now = level.getServer().getTickCount();
        int armTicks = Math.max(4, Wave8Config.BAD_DOCTOR_TRAP_ARM_TICKS.get());
        String side = resolveTeam(owner);
        String scoreTeam = owner.getTeam() != null ? owner.getTeam().getName() : "";

        double tx = Mth.clamp(clickLoc.x, trapPos.getX() + 0.22, trapPos.getX() + 0.78);
        double tz = Mth.clamp(clickLoc.z, trapPos.getZ() + 0.22, trapPos.getZ() + 0.78);
        double ty = trapPos.getY() + 0.005;

        TRAPS.add(new PlacedTrap(level, floorPos, trapPos, new Vec3(tx, ty, tz), owner.getUUID(), side, scoreTeam, now + armTicks));

        level.playSound(null, trapPos, SoundEvents.IRON_TRAPDOOR_CLOSE, SoundSource.BLOCKS, 0.55F, 1.55F);
        level.sendParticles(TOXIN_DUST, tx, ty + 0.12, tz, 6, 0.12, 0.05, 0.12, 0.02);
        owner.displayClientMessage(Component.translatable("msg.breachable.bad_doctor.placed"), true);
        return true;
    }

    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        if (event.getHand() != InteractionHand.MAIN_HAND) return;
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        if (!(event.getEntity() instanceof ServerPlayer sp) || !sp.isShiftKeyDown()) return;
        if (TRAPS.isEmpty()) return;

        BlockPos clicked = event.getPos();
        BlockPos above = clicked.above();
        Iterator<PlacedTrap> it = TRAPS.iterator();
        while (it.hasNext()) {
            PlacedTrap t = it.next();
            if (t.level == level && (t.floorPos.equals(clicked) || t.trapPos.equals(clicked) || t.trapPos.equals(above))) {
                if (t.ownerUuid.equals(sp.getUUID()) || sp.getAbilities().instabuild) {
                    it.remove();
                    if (!sp.getAbilities().instabuild) {
                        ItemStack ret = new ItemStack(Breachable.BAD_DOCTOR_TRAP_ITEM.get());
                        if (!sp.getInventory().add(ret)) {
                            sp.drop(ret, false);
                        }
                    }
                    level.playSound(null, t.trapPos, SoundEvents.ITEM_PICKUP, SoundSource.PLAYERS, 0.75F, 1.25F);
                    sp.displayClientMessage(Component.translatable("msg.breachable.bad_doctor.picked_up"), true);
                    event.setCanceled(true);
                    event.setCancellationResult(InteractionResult.CONSUME);
                    return;
                }
            }
        }
    }

    public static void onLeftClickBlock(PlayerInteractEvent.LeftClickBlock event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        if (TRAPS.isEmpty()) return;
        BlockPos pos = event.getPos();
        if (tryDestroyTrapAt(level, pos) || tryDestroyTrapAt(level, pos.above())) {
            event.setCanceled(true);
        }
    }

    public static void onBlockBreak(ServerLevel level, BlockPos pos) {
        if (TRAPS.isEmpty()) return;
        Iterator<PlacedTrap> it = TRAPS.iterator();
        while (it.hasNext()) {
            PlacedTrap t = it.next();
            if (t.level == level && (t.floorPos.equals(pos) || t.trapPos.equals(pos))) {
                destroyTrapFx(level, t);
                it.remove();
            }
        }
    }

    public static boolean tryDestroyTrapAt(ServerLevel level, BlockPos pos) {
        if (TRAPS.isEmpty()) return false;
        Iterator<PlacedTrap> it = TRAPS.iterator();
        while (it.hasNext()) {
            PlacedTrap t = it.next();
            if (t.level == level && (t.trapPos.equals(pos) || t.floorPos.equals(pos))) {
                destroyTrapFx(level, t);
                it.remove();
                return true;
            }
        }
        return false;
    }

    public static boolean tryBulletHitAt(ServerLevel level, BlockPos pos, float dmg) {
        return tryDestroyTrapAt(level, pos);
    }

    public static void onExplosion(ServerLevel level, Vec3 center, float rawRadius) {
        if (TRAPS.isEmpty()) return;
        double rSq = (rawRadius + 1.8) * (rawRadius + 1.8);
        Iterator<PlacedTrap> it = TRAPS.iterator();
        while (it.hasNext()) {
            PlacedTrap t = it.next();
            if (t.level == level && t.pos.distanceToSqr(center) <= rSq) {
                destroyTrapFx(level, t);
                it.remove();
            }
        }
    }

    public static int onEmpPulse(ServerLevel level, Vec3 center, double radius) {
        if (TRAPS.isEmpty()) return 0;
        double rSq = (radius + 1.2) * (radius + 1.2);
        int destroyed = 0;
        Iterator<PlacedTrap> it = TRAPS.iterator();
        while (it.hasNext()) {
            PlacedTrap t = it.next();
            if (t.level == level && t.pos.distanceToSqr(center) <= rSq) {
                destroyTrapFx(level, t);
                it.remove();
                destroyed++;
            }
        }
        return destroyed;
    }

    private static void destroyTrapFx(ServerLevel level, PlacedTrap t) {
        level.playSound(null, t.trapPos, SoundEvents.GLASS_BREAK, SoundSource.BLOCKS, 0.75F, 1.35F);
        level.sendParticles(ParticleTypes.ELECTRIC_SPARK, t.pos.x, t.pos.y + 0.12, t.pos.z, 10, 0.14, 0.08, 0.14, 0.08);
        level.sendParticles(TOXIN_DUST, t.pos.x, t.pos.y + 0.12, t.pos.z, 8, 0.16, 0.08, 0.16, 0.03);
    }

    public static boolean cureEntity(ServerLevel level, LivingEntity target, String cureSourceKey) {
        ActiveInfection removed = INFECTIONS.remove(target.getUUID());
        if (removed == null) return false;

        if (removed.diseaseId == DISEASE_WEAKNESS) {
            target.removeEffect(MobEffects.MOVEMENT_SLOWDOWN);
        }
        level.sendParticles(CURE_DUST, target.getX(), target.getY() + 1.05, target.getZ(), 14, 0.30, 0.45, 0.30, 0.04);
        if (target instanceof ServerPlayer sp) {
            sp.playNotifySound(SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 0.90F, 1.55F);
            sp.displayClientMessage(Component.translatable(cureSourceKey), true);
            syncSinglePlayer(level.getServer(), sp);
        }
        return true;
    }

    public static int cureTeammatesInRadius(ServerLevel level, ServerPlayer healer, double radius, String cureSourceKey) {
        int cured = 0;
        if (cureEntity(level, healer, cureSourceKey)) {
            cured++;
        }
        double rSq = radius * radius;
        String hSide = resolveTeam(healer);
        String hScore = healer.getTeam() != null ? healer.getTeam().getName() : "";

        for (ServerPlayer ally : level.players()) {
            if (ally == healer || !ally.isAlive() || ally.isSpectator()) continue;
            if (radius > 0 && ally.position().distanceToSqr(healer.position()) > rSq) continue;
            if (!isAllied(healer.getUUID(), hSide, hScore, ally)) continue;
            if (cureEntity(level, ally, cureSourceKey)) {
                cured++;
            }
        }
        return cured;
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        if (!Wave8Config.BAD_DOCTOR_ENABLED.get()) return;
        MinecraftServer server = event.getServer();
        long now = server.getTickCount();

        if (TRAPS.isEmpty() && INFECTIONS.isEmpty()) {
            if (hadActiveSync) {
                hadActiveSync = false;
                for (ServerPlayer sp : server.getPlayerList().getPlayers()) {
                    PacketDistributor.sendToPlayer(sp, BadDoctorSyncPayload.empty());
                }
            }
            return;
        }

        double trigRadius = Mth.clamp(Wave8Config.BAD_DOCTOR_TRAP_TRIGGER_RADIUS.get(), 0.45, 2.5);
        Iterator<PlacedTrap> tit = TRAPS.iterator();
        while (tit.hasNext()) {
            PlacedTrap t = tit.next();
            if (!t.level.getBlockState(t.floorPos).isFaceSturdy(t.level, t.floorPos, Direction.UP)) {
                destroyTrapFx(t.level, t);
                tit.remove();
                continue;
            }
            if (now < t.armedAtTick) continue;

            AABB box = new AABB(
                    t.pos.x - trigRadius, t.pos.y - 0.15, t.pos.z - trigRadius,
                    t.pos.x + trigRadius, t.pos.y + 1.25, t.pos.z + trigRadius
            );
            LivingEntity victim = null;
            for (LivingEntity cand : t.level.getEntitiesOfClass(LivingEntity.class, box)) {
                if (!cand.isAlive() || cand.isSpectator()) continue;
                if (!(cand instanceof ServerPlayer || (cand instanceof SquadMinionEntity bot && bot.isMatchBot()))) continue;
                if (isAllied(t.ownerUuid, t.ownerTeam, t.ownerScoreTeam, cand)) continue;
                double dx = cand.getX() - t.pos.x;
                double dz = cand.getZ() - t.pos.z;
                if (dx * dx + dz * dz <= trigRadius * trigRadius) {
                    victim = cand;
                    break;
                }
            }

            if (victim != null) {
                tit.remove();
                triggerTrap(t, victim, now);
            }
        }

        int sensInterval = Math.max(20, Wave8Config.BAD_DOCTOR_SENS_INTERVAL_TICKS.get());
        float sensStep = Wave8Config.BAD_DOCTOR_SENS_STEP.get().floatValue();
        double contagionRad = Math.max(1.0, Wave8Config.BAD_DOCTOR_FEVER_CONTAGION_RADIUS.get());
        int contagionTicksNeeded = Math.max(10, Wave8Config.BAD_DOCTOR_FEVER_CONTAGION_TICKS.get());

        List<Map.Entry<ServerLevel, LivingEntity>> pendingContagions = null;

        Iterator<Map.Entry<UUID, ActiveInfection>> iit = INFECTIONS.entrySet().iterator();
        while (iit.hasNext()) {
            ActiveInfection inf = iit.next().getValue();
            Entity ent = inf.level.getEntity(inf.victimId);
            if (!(ent instanceof LivingEntity victim) || !victim.isAlive() || victim.isSpectator()) {
                iit.remove();
                continue;
            }
            if (inf.expiresAtTick > 0 && now >= inf.expiresAtTick) {
                iit.remove();
                if (inf.diseaseId == DISEASE_WEAKNESS) {
                    victim.removeEffect(MobEffects.MOVEMENT_SLOWDOWN);
                }
                if (victim instanceof ServerPlayer sp) {
                    sp.displayClientMessage(Component.translatable("msg.breachable.bad_doctor.recovered"), true);
                }
                continue;
            }

            switch (inf.diseaseId) {
                case DISEASE_COUGH -> {
                    if (now >= inf.nextCoughTick) {
                        int minT = Math.max(20, Wave8Config.BAD_DOCTOR_COUGH_MIN_TICKS.get());
                        int maxT = Math.max(minT + 10, Wave8Config.BAD_DOCTOR_COUGH_MAX_TICKS.get());
                        inf.nextCoughTick = now + minT + inf.level.random.nextInt(maxT - minT + 1);

                        float pitch = 0.90F + inf.level.random.nextFloat() * 0.22F;
                        inf.level.playSound(null, victim.getX(), victim.getEyeY(), victim.getZ(),
                                Breachable.DOCTOR_COUGH_SOUND.get(), SoundSource.PLAYERS, 1.35F, pitch);
                        inf.level.sendParticles(TOXIN_DUST, victim.getX(), victim.getEyeY() - 0.1, victim.getZ(), 5, 0.18, 0.12, 0.18, 0.02);

                        if (victim.isSprinting()) {
                            victim.setSprinting(false);
                        }
                    }
                }
                case DISEASE_SENSITIVITY -> {
                    if (now >= inf.nextSensShiftTick) {
                        inf.nextSensShiftTick = now + sensInterval;
                        boolean up = inf.level.random.nextBoolean();
                        if (inf.sensitivityMult >= 1.24F) up = false;
                        else if (inf.sensitivityMult <= 0.76F) up = true;
                        float next = inf.sensitivityMult + (up ? sensStep : -sensStep);
                        if (Math.abs(next - 1.0F) < 0.01F) {
                            next = up ? (1.0F + sensStep) : (1.0F - sensStep);
                        }
                        inf.sensitivityMult = Mth.clamp(next, 0.70F, 1.30F);
                    }
                }
                case DISEASE_WEAKNESS -> {
                    if (now % 10 == 0) {
                        victim.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 20, 0, false, false, false));
                    }
                    if (!victim.onGround() && victim.getDeltaMovement().y > 0.18) {
                        Vec3 v = victim.getDeltaMovement();
                        victim.setDeltaMovement(v.x, 0.08, v.z);
                        victim.hurtMarked = true;
                    }
                }
                case DISEASE_FEVER_AURA -> {
                    if (now % 20 == 0) {
                        inf.level.sendParticles(FEVER_DUST, victim.getX(), victim.getY() + 1.0, victim.getZ(), 6, 0.35, 0.45, 0.35, 0.02);
                    }
                    if (now % 5 == 0) {
                        String vSide = MatchManager.getCombatantTeam(victim.getUUID());
                        String vScore = victim.getTeam() != null ? victim.getTeam().getName() : "";
                        AABB box = victim.getBoundingBox().inflate(contagionRad);
                        double rSq = contagionRad * contagionRad;
                        List<UUID> nearbyNow = new ArrayList<>();

                        for (ServerPlayer ally : inf.level.getEntitiesOfClass(ServerPlayer.class, box)) {
                            if (ally == victim || !ally.isAlive() || ally.isSpectator()) continue;
                            if (INFECTIONS.containsKey(ally.getUUID())) continue;
                            if (ally.position().distanceToSqr(victim.position()) > rSq) continue;
                            if (!isAllied(victim.getUUID(), vSide, vScore, ally)) continue;

                            nearbyNow.add(ally.getUUID());
                            int exp = inf.contagionExposure.getOrDefault(ally.getUUID(), 0) + 5;
                            if (exp >= contagionTicksNeeded) {
                                inf.contagionExposure.remove(ally.getUUID());
                                if (pendingContagions == null) pendingContagions = new ArrayList<>();
                                pendingContagions.add(Map.entry(inf.level, ally));
                            } else {
                                inf.contagionExposure.put(ally.getUUID(), exp);
                            }
                        }
                        inf.contagionExposure.keySet().removeIf(uid -> !nearbyNow.contains(uid));
                    }
                }
                default -> {}
            }
        }

        if (pendingContagions != null) {
            for (Map.Entry<ServerLevel, LivingEntity> entry : pendingContagions) {
                byte spreadId = pickRandomDisease(entry.getKey().random, true);
                if (spreadId != DISEASE_NONE) {
                    applyInfection(entry.getKey(), entry.getValue(), spreadId, now, true);
                }
            }
        }

        if (now % 4 == 0) {
            hadActiveSync = true;
            for (ServerPlayer viewer : server.getPlayerList().getPlayers()) {
                syncSinglePlayer(server, viewer);
            }
        }
    }

    private static void triggerTrap(PlacedTrap trap, LivingEntity victim, long now) {
        byte diseaseId = pickRandomDisease(trap.level.random, false);
        if (diseaseId == DISEASE_NONE) return;

        trap.level.playSound(null, trap.trapPos, SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 0.90F, 1.65F);
        trap.level.playSound(null, trap.trapPos, SoundEvents.TRIPWIRE_CLICK_ON, SoundSource.BLOCKS, 0.75F, 1.35F);
        trap.level.sendParticles(TOXIN_DUST, trap.pos.x, trap.pos.y + 0.35, trap.pos.z, 18, 0.25, 0.30, 0.25, 0.06);

        applyInfection(trap.level, victim, diseaseId, now, false);

        ServerPlayer doc = trap.level.getServer().getPlayerList().getPlayer(trap.ownerUuid);
        if (doc != null) {
            String vName = victim instanceof ServerPlayer sp ? sp.getGameProfile().getName() : victim.getDisplayName().getString();
            Component dName = Component.translatable(getDiseaseNameKey(diseaseId));
            doc.playNotifySound(SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS, 0.80F, 1.30F);
            doc.displayClientMessage(Component.translatable("msg.breachable.bad_doctor.trap_triggered", vName, dName), true);
        }
    }

    private static ActiveInfection applyInfection(ServerLevel level, LivingEntity victim, byte diseaseId, long now, boolean viaContagion) {
        ActiveInfection prev = INFECTIONS.get(victim.getUUID());
        if (prev != null && prev.diseaseId == DISEASE_WEAKNESS && diseaseId != DISEASE_WEAKNESS) {
            victim.removeEffect(MobEffects.MOVEMENT_SLOWDOWN);
        }

        int maxSec = Math.max(0, Wave8Config.BAD_DOCTOR_DISEASE_MAX_SECONDS.get());
        long expires = maxSec > 0 ? (now + maxSec * 20L) : -1L;
        byte symptomVariant = level.random.nextBoolean() ? (byte) 0 : (byte) 1;

        ActiveInfection inf = new ActiveInfection(level, victim.getUUID(), diseaseId, symptomVariant, now, expires);
        if (diseaseId == DISEASE_COUGH) {
            inf.nextCoughTick = now + 18;
        } else if (diseaseId == DISEASE_SENSITIVITY) {
            float step = Wave8Config.BAD_DOCTOR_SENS_STEP.get().floatValue();
            inf.sensitivityMult = level.random.nextBoolean() ? (1.0F + step) : (1.0F - step);
            inf.nextSensShiftTick = now + Math.max(20, Wave8Config.BAD_DOCTOR_SENS_INTERVAL_TICKS.get());
        }
        INFECTIONS.put(victim.getUUID(), inf);

        if (victim instanceof ServerPlayer vsp) {
            Component symptomMsg = Component.translatable(getSymptomMessageKey(diseaseId, symptomVariant));
            vsp.playNotifySound(SoundEvents.NOTE_BLOCK_BASS.value(), SoundSource.PLAYERS, 0.85F, 0.65F);
            vsp.displayClientMessage(Component.literal("§e").append(symptomMsg), true);
            syncSinglePlayer(level.getServer(), vsp);
        }
        return inf;
    }

    /**
     * Admin / Singleplayer testing command handler for /breach disease <type> [targets] and /breach doctor <type> [targets].
     * Supports: cough, sensitivity, migraine, weakness, delirium, fever, random, cure.
     */
    public static int applyDiseaseFromCommand(CommandSourceStack source, Collection<ServerPlayer> targets, String rawArg) {
        if (!Wave8Config.BAD_DOCTOR_ENABLED.get()) {
            source.sendFailure(Component.translatable("cmd.breachable.doctor.disabled"));
            return 0;
        }
        String key = rawArg == null ? "" : rawArg.trim().toLowerCase(Locale.ROOT);
        ServerLevel level = source.getLevel();
        long now = level.getServer().getTickCount();

        if (key.equals("cure") || key.equals("clear") || key.equals("none") || key.equals("0")) {
            int cured = 0;
            for (ServerPlayer sp : targets) {
                if (cureEntity(level, sp, "msg.breachable.bad_doctor.cured_command")) {
                    cured++;
                } else {
                    syncSinglePlayer(level.getServer(), sp);
                }
            }
            int finalCured = cured;
            source.sendSuccess(() -> Component.translatable("cmd.breachable.doctor.cured", finalCured), true);
            return Math.max(1, cured);
        }

        boolean isRandom = key.equals("random");
        byte fixedId = isRandom ? DISEASE_NONE : parseDiseaseId(key);
        if (!isRandom && fixedId == DISEASE_NONE) {
            source.sendFailure(Component.translatable("cmd.breachable.doctor.unknown", rawArg));
            return 0;
        }

        int applied = 0;
        byte lastId = fixedId;
        byte lastVariant = 0;
        ServerPlayer singleTarget = targets.size() == 1 ? targets.iterator().next() : null;

        for (ServerPlayer sp : targets) {
            byte chosen = isRandom ? pickRandomDisease(level.random, false) : fixedId;
            if (chosen == DISEASE_NONE) continue;
            ActiveInfection inf = applyInfection(level, sp, chosen, now, false);
            lastId = chosen;
            lastVariant = inf.symptomVariant;
            applied++;
        }

        if (applied == 0) {
            source.sendFailure(Component.translatable("cmd.breachable.doctor.none_enabled"));
            return 0;
        }

        byte finalId = lastId;
        byte finalVar = lastVariant;
        int finalApplied = applied;
        if (singleTarget != null) {
            String targetName = singleTarget.getGameProfile().getName();
            source.sendSuccess(() -> Component.translatable(
                    "cmd.breachable.doctor.applied_single",
                    Component.translatable(getDiseaseNameKey(finalId)),
                    targetName,
                    Component.translatable(getSymptomMessageKey(finalId, finalVar))
            ), true);
        } else {
            source.sendSuccess(() -> Component.translatable(
                    "cmd.breachable.doctor.applied_multi",
                    isRandom ? Component.literal("Random") : Component.translatable(getDiseaseNameKey(finalId)),
                    finalApplied
            ), true);
        }
        return applied;
    }

    public static byte parseDiseaseId(String key) {
        return switch (key) {
            case "cough", "reizhusten", "1" -> DISEASE_COUGH;
            case "sensitivity", "sens", "sens_drift", "drift", "2" -> DISEASE_SENSITIVITY;
            case "migraine", "migraene", "3" -> DISEASE_MIGRAINE;
            case "weakness", "weak", "4" -> DISEASE_WEAKNESS;
            case "delirium", "wahn", "5" -> DISEASE_DELIRIUM;
            case "fever", "fever_aura", "fieber", "6" -> DISEASE_FEVER_AURA;
            default -> DISEASE_NONE;
        };
    }

    /** Returns the localization key for the 50/50 rolled atmospheric symptom UI message. */
    public static String getSymptomMessageKey(byte id, byte variant) {
        int v = (variant == 1) ? 1 : 0;
        return switch (id) {
            case DISEASE_COUGH -> v == 0 ? "symptom.breachable.cough.0" : "symptom.breachable.cough.1";
            case DISEASE_SENSITIVITY -> v == 0 ? "symptom.breachable.sensitivity.0" : "symptom.breachable.sensitivity.1";
            case DISEASE_MIGRAINE -> v == 0 ? "symptom.breachable.migraine.0" : "symptom.breachable.migraine.1";
            case DISEASE_WEAKNESS -> v == 0 ? "symptom.breachable.weakness.0" : "symptom.breachable.weakness.1";
            case DISEASE_DELIRIUM -> v == 0 ? "symptom.breachable.delirium.0" : "symptom.breachable.delirium.1";
            case DISEASE_FEVER_AURA -> v == 0 ? "symptom.breachable.fever.0" : "symptom.breachable.fever.1";
            default -> "disease.breachable.none";
        };
    }

    private static byte pickRandomDisease(RandomSource rng, boolean avoidFever) {
        List<Byte> pool = new ArrayList<>(6);
        if (Wave8Config.BAD_DOCTOR_ENABLE_COUGH.get()) pool.add(DISEASE_COUGH);
        if (Wave8Config.BAD_DOCTOR_ENABLE_SENSITIVITY.get()) pool.add(DISEASE_SENSITIVITY);
        if (Wave8Config.BAD_DOCTOR_ENABLE_MIGRAINE.get()) pool.add(DISEASE_MIGRAINE);
        if (Wave8Config.BAD_DOCTOR_ENABLE_WEAKNESS.get()) pool.add(DISEASE_WEAKNESS);
        if (Wave8Config.BAD_DOCTOR_ENABLE_DELIRIUM.get()) pool.add(DISEASE_DELIRIUM);
        if (Wave8Config.BAD_DOCTOR_ENABLE_FEVER_AURA.get() && !avoidFever) pool.add(DISEASE_FEVER_AURA);
        if (pool.isEmpty() && Wave8Config.BAD_DOCTOR_ENABLE_FEVER_AURA.get()) pool.add(DISEASE_FEVER_AURA);
        if (pool.isEmpty()) return DISEASE_NONE;
        return pool.get(rng.nextInt(pool.size()));
    }

    public static String getDiseaseNameKey(byte id) {
        return switch (id) {
            case DISEASE_COUGH -> "disease.breachable.cough";
            case DISEASE_SENSITIVITY -> "disease.breachable.sensitivity";
            case DISEASE_MIGRAINE -> "disease.breachable.migraine";
            case DISEASE_WEAKNESS -> "disease.breachable.weakness";
            case DISEASE_DELIRIUM -> "disease.breachable.delirium";
            case DISEASE_FEVER_AURA -> "disease.breachable.fever_aura";
            default -> "disease.breachable.none";
        };
    }

    private static void syncSinglePlayer(MinecraftServer server, ServerPlayer viewer) {
        long now = server.getTickCount();
        ActiveInfection mine = INFECTIONS.get(viewer.getUUID());
        byte did = mine != null ? mine.diseaseId : DISEASE_NONE;
        byte symVar = mine != null ? mine.symptomVariant : (byte) 0;
        float sens = mine != null ? mine.sensitivityMult : 1.0F;
        int rem = (mine != null && mine.expiresAtTick > 0) ? (int) Math.max(0, mine.expiresAtTick - now) : 0;

        double revealDist = Math.max(0.5, Wave8Config.BAD_DOCTOR_TRAP_REVEAL_DIST.get());
        boolean onDrone = viewer.getCamera() != null && viewer.getCamera() != viewer;
        Vec3 camPos = onDrone ? viewer.getCamera().position() : viewer.getEyePosition();

        List<BadDoctorSyncPayload.TrapView> views = new ArrayList<>();
        for (PlacedTrap t : TRAPS) {
            if (t.level != viewer.serverLevel()) continue;
            boolean friendly = isAllied(t.ownerUuid, t.ownerTeam, t.ownerScoreTeam, viewer);
            boolean armed = now >= t.armedAtTick;

            if (friendly || viewer.isSpectator()) {
                views.add(new BadDoctorSyncPayload.TrapView(t.pos.x, t.pos.y, t.pos.z, true, armed, 1.0F));
            } else if (!armed) {
                views.add(new BadDoctorSyncPayload.TrapView(t.pos.x, t.pos.y, t.pos.z, false, false, 0.72F));
            } else {
                double dist = camPos.distanceTo(t.pos);
                double effReveal = onDrone ? Math.max(revealDist * 2.2, 6.0) : revealDist;
                if (dist <= effReveal) {
                    float alpha = Mth.clamp((float) (1.0 - dist / effReveal) * (onDrone ? 0.45F : 0.26F), 0.06F, 0.45F);
                    views.add(new BadDoctorSyncPayload.TrapView(t.pos.x, t.pos.y, t.pos.z, false, true, alpha));
                }
            }
        }

        PacketDistributor.sendToPlayer(viewer, new BadDoctorSyncPayload(did, symVar, sens, rem, views));
    }

    private static boolean isAllied(UUID ownerUuid, String ownerSide, String ownerScoreTeam, Entity candidate) {
        if (ownerUuid.equals(candidate.getUUID())) return true;
        if ("ATK".equals(ownerSide) || "DEF".equals(ownerSide)) {
            return ownerSide.equals(MatchManager.getCombatantTeam(candidate.getUUID()));
        }
        if (!ownerScoreTeam.isEmpty() && candidate.getTeam() != null) {
            return ownerScoreTeam.equals(candidate.getTeam().getName());
        }
        return false;
    }

    private static String resolveTeam(ServerPlayer player) {
        String side = MatchManager.getPlayerTeam(player.getUUID());
        if ("ATK".equals(side) || "DEF".equals(side)) return side;
        return "";
    }

    public static void onCombatantEliminated(ServerLevel level, UUID id) {
        if (INFECTIONS.remove(id) != null) {
            ServerPlayer sp = level.getServer().getPlayerList().getPlayer(id);
            if (sp != null) {
                syncSinglePlayer(level.getServer(), sp);
            }
        }
    }

    public static void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        INFECTIONS.remove(event.getEntity().getUUID());
    }

    public static void clearAll(@Nullable ServerLevel level) {
        TRAPS.clear();
        INFECTIONS.clear();
        hadActiveSync = false;
        if (level != null) {
            for (ServerPlayer sp : level.getServer().getPlayerList().getPlayers()) {
                PacketDistributor.sendToPlayer(sp, BadDoctorSyncPayload.empty());
            }
        }
    }
}
