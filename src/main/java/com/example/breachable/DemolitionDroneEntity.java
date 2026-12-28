package com.example.breachable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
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
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

import java.util.HashSet;
import java.util.Set;

/**
 * Remote-controlled demolition drone (Flores-style).
 * Drives on a configurable timer; left-click (or timeout) anchors it bulletproof with a 3s fuse,
 * clearing soft walls, barricades, shields, wire, and defender gadgets. Countered by bullets pre-arm, Bandit, and Mute.
 */
public class DemolitionDroneEntity extends ReconDroneEntity {
    private static final EntityDataAccessor<Boolean> DATA_ARMED =
            SynchedEntityData.defineId(DemolitionDroneEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Integer> DATA_FUSE =
            SynchedEntityData.defineId(DemolitionDroneEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> DATA_DRIVE_LEFT =
            SynchedEntityData.defineId(DemolitionDroneEntity.class, EntityDataSerializers.INT);

    private static final DustParticleOptions ARM_RING =
            new DustParticleOptions(new Vector3f(1.0f, 0.22f, 0.08f), 1.35f);

    private int driveTicksRemaining = 200;
    private int maxDriveTicks = 200;
    private int fuseTicksRemaining = 60;

    public DemolitionDroneEntity(EntityType<? extends DemolitionDroneEntity> type, Level level) {
        super(type, level);
    }

    public static AttributeSupplier.Builder createAttributes() {
        return ReconDroneEntity.createAttributes()
                .add(Attributes.MAX_HEALTH, 4.0)
                .add(Attributes.STEP_HEIGHT, 0.70);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(DATA_ARMED, false);
        builder.define(DATA_FUSE, 60);
        builder.define(DATA_DRIVE_LEFT, 200);
    }

    public boolean isArmed() { return this.entityData.get(DATA_ARMED); }
    public int getFuseRemaining() { return this.entityData.get(DATA_FUSE); }
    public int getDriveRemaining() { return this.entityData.get(DATA_DRIVE_LEFT); }

    @Override
    public void configureOwner(Player owner) {
        super.configureOwner(owner);
        double maxHp = BreachConfig.DEMO_DRONE_HEALTH.get();
        var attr = this.getAttribute(Attributes.MAX_HEALTH);
        if (attr != null) attr.setBaseValue(maxHp);
        this.setHealth((float) maxHp);

        this.maxDriveTicks = Math.max(40, BreachConfig.DEMO_DRONE_DRIVE_TICKS.get());
        this.driveTicksRemaining = this.maxDriveTicks;
        this.fuseTicksRemaining = Math.max(20, BreachConfig.DEMO_DRONE_FUSE_TICKS.get());
        this.entityData.set(DATA_DRIVE_LEFT, driveTicksRemaining);
        this.entityData.set(DATA_FUSE, fuseTicksRemaining);
    }

    /** Repurposes the right HUD bar to show remaining drive time before auto-anchoring. */
    @Override
    public float getScanReadyFraction() {
        int max = Math.max(1, maxDriveTicks);
        return Mth.clamp(getDriveRemaining() / (float) max, 0.0f, 1.0f);
    }

    public void onHijackedRefillDrive() {
        this.maxDriveTicks = Math.max(40, BreachConfig.DEMO_DRONE_DRIVE_TICKS.get());
        this.driveTicksRemaining = this.maxDriveTicks;
        this.entityData.set(DATA_DRIVE_LEFT, this.driveTicksRemaining);
    }

    @Override
    public boolean canPlayerPilot(Player player) {
        if (isArmed()) return false;
        if (player.getAbilities().instabuild) return true;
        if (ownerUuid != null && ownerUuid.equals(player.getUUID())) return true;
        if (isHacked() && !teamName.isEmpty()) {
            String mt = MatchManager.getPlayerTeam(player.getUUID());
            if (teamName.equals(mt)) return true;
            if (player.getTeam() != null && teamName.equals(player.getTeam().getName())) return true;
        }
        return false;
    }

    /** Left-click while driving anchors the drone and starts the 3-second fuse. */
    @Override
    public void triggerScan(ServerPlayer pilot) {
        if (!(this.level() instanceof ServerLevel serverLevel)) return;
        if (isArmed()) return;
        if (isJammed()) {
            pilot.displayClientMessage(Component.translatable("msg.breachable.demo_drone_jammed"), true);
            pilot.playNotifySound(SoundEvents.NOTE_BLOCK_BASS.value(), SoundSource.PLAYERS, 0.7f, 0.55f);
            return;
        }
        armAndAnchor(serverLevel, pilot);
    }

    public void armAndAnchor(ServerLevel level, @Nullable ServerPlayer pilot) {
        if (isArmed()) return;
        this.fuseTicksRemaining = Math.max(20, BreachConfig.DEMO_DRONE_FUSE_TICKS.get());
        this.entityData.set(DATA_ARMED, true);
        this.entityData.set(DATA_FUSE, fuseTicksRemaining);
        this.setDeltaMovement(Vec3.ZERO);

        // Drop the pilot out of camera immediately so they can push with their gun
        DroneManager.onDroneRemoved(level, this, false);

        if (pilot != null) {
            pilot.displayClientMessage(
                    Component.translatable("msg.breachable.demo_drone_armed", String.format("%.1f", fuseTicksRemaining / 20.0f)),
                    true
            );
            pilot.playNotifySound(SoundEvents.TNT_PRIMED, SoundSource.PLAYERS, 0.85f, 1.35f);
        }

        level.playSound(null, this.blockPosition(), SoundEvents.ANVIL_PLACE, SoundSource.BLOCKS, 0.9f, 1.55f);
        level.playSound(null, this.blockPosition(), SoundEvents.TNT_PRIMED, SoundSource.BLOCKS, 1.2f, 1.2f);
        level.sendParticles(ParticleTypes.FLAME, getX(), getY() + 0.25, getZ(), 14, 0.2, 0.15, 0.2, 0.08);
    }

    @Override
    protected void tickDroneLogic() {
        if (this.level().isClientSide()) {
            wheelSpinO = wheelSpin;
            if (!isArmed()) {
                double horizSpeed = this.getDeltaMovement().horizontalDistance();
                if (horizSpeed > 0.005) {
                    wheelSpin += (float) (horizSpeed * 4.2);
                }
            }
            return;
        }

        ServerLevel serverLevel = (ServerLevel) this.level();
        tickJumpCooldown();

        // Anchored state: bulletproof countdown, rising siren, then detonate
        if (isArmed()) {
            this.setDeltaMovement(0.0, this.onGround() ? 0.0 : this.getDeltaMovement().y, 0.0);
            fuseTicksRemaining--;
            this.entityData.set(DATA_FUSE, fuseTicksRemaining);

            int beepMod = fuseTicksRemaining <= 20 ? 3 : (fuseTicksRemaining <= 40 ? 5 : 8);
            if (fuseTicksRemaining % beepMod == 0) {
                float pitch = 1.2f + (1.0f - fuseTicksRemaining / (float) Math.max(1, BreachConfig.DEMO_DRONE_FUSE_TICKS.get())) * 0.9f;
                serverLevel.playSound(null, this.blockPosition(), SoundEvents.NOTE_BLOCK_BIT.value(), SoundSource.BLOCKS, 1.35f, pitch);
                serverLevel.sendParticles(ARM_RING, getX(), getY() + 0.28, getZ(), 6, 0.25, 0.12, 0.25, 0.0);
                serverLevel.sendParticles(ParticleTypes.FLAME, getX(), getY() + 0.25, getZ(), 4, 0.16, 0.12, 0.16, 0.04);
            }

            if (fuseTicksRemaining <= 0) {
                detonate(serverLevel);
            }
            return;
        }

        // Check Mute jammer interference
        boolean jammedNow = MuteManager.isBlockJammed(serverLevel, this.blockPosition());
        if (jammedNow != isJammed()) {
            setJammed(jammedNow);
        }
        if (jammedNow && this.tickCount % 6 == 0) {
            serverLevel.sendParticles(ParticleTypes.ELECTRIC_SPARK, getX(), getY() + 0.2, getZ(), 4, 0.16, 0.12, 0.16, 0.07);
        }

        // Electrified surfaces destroy an unarmed demo drone on contact
        if (BreachConfig.DRONE_DESTROY_ON_BANDIT.get() && this.tickCount % 4 == 0) {
            BlockPos pos = this.blockPosition();
            if (BanditManager.isBlockElectrified(serverLevel, pos)
                    || BanditManager.isBlockElectrified(serverLevel, pos.below())) {
                serverLevel.sendParticles(ParticleTypes.ELECTRIC_SPARK, getX(), getY() + 0.2, getZ(), 24, 0.22, 0.15, 0.22, 0.28);
                serverLevel.playSound(null, pos, SoundEvents.FIREWORK_ROCKET_TWINKLE, SoundSource.BLOCKS, 0.85f, 1.6f);
                this.hurt(serverLevel.damageSources().lightningBolt(), 100.0f);
                return;
            }
        }

        // Tick drive timer; auto-anchor when expired unless jammed (or parked after being hacked by a Pest)
        boolean pausedParkedHack = isHacked() && !isCameraActive();
        if (!jammedNow && !pausedParkedHack) {
            driveTicksRemaining--;
            this.entityData.set(DATA_DRIVE_LEFT, driveTicksRemaining);
            if (driveTicksRemaining <= 0) {
                ServerPlayer owner = ownerUuid != null ? serverLevel.getServer().getPlayerList().getPlayer(ownerUuid) : null;
                armAndAnchor(serverLevel, owner);
                return;
            }
        }

        // Driving and jump physics
        if (inputTimeoutTicks > 0) {
            inputTimeoutTicks--;
        } else {
            inputForward = 0.0f;
            inputStrafe = 0.0f;
            inputJump = false;
        }

        Vec3 vel = this.getDeltaMovement();
        if (!jammedNow && (Math.abs(inputForward) > 0.01f || Math.abs(inputStrafe) > 0.01f)) {
            double speed = BreachConfig.DEMO_DRONE_SPEED.get();
            float yawRad = this.getYRot() * Mth.DEG_TO_RAD;
            double fwdX = -Mth.sin(yawRad);
            double fwdZ = Mth.cos(yawRad);
            double leftX = Mth.cos(yawRad);
            double leftZ = Mth.sin(yawRad);

            double wishX = fwdX * inputForward + leftX * inputStrafe;
            double wishZ = fwdZ * inputForward + leftZ * inputStrafe;
            double len = Math.sqrt(wishX * wishX + wishZ * wishZ);
            if (len > 1.0) {
                wishX /= len;
                wishZ /= len;
            }

            double accel = this.onGround() ? 0.55 : 0.18;
            vel = new Vec3(Mth.lerp(accel, vel.x, wishX * speed), vel.y, Mth.lerp(accel, vel.z, wishZ * speed));

            if (this.onGround() && this.tickCount % 8 == 0) {
                serverLevel.playSound(null, this.blockPosition(), SoundEvents.MINECART_RIDING, SoundSource.NEUTRAL, 0.14f, 1.5f);
            }
        } else {
            double drag = this.onGround() ? 0.68 : 0.94;
            vel = new Vec3(vel.x * drag, vel.y, vel.z * drag);
        }

        if (!jammedNow && inputJump && this.onGround() && jumpCooldownTicks <= 0) {
            double up = BreachConfig.DRONE_JUMP_UP.get();
            double fwdBoost = BreachConfig.DRONE_JUMP_FORWARD.get();
            float yawRad = this.getYRot() * Mth.DEG_TO_RAD;
            vel = new Vec3(vel.x + (-Mth.sin(yawRad)) * fwdBoost, up, vel.z + Mth.cos(yawRad) * fwdBoost);
            this.hasImpulse = true;
            setJumpCooldownTicks(BreachConfig.DRONE_JUMP_COOLDOWN_TICKS.get());
            serverLevel.playSound(null, this.blockPosition(), SoundEvents.PISTON_EXTEND, SoundSource.NEUTRAL, 0.5f, 1.6f);
        }
        inputJump = false;

        this.setDeltaMovement(vel);
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        // Bulletproof once anchored; only /kill or void can destroy it now
        if (isArmed() && !source.is(net.minecraft.tags.DamageTypeTags.BYPASSES_INVULNERABILITY)) {
            if (!this.level().isClientSide()) {
                this.level().playSound(null, this.blockPosition(), SoundEvents.ANVIL_LAND, SoundSource.BLOCKS, 0.45f, 1.95f);
                ((ServerLevel) this.level()).sendParticles(ParticleTypes.CRIT, getX(), getY() + 0.25, getZ(), 5, 0.15, 0.1, 0.15, 0.12);
            }
            return false;
        }
        return super.hurt(source, amount);
    }

    @Override
    protected InteractionResult mobInteract(Player player, InteractionHand hand) {
        // Demo drones cannot be picked back up once deployed
        return InteractionResult.PASS;
    }

    private void detonate(ServerLevel level) {
        Vec3 center = this.position().add(0, 0.25, 0);
        BlockPos origin = BlockPos.containing(center);
        Player owner = ownerUuid != null ? level.getPlayerByUUID(ownerUuid) : null;

        double breachRadius = BreachConfig.DEMO_DRONE_BREACH_RADIUS.get();
        double damageRadius = BreachConfig.DEMO_DRONE_DAMAGE_RADIUS.get();
        float maxDamage = BreachConfig.DEMO_DRONE_DAMAGE.get().floatValue();
        double maxHardness = BreachConfig.DEMO_DRONE_MAX_HARDNESS.get();
        boolean dropBlocks = BreachConfig.DROP_BLOCKS.get();

        // Breach soft walls and wooden/armored barricades
        BlockHealthData healthData = BlockHealthData.get(level);
        BarricadeData barricadeData = BarricadeData.get(level);
        Set<Integer> barricadesToShatter = new HashSet<>();
        int rInt = (int) Math.ceil(breachRadius);
        double rSq = breachRadius * breachRadius;

        for (int dx = -rInt; dx <= rInt; dx++) {
            for (int dy = -1; dy <= rInt; dy++) {
                for (int dz = -rInt; dz <= rInt; dz++) {
                    BlockPos pos = origin.offset(dx, dy, dz);
                    if (Vec3.atCenterOf(pos).distanceToSqr(center) > rSq) continue;

                    BlockState state = level.getBlockState(pos);
                    if (state.isAir() || state.getDestroySpeed(level, pos) < 0f) continue;

                    BarricadeData.BarricadeGroup group = barricadeData.getAt(pos);
                    if (group != null) {
                        barricadesToShatter.add(group.id());
                        continue;
                    }

                    if (ReinforcementManager.isValidReinforcedBlock(level, pos) || MiraData.get(level).isMiraBlock(pos)) {
                        continue;
                    }

                    BreachConfig.BlockSpec spec = BreachConfig.getBlockSpec(state);
                    boolean isCnb = BuiltInRegistries.BLOCK.getKey(state.getBlock()).getNamespace().equals("chiselsandbits");
                    if ((spec != null && spec.hardness() <= maxHardness) || isCnb) {
                        ResetData.recordOriginal(level, pos);
                        healthData.remove(pos);
                        level.destroyBlockProgress(pos.hashCode(), pos, -1);
                        level.destroyBlock(pos, dropBlocks, owner);
                        level.sendParticles(
                                new BlockParticleOption(ParticleTypes.BLOCK, state),
                                pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5,
                                8, 0.3, 0.3, 0.3, 0.2
                        );
                    }
                }
            }
        }

        for (int id : barricadesToShatter) {
            BarricadeManager.shatterBarricade(level, barricadeData, id, false);
        }

        if (BreachConfig.ENABLE_CHISEL_HOLES.get() && ModList.get().isLoaded("chiselsandbits")) {
            ChiselCompat.applyImpactBreach(level, center, breachRadius + 0.55, (float) maxHardness, owner);
        }

        // Clear all defender utility inside the blast radius
        float gadgetRadius = (float) Math.max(breachRadius + 1.2, damageRadius);
        BanditManager.onExplosion(level, center, gadgetRadius);
        MuteManager.onExplosion(level, center, gadgetRadius);
        ShieldManager.onExplosion(level, center, gadgetRadius, (float) Math.max(4.0, maxHardness));
        RazorWireManager.onExplosion(level, center, gadgetRadius);
        EntryTrapManager.onExplosion(level, center, gadgetRadius);
        BreachChargeManager.onExplosion(level, center, gadgetRadius);
        GasManager.onExplosion(level, center, gadgetRadius);

        // High blast damage to nearby players and entities (including sticky cams)
        AABB box = new AABB(center, center).inflate(damageRadius);
        for (LivingEntity target : level.getEntitiesOfClass(LivingEntity.class, box)) {
            if (target == this || !target.isAlive() || target.isSpectator()) continue;
            double dist = target.position().add(0, target.getBbHeight() * 0.5, 0).distanceTo(center);
            if (dist > damageRadius) continue;
            float falloff = (float) Mth.clamp(1.0 - (dist / (damageRadius + 0.35)), 0.22, 1.0);
            target.hurt(level.damageSources().explosion(owner, owner), maxDamage * falloff);
        }

        // Visual and audio effects
        level.sendParticles(ParticleTypes.EXPLOSION_EMITTER, center.x, center.y, center.z, 1, 0, 0, 0, 0);
        level.sendParticles(ParticleTypes.FLAME, center.x, center.y, center.z, 34, 0.75, 0.55, 0.75, 0.22);
        level.sendParticles(ParticleTypes.LARGE_SMOKE, center.x, center.y, center.z, 22, 0.85, 0.65, 0.85, 0.08);
        level.playSound(null, origin, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.BLOCKS, 1.85f, 0.88f);

        this.discard();
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putBoolean("DemoArmed", isArmed());
        tag.putInt("DemoFuse", fuseTicksRemaining);
        tag.putInt("DemoDrive", driveTicksRemaining);
        tag.putInt("DemoDriveMax", maxDriveTicks);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        this.entityData.set(DATA_ARMED, tag.getBoolean("DemoArmed"));
        this.fuseTicksRemaining = tag.getInt("DemoFuse");
        this.driveTicksRemaining = tag.getInt("DemoDrive");
        this.maxDriveTicks = Math.max(40, tag.getInt("DemoDriveMax"));
        this.entityData.set(DATA_FUSE, fuseTicksRemaining);
        this.entityData.set(DATA_DRIVE_LEFT, driveTicksRemaining);
    }
}
