package com.example.breachable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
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
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

public class DenariConnectorEntity extends Entity {
    private static final EntityDataAccessor<Boolean> DATA_STUCK =
            SynchedEntityData.defineId(DenariConnectorEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Integer> DATA_FACE =
            SynchedEntityData.defineId(DenariConnectorEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Boolean> DATA_DISABLED =
            SynchedEntityData.defineId(DenariConnectorEntity.class, EntityDataSerializers.BOOLEAN);

    @Nullable
    private UUID ownerUuid;
    private String teamName = "";
    @Nullable
    private BlockPos attachedBlock;
    private float health = 10.0F;
    private long empDisabledUntilTick = 0L;

    public DenariConnectorEntity(EntityType<?> type, Level level) {
        super(type, level);
        this.blocksBuilding = false;
        this.health = Wave8Config.DENARI_HEALTH.get().floatValue();
    }

    public void initOwner(UUID ownerUuid, String teamName) {
        this.ownerUuid = ownerUuid;
        this.teamName = teamName != null ? teamName : "";
    }

    @Nullable public UUID getOwnerUuid() { return ownerUuid; }
    public String getTeamName() { return teamName; }
    public boolean isStuck() { return this.entityData.get(DATA_STUCK); }
    public Direction getAttachedFace() { return Direction.from3DDataValue(this.entityData.get(DATA_FACE)); }
    public boolean isVisuallyDisabled() { return this.entityData.get(DATA_DISABLED); }

    public boolean isEmpDisabled(long serverTick) {
        return serverTick < empDisabledUntilTick;
    }

    public void disableByEmp(long untilTick) {
        this.empDisabledUntilTick = Math.max(this.empDisabledUntilTick, untilTick);
        this.entityData.set(DATA_DISABLED, true);
    }

    public Vec3 getLaserAnchor() {
        Direction f = getAttachedFace();
        return this.position().add(f.getStepX() * 0.08, 0.10 + f.getStepY() * 0.06, f.getStepZ() * 0.08);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(DATA_STUCK, false);
        builder.define(DATA_FACE, Direction.UP.get3DDataValue());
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
            }
            if (disabled && now % 10 == 0) {
                sl.sendParticles(ParticleTypes.SMOKE, getX(), getY() + 0.12, getZ(), 1, 0.05, 0.05, 0.05, 0.01);
            }
        }

        if (isStuck()) {
            this.setDeltaMovement(Vec3.ZERO);
            if (!this.level().isClientSide() && attachedBlock != null && this.level().getBlockState(attachedBlock).isAir()) {
                destroyNode((ServerLevel) this.level(), false);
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
            if (!this.level().isClientSide()) {
                this.level().playSound(null, hit.getBlockPos(), SoundEvents.METAL_PRESSURE_PLATE_CLICK_ON, SoundSource.BLOCKS, 0.8f, 1.55f);
                GadgetLaserSyncPayload.broadcastLevel((ServerLevel) this.level());
            }
            return;
        }

        this.setPos(next.x, next.y, next.z);
        this.setDeltaMovement(vel.scale(0.99).add(0.0, -0.045, 0.0));
        if (this.tickCount > 240) {
            this.discard();
        }
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (this.isInvulnerableTo(source) || this.level().isClientSide()) return false;
        this.health -= amount;
        ServerLevel sl = (ServerLevel) this.level();
        sl.sendParticles(ParticleTypes.ELECTRIC_SPARK, getX(), getY() + 0.1, getZ(), 8, 0.12, 0.12, 0.12, 0.18);
        if (this.health <= 0.0F) {
            destroyNode(sl, false);
        } else {
            sl.playSound(null, blockPosition(), SoundEvents.ANVIL_LAND, SoundSource.BLOCKS, 0.4f, 1.8f);
        }
        return true;
    }

    @Override
    public InteractionResult interact(Player player, InteractionHand hand) {
        if (hand != InteractionHand.MAIN_HAND || !player.isShiftKeyDown() || !Wave8Config.DENARI_ALLOW_OWNER_PICKUP.get()) return InteractionResult.PASS;
        if (this.level().isClientSide()) return InteractionResult.SUCCESS;
        if (ownerUuid != null && !ownerUuid.equals(player.getUUID()) && !player.getAbilities().instabuild) {
            return InteractionResult.PASS;
        }
        destroyNode((ServerLevel) this.level(), true);
        if (!player.getAbilities().instabuild) {
            ItemStack ret = new ItemStack(Breachable.DENARI_CONNECTOR_ITEM.get());
            if (!player.getInventory().add(ret)) {
                player.drop(ret, false);
            }
        }
        return InteractionResult.CONSUME;
    }

    public void destroyNode(ServerLevel level, boolean silentPickup) {
        if (!silentPickup) {
            level.sendParticles(ParticleTypes.ELECTRIC_SPARK, getX(), getY() + 0.1, getZ(), 16, 0.18, 0.18, 0.18, 0.22);
            level.playSound(null, blockPosition(), SoundEvents.ITEM_BREAK, SoundSource.BLOCKS, 0.8f, 1.25f);
        } else {
            level.playSound(null, blockPosition(), SoundEvents.METAL_PRESSURE_PLATE_CLICK_OFF, SoundSource.BLOCKS, 0.65f, 1.4f);
        }
        this.discard();
        GadgetLaserSyncPayload.broadcastLevel(level);
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        if (tag.hasUUID("Owner")) this.ownerUuid = tag.getUUID("Owner");
        this.teamName = tag.getString("Team");
        this.health = tag.contains("Health") ? tag.getFloat("Health") : 10.0F;
        this.empDisabledUntilTick = tag.getLong("EmpUntil");
        this.entityData.set(DATA_STUCK, tag.getBoolean("Stuck"));
        this.entityData.set(DATA_FACE, tag.getInt("Face"));
        if (tag.contains("AttX")) {
            this.attachedBlock = new BlockPos(tag.getInt("AttX"), tag.getInt("AttY"), tag.getInt("AttZ"));
        }
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        if (this.ownerUuid != null) tag.putUUID("Owner", this.ownerUuid);
        tag.putString("Team", this.teamName);
        tag.putFloat("Health", this.health);
        tag.putLong("EmpUntil", this.empDisabledUntilTick);
        tag.putBoolean("Stuck", isStuck());
        tag.putInt("Face", this.entityData.get(DATA_FACE));
        if (this.attachedBlock != null) {
            tag.putInt("AttX", this.attachedBlock.getX());
            tag.putInt("AttY", this.attachedBlock.getY());
            tag.putInt("AttZ", this.attachedBlock.getZ());
        }
    }
}
