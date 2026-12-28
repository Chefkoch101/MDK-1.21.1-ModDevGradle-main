package com.example.breachable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.scores.Team;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/** Ground recon drone entity with jumping, camera piloting, enemy scanning, jamming, and Bandit counterplay. */
public class ReconDroneEntity extends Mob {
    private static final EntityDataAccessor<Boolean> DATA_JAMMED =
            SynchedEntityData.defineId(ReconDroneEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Boolean> DATA_ACTIVE =
            SynchedEntityData.defineId(ReconDroneEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Integer> DATA_JUMP_CD =
            SynchedEntityData.defineId(ReconDroneEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> DATA_SCAN_CD =
            SynchedEntityData.defineId(ReconDroneEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Boolean> DATA_HACKED =
            SynchedEntityData.defineId(ReconDroneEntity.class, EntityDataSerializers.BOOLEAN);

    @Nullable
    protected UUID ownerUuid;
    protected String teamName = "";

    protected float inputForward = 0.0f;
    protected float inputStrafe = 0.0f;
    protected boolean inputJump = false;
    protected int inputTimeoutTicks = 0;

    protected int jumpCooldownTicks = 0;
    protected int scanCooldownTicks = 0;

    // Client-side wheel spin animation
    public float wheelSpin = 0.0f;
    public float wheelSpinO = 0.0f;

    public ReconDroneEntity(EntityType<? extends ReconDroneEntity> type, Level level) {
        super(type, level);
        this.xpReward = 0;
        this.setPersistenceRequired();
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Mob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 4.0)
                .add(Attributes.MOVEMENT_SPEED, 0.36)
                .add(Attributes.STEP_HEIGHT, 0.65)
                .add(Attributes.KNOCKBACK_RESISTANCE, 1.0);
    }

    @Override
    protected void registerGoals() {
        // No AI goals; strictly player-controlled
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(DATA_JAMMED, false);
        builder.define(DATA_ACTIVE, false);
        builder.define(DATA_JUMP_CD, 0);
        builder.define(DATA_SCAN_CD, 0);
        builder.define(DATA_HACKED, false);
    }

    public void configureOwner(Player owner) {
        this.ownerUuid = owner.getUUID();
        String mt = MatchManager.getPlayerTeam(owner.getUUID());
        if ("ATK".equals(mt) || "DEF".equals(mt)) {
            this.teamName = mt;
        } else {
            this.teamName = owner.getTeam() != null ? owner.getTeam().getName() : "";
        }
        double maxHp = BreachConfig.DRONE_HEALTH.get();
        var attr = this.getAttribute(Attributes.MAX_HEALTH);
        if (attr != null) {
            attr.setBaseValue(maxHp);
        }
        this.setHealth((float) maxHp);
    }

    @Nullable
    public UUID getOwnerUuid() { return ownerUuid; }
    public String getTeamName() { return teamName; }

    public boolean isJammed() { return this.entityData.get(DATA_JAMMED); }
    public void setJammed(boolean jammed) { this.entityData.set(DATA_JAMMED, jammed); }

    public boolean isCameraActive() { return this.entityData.get(DATA_ACTIVE); }
    public boolean isHacked() { return this.entityData.get(DATA_HACKED); }

    public void hijackToNewOwner(@Nullable UUID newOwner, String newTeam) {
        this.ownerUuid = newOwner;
        this.teamName = newTeam != null ? newTeam : "";
        this.entityData.set(DATA_HACKED, true);
        this.setCameraActive(false);
        this.inputForward = 0.0f;
        this.inputStrafe = 0.0f;
        this.inputJump = false;
        this.inputTimeoutTicks = 0;
    }
    public void setCameraActive(boolean active) { this.entityData.set(DATA_ACTIVE, active); }

    public int getJumpCooldown() { return this.entityData.get(DATA_JUMP_CD); }
    public int getScanCooldown() { return this.entityData.get(DATA_SCAN_CD); }

    public float getJumpReadyFraction() {
        int max = Math.max(1, BreachConfig.DRONE_JUMP_COOLDOWN_TICKS.get());
        return 1.0f - Mth.clamp(getJumpCooldown() / (float) max, 0.0f, 1.0f);
    }

    public float getScanReadyFraction() {
        int max = Math.max(1, BreachConfig.DRONE_SCAN_COOLDOWN_TICKS.get());
        return 1.0f - Mth.clamp(getScanCooldown() / (float) max, 0.0f, 1.0f);
    }

    protected void tickScanCooldown() {
        if (scanCooldownTicks > 0) {
            scanCooldownTicks--;
            this.entityData.set(DATA_SCAN_CD, scanCooldownTicks);
        }
    }

    protected void tickJumpCooldown() {
        if (jumpCooldownTicks > 0) {
            jumpCooldownTicks--;
            this.entityData.set(DATA_JUMP_CD, jumpCooldownTicks);
        }
    }

    protected void setJumpCooldownTicks(int ticks) {
        this.jumpCooldownTicks = ticks;
        this.entityData.set(DATA_JUMP_CD, ticks);
    }

    public boolean canPlayerPilot(Player player) {
        if (player.getAbilities().instabuild) return true;
        if (ownerUuid != null && ownerUuid.equals(player.getUUID())) return true;
        if (!teamName.isEmpty()) {
            String mTeam = MatchManager.getPlayerTeam(player.getUUID());
            if ("ATK".equals(mTeam) || "DEF".equals(mTeam)) {
                return teamName.equals(mTeam);
            }
            if (player.getTeam() != null) {
                return teamName.equals(player.getTeam().getName());
            }
            return false;
        }
        return ownerUuid == null;
    }

    public void applyControlInput(float forward, float strafe, float yaw, float pitch, boolean jump) {
        this.inputForward = Mth.clamp(forward, -1.0f, 1.0f);
        this.inputStrafe = Mth.clamp(strafe, -1.0f, 1.0f);
        this.inputJump = jump;
        this.inputTimeoutTicks = 6;

        if (!isJammed()) {
            float clampedPitch = Mth.clamp(pitch, -55.0f, 35.0f);
            this.setYRot(yaw);
            this.setYHeadRot(yaw);
            this.yBodyRot = yaw;
            this.setXRot(clampedPitch);
        }
    }

    public void triggerScan(ServerPlayer pilot) {
        if (!(this.level() instanceof ServerLevel serverLevel)) return;
        if (isJammed()) {
            pilot.displayClientMessage(Component.translatable("msg.breachable.drone_scan_jammed"), true);
            return;
        }
        if (scanCooldownTicks > 0) return;

        scanCooldownTicks = BreachConfig.DRONE_SCAN_COOLDOWN_TICKS.get();
        this.entityData.set(DATA_SCAN_CD, scanCooldownTicks);

        double range = BreachConfig.DRONE_SCAN_RANGE.get();
        int glowTicks = BreachConfig.DRONE_SCAN_GLOW_TICKS.get();
        boolean scanMobs = BreachConfig.DRONE_SCAN_MOBS.get();
        Vec3 eye = this.getEyePosition();
        Vec3 look = this.getLookAngle();
        Team pilotTeam = pilot.getTeam();

        AABB search = new AABB(eye, eye).inflate(range);
        int spotted = 0;

        for (LivingEntity target : serverLevel.getEntitiesOfClass(LivingEntity.class, search)) {
            if (target == this || target == pilot || !target.isAlive() || target.isSpectator()) continue;

            boolean isEnemyShell = false;
            UUID shellOwnerUuid = null;
            if (target instanceof TwinShellEntity shell) {
                shellOwnerUuid = shell.getOwnerUuid();
                if (shellOwnerUuid == null || shellOwnerUuid.equals(pilot.getUUID())) continue;
                if (pilotTeam != null && !shell.getTeamName().isEmpty() && pilotTeam.getName().equals(shell.getTeamName())) continue;
                isEnemyShell = true;
            } else if (target instanceof ReconDroneEntity) {
                continue;
            }

            boolean isPlayer = target instanceof Player;
            if (!isPlayer && !isEnemyShell && !scanMobs) continue;
            if (isPlayer) {
                String pilotMatchSide = MatchManager.getPlayerTeam(pilot.getUUID());
                String targetMatchSide = MatchManager.getPlayerTeam(target.getUUID());
                if (("ATK".equals(pilotMatchSide) || "DEF".equals(pilotMatchSide)) && pilotMatchSide.equals(targetMatchSide)) {
                    continue;
                }
                if (pilotTeam != null && pilotTeam.equals(target.getTeam())) continue;
            }

            Vec3 targetCenter = target.position().add(0, target.getBbHeight() * 0.6, 0);
            Vec3 toTarget = targetCenter.subtract(eye);
            double dist = toTarget.length();
            if (dist > range || dist < 0.2) continue;

            // Target must fall inside ~60-deg half-FOV cone
            double dot = toTarget.normalize().dot(look);
            if (dot < 0.48) continue;

            // Require line-of-sight (no scanning through solid walls)
            BlockHitResult clip = serverLevel.clip(new ClipContext(
                    eye,
                    targetCenter,
                    ClipContext.Block.VISUAL,
                    ClipContext.Fluid.NONE,
                    this
            ));
            if (clip.getType() == HitResult.Type.BLOCK && clip.getLocation().distanceTo(eye) + 0.6 < dist) {
                continue;
            }

            spotted++;
            target.addEffect(new MobEffectInstance(MobEffects.GLOWING, glowTicks, 0, false, false, true));

            if (target instanceof ServerPlayer spottedPlayer) {
                spottedPlayer.displayClientMessage(Component.translatable("msg.breachable.drone_spotted_warning"), true);
                spottedPlayer.playNotifySound(SoundEvents.NOTE_BLOCK_PLING.value(), SoundSource.PLAYERS, 0.7f, 0.6f);
                MatchManager.onEnemyScanned(serverLevel, pilot, spottedPlayer.getUUID());
            } else if (isEnemyShell && shellOwnerUuid != null) {
                MatchManager.onEnemyScanned(serverLevel, pilot, shellOwnerUuid);
            } else if (target instanceof SquadMinionEntity bot && bot.isMatchBot()) {
                MatchManager.onEnemyScanned(serverLevel, pilot, bot.getUUID());
            }
        }

        if (spotted > 0) {
            pilot.playNotifySound(SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS, 0.9f, 1.45f);
            Component msg = Component.translatable("msg.breachable.drone_targets_marked", spotted);
            pilot.displayClientMessage(msg, true);

            if (pilotTeam != null) {
                for (ServerPlayer mate : serverLevel.players()) {
                    if (mate == pilot) continue;
                    if (pilotTeam.equals(mate.getTeam())) {
                        mate.displayClientMessage(msg, true);
                        mate.playNotifySound(SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS, 0.55f, 1.4f);
                    }
                }
            }
        } else {
            pilot.playNotifySound(SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.PLAYERS, 0.5f, 0.85f);
            pilot.displayClientMessage(Component.translatable("msg.breachable.drone_no_target"), true);
        }
    }

    @Override
    public void tick() {
        if (this.isPassenger()) {
            this.stopRiding();
        }
        super.tick();
        tickDroneLogic();
    }

    protected void tickDroneLogic() {
        if (this.level().isClientSide()) {
            wheelSpinO = wheelSpin;
            double horizSpeed = this.getDeltaMovement().horizontalDistance();
            if (horizSpeed > 0.005) {
                wheelSpin += (float) (horizSpeed * 3.8);
            }
            return;
        }

        ServerLevel serverLevel = (ServerLevel) this.level();

        if (jumpCooldownTicks > 0) {
            jumpCooldownTicks--;
            this.entityData.set(DATA_JUMP_CD, jumpCooldownTicks);
        }
        if (scanCooldownTicks > 0) {
            scanCooldownTicks--;
            this.entityData.set(DATA_SCAN_CD, scanCooldownTicks);
        }

        // Check Mute jammer range
        boolean jammedNow = MuteManager.isBlockJammed(serverLevel, this.blockPosition());
        if (jammedNow != isJammed()) {
            setJammed(jammedNow);
        }
        if (jammedNow && this.tickCount % 6 == 0) {
            serverLevel.sendParticles(ParticleTypes.ELECTRIC_SPARK, getX(), getY() + 0.18, getZ(), 3, 0.15, 0.1, 0.15, 0.06);
        }

        // Electrified wire or walls fry the drone immediately
        if (BreachConfig.DRONE_DESTROY_ON_BANDIT.get() && this.tickCount % 4 == 0) {
            BlockPos pos = this.blockPosition();
            if (BanditManager.isBlockElectrified(serverLevel, pos)
                    || BanditManager.isBlockElectrified(serverLevel, pos.below())) {
                serverLevel.sendParticles(ParticleTypes.ELECTRIC_SPARK, getX(), getY() + 0.2, getZ(), 22, 0.2, 0.15, 0.2, 0.28);
                serverLevel.playSound(null, pos, SoundEvents.FIREWORK_ROCKET_TWINKLE, SoundSource.BLOCKS, 0.8f, 1.6f);
                this.hurt(serverLevel.damageSources().lightningBolt(), 100.0f);
                return;
            }
        }

        // Movement and jump physics
        if (inputTimeoutTicks > 0) {
            inputTimeoutTicks--;
        } else {
            inputForward = 0.0f;
            inputStrafe = 0.0f;
            inputJump = false;
        }

        Vec3 vel = this.getDeltaMovement();
        if (!jammedNow && (Math.abs(inputForward) > 0.01f || Math.abs(inputStrafe) > 0.01f)) {
            double speed = BreachConfig.DRONE_SPEED.get();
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
            double nx = Mth.lerp(accel, vel.x, wishX * speed);
            double nz = Mth.lerp(accel, vel.z, wishZ * speed);
            vel = new Vec3(nx, vel.y, nz);

            if (this.onGround() && this.tickCount % 10 == 0) {
                serverLevel.playSound(null, this.blockPosition(), SoundEvents.MINECART_RIDING, SoundSource.NEUTRAL, 0.08f, 1.85f);
            }
        } else {
            double drag = this.onGround() ? 0.65 : 0.94;
            vel = new Vec3(vel.x * drag, vel.y, vel.z * drag);
        }

        if (!jammedNow && inputJump && this.onGround() && jumpCooldownTicks <= 0) {
            double up = BreachConfig.DRONE_JUMP_UP.get();
            double fwdBoost = BreachConfig.DRONE_JUMP_FORWARD.get();
            float yawRad = this.getYRot() * Mth.DEG_TO_RAD;
            double jx = vel.x + (-Mth.sin(yawRad)) * fwdBoost;
            double jz = vel.z + Mth.cos(yawRad) * fwdBoost;
            vel = new Vec3(jx, up, jz);
            this.hasImpulse = true;
            jumpCooldownTicks = BreachConfig.DRONE_JUMP_COOLDOWN_TICKS.get();
            this.entityData.set(DATA_JUMP_CD, jumpCooldownTicks);
            serverLevel.playSound(null, this.blockPosition(), SoundEvents.PISTON_EXTEND, SoundSource.NEUTRAL, 0.45f, 1.75f);
        }
        inputJump = false;

        this.setDeltaMovement(vel);
    }

    @Override
    protected InteractionResult mobInteract(Player player, InteractionHand hand) {
        if (hand != InteractionHand.MAIN_HAND) return InteractionResult.PASS;
        if (!player.isShiftKeyDown()) return InteractionResult.PASS;
        if (!(this.level() instanceof ServerLevel serverLevel)) return InteractionResult.SUCCESS;

        if (!canPlayerPilot(player)) {
            return InteractionResult.PASS;
        }
        if (isHacked() && !player.getAbilities().instabuild) {
            return InteractionResult.PASS;
        }

        DroneManager.onDroneRemoved(serverLevel, this, false);
        this.discard();

        if (BreachConfig.DRONE_RETURN_ON_PICKUP.get() && !player.getAbilities().instabuild) {
            ItemStack returned = new ItemStack(Breachable.RECON_DRONE_ITEM.get());
            if (!player.getInventory().add(returned)) {
                player.drop(returned, false);
            }
        }

        serverLevel.playSound(null, this.blockPosition(), SoundEvents.ITEM_PICKUP, SoundSource.PLAYERS, 0.8f, 1.2f);
        return InteractionResult.CONSUME;
    }

    @Override
    public void die(DamageSource source) {
        if (this.level() instanceof ServerLevel serverLevel) {
            DroneManager.onDroneRemoved(serverLevel, this, true);
            serverLevel.sendParticles(ParticleTypes.ELECTRIC_SPARK, getX(), getY() + 0.15, getZ(), 20, 0.2, 0.15, 0.2, 0.25);
            serverLevel.sendParticles(
                    new BlockParticleOption(ParticleTypes.BLOCK, Blocks.IRON_BLOCK.defaultBlockState()),
                    getX(), getY() + 0.15, getZ(),
                    12, 0.2, 0.12, 0.2, 0.16
            );
            serverLevel.playSound(null, this.blockPosition(), SoundEvents.ITEM_BREAK, SoundSource.NEUTRAL, 1.0f, 1.15f);
            serverLevel.playSound(null, this.blockPosition(), SoundEvents.GLASS_BREAK, SoundSource.NEUTRAL, 0.65f, 1.4f);
        }
        this.discard();
    }

    @Override
    public boolean causeFallDamage(float fallDistance, float multiplier, DamageSource source) {
        return false;
    }

    @Override
    public boolean isPushable() {
        return false;
    }

    @Override
    protected void doPush(Entity entity) {}

    @Override
    public boolean canBeLeashed() {
        return false;
    }

    @Override
    public boolean startRiding(Entity vehicle, boolean force) {
        return false;
    }

    @Override
    protected boolean canRide(Entity vehicle) {
        return false;
    }

    @Override
    public boolean removeWhenFarAway(double distanceToClosestPlayer) {
        return false;
    }

    @Nullable
    @Override
    protected SoundEvent getAmbientSound() { return null; }

    @Override
    protected SoundEvent getHurtSound(DamageSource source) { return SoundEvents.IRON_GOLEM_HURT; }

    @Override
    protected SoundEvent getDeathSound() { return SoundEvents.ITEM_BREAK; }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        if (ownerUuid != null) tag.putUUID("DroneOwner", ownerUuid);
        if (!teamName.isEmpty()) tag.putString("DroneTeam", teamName);
        tag.putBoolean("DroneHacked", isHacked());
        tag.putInt("JumpCd", jumpCooldownTicks);
        tag.putInt("ScanCd", scanCooldownTicks);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        ownerUuid = tag.hasUUID("DroneOwner") ? tag.getUUID("DroneOwner") : null;
        teamName = tag.getString("DroneTeam");
        this.entityData.set(DATA_HACKED, tag.getBoolean("DroneHacked"));
        jumpCooldownTicks = tag.getInt("JumpCd");
        scanCooldownTicks = tag.getInt("ScanCd");
        this.entityData.set(DATA_JUMP_CD, jumpCooldownTicks);
        this.entityData.set(DATA_SCAN_CD, scanCooldownTicks);
    }
}
