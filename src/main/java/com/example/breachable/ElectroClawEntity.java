package com.example.breachable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/**
 * Sticky, remote 3D-radius electrification claw.
 * Clings to walls, floors, ceilings, and under reinforced hatches, arms over a short charge-up window,
 * and powers all nearby reinforcements, shields, razor wire, and armored barricades.
 */
public class ElectroClawEntity extends Entity {
    private static final EntityDataAccessor<Boolean> DATA_STUCK =
            SynchedEntityData.defineId(ElectroClawEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Integer> DATA_FACE =
            SynchedEntityData.defineId(ElectroClawEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Boolean> DATA_ARMED =
            SynchedEntityData.defineId(ElectroClawEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Boolean> DATA_DISABLED =
            SynchedEntityData.defineId(ElectroClawEntity.class, EntityDataSerializers.BOOLEAN);

    @Nullable
    private UUID ownerUuid;
    private String teamName = "";
    @Nullable
    private BlockPos attachedBlock;
    private float health = 8.0F;
    private int armTicksRemaining = 0;
    private long empDisabledUntilTick = 0L;

    public ElectroClawEntity(EntityType<?> type, Level level) {
        super(type, level);
        this.blocksBuilding = false;
        this.health = Wave8Config.ELECTRO_CLAW_HEALTH.get().floatValue();
    }

    public void initOwner(UUID ownerUuid, String teamName) {
        this.ownerUuid = ownerUuid;
        this.teamName = teamName != null ? teamName : "";
    }

    @Nullable public UUID getOwnerUuid() { return ownerUuid; }
    public String getTeamName() { return teamName; }
    public boolean isStuck() { return this.entityData.get(DATA_STUCK); }
    public Direction getAttachedFace() { return Direction.from3DDataValue(this.entityData.get(DATA_FACE)); }
    public boolean isArmed() { return this.entityData.get(DATA_ARMED); }
    public boolean isVisuallyDisabled() { return this.entityData.get(DATA_DISABLED); }

    public boolean isEmpDisabled(long serverTick) {
        return serverTick < empDisabledUntilTick;
    }

    public boolean isActive(long serverTick) {
        return this.isAlive() && isStuck() && isArmed() && !isEmpDisabled(serverTick);
    }

    public void disableByEmp(long untilTick) {
        this.empDisabledUntilTick = Math.max(this.empDisabledUntilTick, untilTick);
        this.entityData.set(DATA_DISABLED, true);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(DATA_STUCK, false);
        builder.define(DATA_FACE, Direction.UP.get3DDataValue());
        builder.define(DATA_ARMED, false);
        builder.define(DATA_DISABLED, false);
    }

    @Override
    public boolean isPickable() {
        return true;
    }

    @Override
    public void tick() {
        super.tick();

        if (!this.level().isClientSide() && this.level() instanceof ServerLevel sl) {
            long now = sl.getServer().getTickCount();
            boolean disabled = now < empDisabledUntilTick;
            if (this.entityData.get(DATA_DISABLED) != disabled) {
                this.entityData.set(DATA_DISABLED, disabled);
                if (!disabled && isArmed()) {
                    sl.playSound(null, blockPosition(), SoundEvents.RESPAWN_ANCHOR_CHARGE, SoundSource.BLOCKS, 0.55F, 1.55F);
                }
            }
            if (disabled && now % 10 == 0) {
                sl.sendParticles(ParticleTypes.SMOKE, getX(), getY() + 0.12, getZ(), 2, 0.08, 0.08, 0.08, 0.01);
            }
        }

        if (isStuck()) {
            this.setDeltaMovement(Vec3.ZERO);
            if (!this.level().isClientSide() && this.level() instanceof ServerLevel sl) {
                if (attachedBlock != null && sl.getBlockState(attachedBlock).isAir()) {
                    destroyClaw(sl, false);
                    return;
                }
                long now = sl.getServer().getTickCount();
                if (!isArmed() && !isEmpDisabled(now)) {
                    if (armTicksRemaining > 0) {
                        armTicksRemaining--;
                        if (armTicksRemaining % 8 == 0) {
                            sl.sendParticles(ParticleTypes.ELECTRIC_SPARK, getX(), getY() + 0.12, getZ(), 3, 0.12, 0.12, 0.12, 0.04);
                            float progress = 1.0F - (armTicksRemaining / (float) Math.max(1, Wave8Config.ELECTRO_CLAW_ARM_TICKS.get()));
                            sl.playSound(null, blockPosition(), SoundEvents.NOTE_BLOCK_CHIME.value(), SoundSource.BLOCKS, 0.45F, 0.9F + progress * 0.9F);
                        }
                    }
                    if (armTicksRemaining <= 0) {
                        this.entityData.set(DATA_ARMED, true);
                        sl.playSound(null, blockPosition(), SoundEvents.RESPAWN_ANCHOR_CHARGE, SoundSource.BLOCKS, 0.85F, 1.65F);
                        sl.playSound(null, blockPosition(), SoundEvents.LIGHTNING_BOLT_THUNDER, SoundSource.BLOCKS, 0.22F, 2.0F);
                        sl.sendParticles(ParticleTypes.ELECTRIC_SPARK, getX(), getY() + 0.12, getZ(), 18, 0.25, 0.25, 0.25, 0.18);
                        ElectroClawManager.onClawArmed(sl, this);
                    }
                }
            }
            return;
        }

        Vec3 pos = this.position();
        Vec3 vel = this.getDeltaMovement();
        Vec3 next = pos.add(vel);

        BlockHitResult hit = this.level().clip(new ClipContext(
                pos, next, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, this
        ));
        if (hit.getType() == HitResult.Type.BLOCK) {
            Direction face = hit.getDirection();
            Vec3 stuckPos = hit.getLocation().add(
                    face.getStepX() * 0.06,
                    face.getStepY() * 0.06 - 0.08,
                    face.getStepZ() * 0.06
            );
            this.setPos(stuckPos.x, stuckPos.y, stuckPos.z);
            this.setDeltaMovement(Vec3.ZERO);
            this.attachedBlock = hit.getBlockPos().immutable();
            this.entityData.set(DATA_FACE, face.get3DDataValue());
            this.entityData.set(DATA_STUCK, true);
            this.armTicksRemaining = Math.max(1, Wave8Config.ELECTRO_CLAW_ARM_TICKS.get());
            this.entityData.set(DATA_ARMED, false);

            if (!this.level().isClientSide()) {
                this.level().playSound(null, hit.getBlockPos(), SoundEvents.METAL_PRESSURE_PLATE_CLICK_ON, SoundSource.BLOCKS, 0.9F, 1.35F);
                this.level().playSound(null, hit.getBlockPos(), SoundEvents.IRON_TRAPDOOR_CLOSE, SoundSource.BLOCKS, 0.7F, 1.45F);
            }
            return;
        }

        this.setPos(next.x, next.y, next.z);
        this.setDeltaMovement(vel.scale(0.99).add(0.0, -0.042, 0.0));
        if (this.tickCount > 240) {
            this.discard();
        }
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (this.isInvulnerableTo(source) || this.level().isClientSide()) return false;
        this.health -= amount;
        ServerLevel sl = (ServerLevel) this.level();
        sl.sendParticles(ParticleTypes.ELECTRIC_SPARK, getX(), getY() + 0.12, getZ(), 10, 0.15, 0.15, 0.15, 0.22);
        if (this.health <= 0.0F) {
            destroyClaw(sl, false);
        } else {
            sl.playSound(null, blockPosition(), SoundEvents.ANVIL_LAND, SoundSource.BLOCKS, 0.45F, 1.75F);
        }
        return true;
    }

    @Override
    public InteractionResult interact(Player player, InteractionHand hand) {
        if (hand != InteractionHand.MAIN_HAND || !player.isShiftKeyDown() || !Wave8Config.ELECTRO_CLAW_ALLOW_OWNER_PICKUP.get()) {
            return InteractionResult.PASS;
        }
        if (this.level().isClientSide()) return InteractionResult.SUCCESS;
        if (ownerUuid != null && !ownerUuid.equals(player.getUUID()) && !player.getAbilities().instabuild) {
            return InteractionResult.PASS;
        }
        destroyClaw((ServerLevel) this.level(), true);
        if (!player.getAbilities().instabuild) {
            ItemStack ret = new ItemStack(Breachable.ELECTRO_CLAW_ITEM.get());
            if (!player.getInventory().add(ret)) {
                player.drop(ret, false);
            }
        }
        return InteractionResult.CONSUME;
    }

    public void destroyClaw(ServerLevel level, boolean silentPickup) {
        if (!silentPickup) {
            level.sendParticles(ParticleTypes.ELECTRIC_SPARK, getX(), getY() + 0.12, getZ(), 24, 0.25, 0.25, 0.25, 0.25);
            level.sendParticles(
                    new BlockParticleOption(ParticleTypes.BLOCK, Blocks.IRON_BLOCK.defaultBlockState()),
                    getX(), getY() + 0.12, getZ(), 10, 0.20, 0.18, 0.20, 0.15
            );
            level.playSound(null, blockPosition(), SoundEvents.BEACON_DEACTIVATE, SoundSource.BLOCKS, 0.85F, 0.85F);
            level.playSound(null, blockPosition(), SoundEvents.ITEM_BREAK, SoundSource.BLOCKS, 0.9F, 0.9F);
        } else {
            level.playSound(null, blockPosition(), SoundEvents.IRON_TRAPDOOR_OPEN, SoundSource.BLOCKS, 0.75F, 1.25F);
        }
        this.discard();
        ElectroClawManager.invalidateCache(level);
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        if (tag.hasUUID("owner")) this.ownerUuid = tag.getUUID("owner");
        this.teamName = tag.getString("team");
        if (tag.contains("ax")) {
            this.attachedBlock = new BlockPos(tag.getInt("ax"), tag.getInt("ay"), tag.getInt("az"));
        }
        this.entityData.set(DATA_STUCK, tag.getBoolean("stuck"));
        this.entityData.set(DATA_FACE, tag.getInt("face"));
        this.entityData.set(DATA_ARMED, tag.getBoolean("armed"));
        this.armTicksRemaining = tag.getInt("armTicks");
        this.health = tag.contains("hp") ? tag.getFloat("hp") : 8.0F;
        this.empDisabledUntilTick = tag.getLong("empUntil");
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        if (ownerUuid != null) tag.putUUID("owner", ownerUuid);
        tag.putString("team", teamName);
        if (attachedBlock != null) {
            tag.putInt("ax", attachedBlock.getX());
            tag.putInt("ay", attachedBlock.getY());
            tag.putInt("az", attachedBlock.getZ());
        }
        tag.putBoolean("stuck", isStuck());
        tag.putInt("face", getAttachedFace().get3DDataValue());
        tag.putBoolean("armed", isArmed());
        tag.putInt("armTicks", armTicksRemaining);
        tag.putFloat("hp", health);
        tag.putLong("empUntil", empDisabledUntilTick);
    }
}
