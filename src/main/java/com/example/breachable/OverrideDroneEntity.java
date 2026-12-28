package com.example.breachable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

import java.util.UUID;

/**
 * Tactical remote Override Drone:
 * Extends ReconDroneEntity for full driving, jumping, camera cycling, and Signal Jammer / Shock Battery counterplay.
 * Left-Click fires an emerald override beam that converts enemy electronic gadgets to the pilot's team
 * (cameras, doorway laser traps, laser gates, tether connectors, siphon towers, capture bots, sanity stations, drones)
 * or overloads/destroys non-convertible electronics (shock batteries, signal jammers, holographic decoys).
 */
public class OverrideDroneEntity extends ReconDroneEntity {
    private static final EntityDataAccessor<Integer> DATA_CHARGES =
            SynchedEntityData.defineId(OverrideDroneEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> DATA_MAX_CHARGES =
            SynchedEntityData.defineId(OverrideDroneEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> DATA_HACK_CD =
            SynchedEntityData.defineId(OverrideDroneEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> DATA_BEAM_TICKS =
            SynchedEntityData.defineId(OverrideDroneEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Float> DATA_BEAM_X =
            SynchedEntityData.defineId(OverrideDroneEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> DATA_BEAM_Y =
            SynchedEntityData.defineId(OverrideDroneEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> DATA_BEAM_Z =
            SynchedEntityData.defineId(OverrideDroneEntity.class, EntityDataSerializers.FLOAT);

    private static final DustParticleOptions OVERRIDE_BEAM =
            new DustParticleOptions(new Vector3f(0.15f, 0.96f, 0.72f), 0.55f);

    private int chargesRemaining = 3;
    private int maxCharges = 3;
    private int hackCooldownTicks = 0;

    public OverrideDroneEntity(EntityType<? extends OverrideDroneEntity> type, Level level) {
        super(type, level);
    }

    public static AttributeSupplier.Builder createAttributes() {
        return ReconDroneEntity.createAttributes()
                .add(Attributes.MAX_HEALTH, 4.0);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(DATA_CHARGES, 3);
        builder.define(DATA_MAX_CHARGES, 3);
        builder.define(DATA_HACK_CD, 0);
        builder.define(DATA_BEAM_TICKS, 0);
        builder.define(DATA_BEAM_X, 0.0F);
        builder.define(DATA_BEAM_Y, 0.0F);
        builder.define(DATA_BEAM_Z, 0.0F);
    }

    public int getChargesRemaining() { return this.entityData.get(DATA_CHARGES); }
    public int getMaxCharges() { return Math.max(1, this.entityData.get(DATA_MAX_CHARGES)); }
    public int getHackCooldown() { return this.entityData.get(DATA_HACK_CD); }
    public int getBeamTicks() { return this.entityData.get(DATA_BEAM_TICKS); }
    public Vec3 getBeamTarget() {
        return new Vec3(this.entityData.get(DATA_BEAM_X), this.entityData.get(DATA_BEAM_Y), this.entityData.get(DATA_BEAM_Z));
    }

    @Override
    public void configureOwner(Player owner) {
        super.configureOwner(owner);
        double maxHp = Wave8Config.OVERRIDE_DRONE_HEALTH.get();
        var attr = this.getAttribute(Attributes.MAX_HEALTH);
        if (attr != null) attr.setBaseValue(maxHp);
        this.setHealth((float) maxHp);

        this.maxCharges = Math.max(1, Wave8Config.OVERRIDE_DRONE_CHARGES.get());
        this.chargesRemaining = this.maxCharges;
        this.hackCooldownTicks = 0;
        this.entityData.set(DATA_MAX_CHARGES, this.maxCharges);
        this.entityData.set(DATA_CHARGES, this.chargesRemaining);
        this.entityData.set(DATA_HACK_CD, 0);
    }

    /** Repurposes the right HUD bar to show override pulse readiness (0 while recharging or depleted). */
    @Override
    public float getScanReadyFraction() {
        if (getChargesRemaining() <= 0) return 0.0f;
        int maxCd = Math.max(1, Wave8Config.OVERRIDE_DRONE_COOLDOWN_TICKS.get());
        return 1.0f - Mth.clamp(getHackCooldown() / (float) maxCd, 0.0f, 1.0f);
    }

    @Override
    protected void tickDroneLogic() {
        super.tickDroneLogic();
        if (this.level().isClientSide()) return;

        if (hackCooldownTicks > 0) {
            hackCooldownTicks--;
            this.entityData.set(DATA_HACK_CD, hackCooldownTicks);
        }
        int beam = this.entityData.get(DATA_BEAM_TICKS);
        if (beam > 0) {
            this.entityData.set(DATA_BEAM_TICKS, beam - 1);
        }
    }

    /** Left-Click while piloting fires an override pulse at the aimed enemy electronic gadget! */
    @Override
    public void triggerScan(ServerPlayer pilot) {
        if (!(this.level() instanceof ServerLevel level)) return;
        if (!Wave8Config.OVERRIDE_DRONE_ENABLED.get()) return;

        if (isJammed()) {
            pilot.displayClientMessage(Component.translatable("msg.breachable.override_jammed"), true);
            pilot.playNotifySound(SoundEvents.NOTE_BLOCK_BASS.value(), SoundSource.PLAYERS, 0.7f, 0.55f);
            return;
        }
        if (chargesRemaining <= 0) {
            pilot.displayClientMessage(Component.translatable("msg.breachable.override_no_charges"), true);
            pilot.playNotifySound(SoundEvents.NOTE_BLOCK_BASS.value(), SoundSource.PLAYERS, 0.6f, 0.65f);
            return;
        }
        if (hackCooldownTicks > 0) {
            return;
        }

        double range = Wave8Config.OVERRIDE_DRONE_RANGE.get();
        Vec3 eye = this.getEyePosition();
        Vec3 look = this.getLookAngle().normalize();
        String pilotTeam = PestManager.resolvePlayerTeamTag(pilot);
        UUID pilotId = pilot.getUUID();

        HackCandidate best = findAimedElectronicTarget(level, pilotId, pilotTeam, eye, look, range);
        if (best == null) {
            pilot.displayClientMessage(Component.translatable("msg.breachable.override_no_target"), true);
            pilot.playNotifySound(SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.PLAYERS, 0.55f, 0.8f);
            return;
        }

        boolean success = best.executor.run();
        if (!success) {
            pilot.displayClientMessage(Component.translatable("msg.breachable.override_no_target"), true);
            return;
        }

        chargesRemaining = Math.max(0, chargesRemaining - 1);
        hackCooldownTicks = Math.max(5, Wave8Config.OVERRIDE_DRONE_COOLDOWN_TICKS.get());
        this.entityData.set(DATA_CHARGES, chargesRemaining);
        this.entityData.set(DATA_HACK_CD, hackCooldownTicks);
        this.entityData.set(DATA_BEAM_X, (float) best.targetPos.x);
        this.entityData.set(DATA_BEAM_Y, (float) best.targetPos.y);
        this.entityData.set(DATA_BEAM_Z, (float) best.targetPos.z);
        this.entityData.set(DATA_BEAM_TICKS, 12);

        spawnOverrideBeam(level, eye, best.targetPos);
        level.playSound(null, BlockPos.containing(best.targetPos), SoundEvents.BEACON_ACTIVATE, SoundSource.BLOCKS, 0.85f, 1.85f);
        level.playSound(null, this.blockPosition(), SoundEvents.NOTE_BLOCK_CHIME.value(), SoundSource.PLAYERS, 0.85f, 1.7f);

        String feedbackKey = best.destroyed ? "msg.breachable.override_destroyed" : "msg.breachable.override_converted";
        pilot.displayClientMessage(Component.translatable(feedbackKey, Component.translatable(best.labelKey), chargesRemaining), true);
        pilot.playNotifySound(SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS, 0.85f, 1.65f);

        if (Wave8Config.OVERRIDE_DRONE_NOTIFY_VICTIM.get() && best.previousOwner != null && !best.previousOwner.equals(pilotId)) {
            ServerPlayer prevOwner = level.getServer().getPlayerList().getPlayer(best.previousOwner);
            if (prevOwner != null) {
                prevOwner.displayClientMessage(
                        Component.translatable(best.destroyed ? "msg.breachable.override_victim_destroyed" : "msg.breachable.override_victim_hacked",
                                Component.translatable(best.labelKey)),
                        true
                );
                prevOwner.playNotifySound(SoundEvents.NOTE_BLOCK_BASS.value(), SoundSource.PLAYERS, 0.7f, 0.6f);
            }
        }
    }

    @FunctionalInterface
    private interface HackAction {
        boolean run();
    }

    private record HackCandidate(
            double score,
            Vec3 targetPos,
            String labelKey,
            boolean destroyed,
            @Nullable UUID previousOwner,
            HackAction executor
    ) {}

    @Nullable
    private HackCandidate findAimedElectronicTarget(
            ServerLevel level,
            UUID pilotId,
            String pilotTeam,
            Vec3 eye,
            Vec3 look,
            double range
    ) {
        double rangeSq = range * range;
        double minDot = 0.92;
        HackCandidate best = null;

        // 1. Entity-based electronic gadgets
        AABB searchBox = new AABB(eye, eye).inflate(range + 1.0);
        for (Entity ent : level.getEntities(this, searchBox, Entity::isAlive)) {
            if (ent == this) continue;
            Vec3 center = ent.getBoundingBox().getCenter();
            double dSq = eye.distanceToSqr(center);
            if (dSq > rangeSq || dSq < 0.04) continue;
            double dist = Math.sqrt(dSq);
            double dot = center.subtract(eye).scale(1.0 / dist).dot(look);
            if (dot < minDot) continue;
            if (!hasClearLine(level, eye, center, null)) continue;

            double score = (1.0 - dot) * 30.0 + dist * 0.08;
            if (best != null && score >= best.score) continue;

            if (ent instanceof StickyCamEntity cam) {
                if (isFriendlyToPilot(pilotId, pilotTeam, cam.getOwnerUuid(), cam.getTeamName())) continue;
                UUID prevOwner = cam.getOwnerUuid();
                String key = cam.isDefaultCam() ? "gadget.breachable.default_cam" : "gadget.breachable.sticky_cam";
                best = new HackCandidate(score, center, key, false, prevOwner, () -> {
                    DroneManager.disconnectAllPilotsOfDrone(level, cam, Component.translatable("msg.breachable.drone_hacked_victim"));
                    cam.hijackToNewOwner(pilotId, pilotTeam);
                    return true;
                });
            } else if (ent instanceof HoloDecoyEntity decoy) {
                if (isFriendlyToPilot(pilotId, pilotTeam, decoy.getOwnerUuid(), decoy.getTeamName())) continue;
                UUID prevOwner = decoy.getOwnerUuid();
                best = new HackCandidate(score, center, "gadget.breachable.holo_decoy", true, prevOwner, () -> {
                    decoy.shatterByEnemy(level);
                    return true;
                });
            } else if (ent instanceof ReconDroneEntity drone && !(ent instanceof TwinShellEntity)) {
                if (isFriendlyToPilot(pilotId, pilotTeam, drone.getOwnerUuid(), drone.getTeamName())) continue;
                if (drone instanceof DemolitionDroneEntity demo && demo.isArmed()) continue;
                UUID prevOwner = drone.getOwnerUuid();
                best = new HackCandidate(score, center, "gadget.breachable.recon_drone", false, prevOwner, () -> {
                    DroneManager.disconnectAllPilotsOfDrone(level, drone, Component.translatable("msg.breachable.drone_hacked_victim"));
                    drone.hijackToNewOwner(pilotId, pilotTeam);
                    if (drone instanceof DemolitionDroneEntity demo) demo.onHijackedRefillDrive();
                    return true;
                });
            } else if (ent instanceof PestBotEntity pest) {
                if (isFriendlyToPilot(pilotId, pilotTeam, pest.getOwnerUuid(), pest.getTeamName())) continue;
                UUID prevOwner = pest.getOwnerUuid();
                best = new HackCandidate(score, center, "gadget.breachable.pest_bot", false, prevOwner, () -> {
                    pest.initOwner(pilotId, pilotTeam);
                    return true;
                });
            } else if (ent instanceof DenariConnectorEntity conn && conn.isStuck()) {
                if (isFriendlyToPilot(pilotId, pilotTeam, conn.getOwnerUuid(), conn.getTeamName())) continue;
                UUID prevOwner = conn.getOwnerUuid();
                best = new HackCandidate(score, center, "gadget.breachable.laser_connector", false, prevOwner, () -> {
                    conn.initOwner(pilotId, pilotTeam);
                    return true;
                });
            } else if (ent instanceof SiphonDisruptorEntity siphon) {
                if (isFriendlyToPilot(pilotId, pilotTeam, siphon.getOwnerUuid(), siphon.getTeamName())) continue;
                UUID prevOwner = siphon.getOwnerUuid();
                best = new HackCandidate(score, center, "gadget.breachable.siphon_tower", false, prevOwner, () -> {
                    siphon.initOwner(pilotId, pilotTeam);
                    return true;
                });
            } else if (ent instanceof ElectroClawEntity claw && claw.isStuck()) {
                if (isFriendlyToPilot(pilotId, pilotTeam, claw.getOwnerUuid(), claw.getTeamName())) continue;
                UUID prevOwner = claw.getOwnerUuid();
                best = new HackCandidate(score, center, "gadget.breachable.electro_claw", true, prevOwner, () -> {
                    claw.destroyClaw(level, false);
                    return true;
                });
            }
        }

        // 2. Entry Laser Traps
        EntryTrapData trapData = EntryTrapData.get(level);
        for (EntryTrapData.TrapEntry trap : trapData.getAllTraps()) {
            if (trap.isTriggered()) continue;
            if (isFriendlyToPilot(pilotId, pilotTeam, trap.ownerUuid(), trap.teamName())) continue;
            Vec3 center = Vec3.atCenterOf(trap.pos());
            double dSq = eye.distanceToSqr(center);
            if (dSq > rangeSq || dSq < 0.04) continue;
            double dist = Math.sqrt(dSq);
            double dot = center.subtract(eye).scale(1.0 / dist).dot(look);
            if (dot < minDot) continue;
            if (!hasClearLine(level, eye, center, trap.pos())) continue;
            double score = (1.0 - dot) * 30.0 + dist * 0.08;
            if (best == null || score < best.score) {
                UUID prevOwner = trap.ownerUuid();
                best = new HackCandidate(score, center, "gadget.breachable.entry_trap", false, prevOwner, () -> {
                    trap.setOwnerAndTeam(pilotId, pilotTeam);
                    trapData.markDirty();
                    return true;
                });
            }
        }

        // 3. Laser Barrier Gates
        SuryaGateData gateData = SuryaGateData.get(level);
        for (SuryaGateData.GateEntry gate : gateData.getAll()) {
            if (isFriendlyToPilot(pilotId, pilotTeam, gate.ownerUuid, gate.teamName)) continue;
            BlockPos projPos = gate.projectorPos();
            Vec3 center = Vec3.atCenterOf(projPos);
            double dSq = eye.distanceToSqr(center);
            if (dSq > rangeSq || dSq < 0.04) continue;
            double dist = Math.sqrt(dSq);
            double dot = center.subtract(eye).scale(1.0 / dist).dot(look);
            if (dot < minDot) continue;
            if (!hasClearLine(level, eye, center, projPos)) continue;
            double score = (1.0 - dot) * 30.0 + dist * 0.08;
            if (best == null || score < best.score) {
                UUID prevOwner = gate.ownerUuid;
                best = new HackCandidate(score, center, "gadget.breachable.laser_gate", false, prevOwner, () -> {
                    gate.setOwnerAndTeam(pilotId, pilotTeam);
                    gate.disabledUntilTick = 0L;
                    gateData.markDirty();
                    GadgetLaserSyncPayload.broadcastLevel(level);
                    return true;
                });
            }
        }

        // 4. Sanity Stations
        SanityStationData stationData = SanityStationData.get(level);
        for (SanityStationData.StationEntry st : stationData.getAll()) {
            if (isFriendlyToPilot(pilotId, pilotTeam, st.ownerUuid, st.teamName)) continue;
            Vec3 center = Vec3.atCenterOf(st.pos);
            double dSq = eye.distanceToSqr(center);
            if (dSq > rangeSq || dSq < 0.04) continue;
            double dist = Math.sqrt(dSq);
            double dot = center.subtract(eye).scale(1.0 / dist).dot(look);
            if (dot < minDot) continue;
            if (!hasClearLine(level, eye, center, st.pos)) continue;
            double score = (1.0 - dot) * 30.0 + dist * 0.08;
            if (best == null || score < best.score) {
                UUID prevOwner = st.ownerUuid;
                best = new HackCandidate(score, center, "gadget.breachable.sanity_station", false, prevOwner, () -> {
                    st.setOwnerAndTeam(pilotId, pilotTeam);
                    stationData.markDirty();
                    return true;
                });
            }
        }

        // 5. Shock Batteries (overloaded & destroyed)
        for (BlockPos bPos : BanditData.get(level).getAllBatteries()) {
            Vec3 center = Vec3.atCenterOf(bPos);
            double dSq = eye.distanceToSqr(center);
            if (dSq > rangeSq || dSq < 0.04) continue;
            double dist = Math.sqrt(dSq);
            double dot = center.subtract(eye).scale(1.0 / dist).dot(look);
            if (dot < minDot) continue;
            if (!hasClearLine(level, eye, center, bPos)) continue;
            double score = (1.0 - dot) * 30.0 + dist * 0.08;
            if (best == null || score < best.score) {
                best = new HackCandidate(score, center, "gadget.breachable.shock_battery", true, null, () -> {
                    BanditManager.destroyBattery(level, bPos, false);
                    return true;
                });
            }
        }

        // 6. Signal Jammers (overloaded & destroyed when targeted from outside jammer radius)
        for (BlockPos jPos : MuteData.get(level).getAllJammers()) {
            Vec3 center = Vec3.atCenterOf(jPos);
            double dSq = eye.distanceToSqr(center);
            if (dSq > rangeSq || dSq < 0.04) continue;
            double dist = Math.sqrt(dSq);
            double dot = center.subtract(eye).scale(1.0 / dist).dot(look);
            if (dot < minDot) continue;
            if (!hasClearLine(level, eye, center, jPos)) continue;
            double score = (1.0 - dot) * 30.0 + dist * 0.08;
            if (best == null || score < best.score) {
                best = new HackCandidate(score, center, "gadget.breachable.signal_jammer", true, null, () -> {
                    MuteManager.destroyJammer(level, jPos, false);
                    return true;
                });
            }
        }

        return best;
    }

    private boolean hasClearLine(ServerLevel level, Vec3 from, Vec3 to, @Nullable BlockPos allowedHitPos) {
        BlockHitResult clip = level.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, this));
        if (clip.getType() == HitResult.Type.MISS) return true;
        if (allowedHitPos != null && clip.getBlockPos().equals(allowedHitPos)) return true;
        return clip.getLocation().distanceToSqr(from) + 0.35 >= from.distanceToSqr(to);
    }

    private static boolean isFriendlyToPilot(UUID pilotId, String pilotTeam, @Nullable UUID gadgetOwner, @Nullable String gadgetTeam) {
        if (gadgetOwner != null && gadgetOwner.equals(pilotId)) return true;
        if (pilotTeam != null && !pilotTeam.isEmpty() && gadgetTeam != null && !gadgetTeam.isEmpty()) {
            return pilotTeam.equalsIgnoreCase(gadgetTeam);
        }
        return false;
    }

    private static void spawnOverrideBeam(ServerLevel level, Vec3 from, Vec3 to) {
        int steps = Math.max(8, Math.min(28, (int) Math.ceil(from.distanceTo(to) * 3.0)));
        for (int i = 0; i <= steps; i++) {
            double t = i / (double) steps;
            double x = from.x + (to.x - from.x) * t;
            double y = from.y + (to.y - from.y) * t;
            double z = from.z + (to.z - from.z) * t;
            level.sendParticles(OVERRIDE_BEAM, x, y, z, 1, 0.02, 0.02, 0.02, 0.0);
        }
        level.sendParticles(ParticleTypes.ELECTRIC_SPARK, to.x, to.y, to.z, 20, 0.22, 0.20, 0.22, 0.22);
    }

    @Override
    protected InteractionResult mobInteract(Player player, InteractionHand hand) {
        if (hand != InteractionHand.MAIN_HAND) return InteractionResult.PASS;
        if (!player.isShiftKeyDown()) return InteractionResult.PASS;
        if (!(this.level() instanceof ServerLevel serverLevel)) return InteractionResult.SUCCESS;

        if (!canPlayerPilot(player) || isHacked()) {
            return InteractionResult.PASS;
        }

        DroneManager.onDroneRemoved(serverLevel, this, false);
        this.discard();

        if (Wave8Config.OVERRIDE_DRONE_RETURN_ON_PICKUP.get() && !player.getAbilities().instabuild) {
            ItemStack returned = new ItemStack(Breachable.OVERRIDE_DRONE_ITEM.get());
            if (!player.getInventory().add(returned)) {
                player.drop(returned, false);
            }
        }
        serverLevel.playSound(null, this.blockPosition(), SoundEvents.ITEM_PICKUP, SoundSource.PLAYERS, 0.8f, 1.25f);
        return InteractionResult.CONSUME;
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putInt("OverrideCharges", chargesRemaining);
        tag.putInt("OverrideMaxCharges", maxCharges);
        tag.putInt("OverrideCd", hackCooldownTicks);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        chargesRemaining = tag.contains("OverrideCharges") ? tag.getInt("OverrideCharges") : 3;
        maxCharges = Math.max(1, tag.contains("OverrideMaxCharges") ? tag.getInt("OverrideMaxCharges") : 3);
        hackCooldownTicks = Math.max(0, tag.getInt("OverrideCd"));
        this.entityData.set(DATA_CHARGES, chargesRemaining);
        this.entityData.set(DATA_MAX_CHARGES, maxCharges);
        this.entityData.set(DATA_HACK_CD, hackCooldownTicks);
    }
}
