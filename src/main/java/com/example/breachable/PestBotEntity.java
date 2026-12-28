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
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.Optional;
import java.util.UUID;

/**
 * Anchored Mozzie Pest spider-bot entity:
 * Waits on floors, walls, ceilings, or drone holes and leaps onto any enemy Recon Drone
 * or unarmed Demolition Drone entering its capture radius, transferring ownership & team.
 */
public class PestBotEntity extends Entity {
    private static final EntityDataAccessor<Direction> DATA_FACE =
            SynchedEntityData.defineId(PestBotEntity.class, EntityDataSerializers.DIRECTION);
    private static final EntityDataAccessor<Boolean> DATA_DISABLED =
            SynchedEntityData.defineId(PestBotEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<String> DATA_TEAM =
            SynchedEntityData.defineId(PestBotEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<Optional<UUID>> DATA_OWNER =
            SynchedEntityData.defineId(PestBotEntity.class, EntityDataSerializers.OPTIONAL_UUID);

    private BlockPos attachedBlock = BlockPos.ZERO;
    private boolean hasAttachment = false;
    private float health = 2.0F;
    private long empDisabledUntilTick = 0L;

    public PestBotEntity(EntityType<?> type, Level level) {
        super(type, level);
        this.noPhysics = true;
        this.health = Wave8Config.PEST_HEALTH.get().floatValue();
    }

    public void setAttachment(BlockPos blockPos, Direction face) {
        this.attachedBlock = blockPos.immutable();
        this.hasAttachment = true;
        this.entityData.set(DATA_FACE, face);
    }

    public void initOwner(@Nullable UUID ownerUuid, String teamName) {
        this.entityData.set(DATA_OWNER, Optional.ofNullable(ownerUuid));
        this.entityData.set(DATA_TEAM, teamName != null ? teamName : "");
    }

    public Direction getAttachedFace() { return this.entityData.get(DATA_FACE); }
    public boolean isVisuallyDisabled() { return this.entityData.get(DATA_DISABLED); }
    public String getTeamName() { return this.entityData.get(DATA_TEAM); }

    @Nullable
    public UUID getOwnerUuid() {
        return this.entityData.get(DATA_OWNER).orElse(null);
    }

    public boolean isEmpDisabled(long serverTick) {
        return serverTick < empDisabledUntilTick;
    }

    public void disableByEmp(long untilTick) {
        this.empDisabledUntilTick = Math.max(this.empDisabledUntilTick, untilTick);
        this.entityData.set(DATA_DISABLED, true);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(DATA_FACE, Direction.UP);
        builder.define(DATA_DISABLED, false);
        builder.define(DATA_TEAM, "");
        builder.define(DATA_OWNER, Optional.empty());
    }

    @Override
    public boolean isPickable() {
        return true;
    }

    @Override
    public void tick() {
        super.tick();
        if (this.level().isClientSide() || !(this.level() instanceof ServerLevel sl)) return;

        // If supporting surface was breached/broken, destroy Pest cleanly
        if (hasAttachment && sl.getBlockState(attachedBlock).isAir()) {
            sl.sendParticles(ParticleTypes.ELECTRIC_SPARK, getX(), getY() + 0.1, getZ(), 10, 0.15, 0.1, 0.15, 0.15);
            sl.playSound(null, this.blockPosition(), SoundEvents.ITEM_BREAK, SoundSource.BLOCKS, 0.65f, 1.3f);
            this.discard();
            return;
        }

        long now = sl.getServer().getTickCount();
        boolean disabled = now < empDisabledUntilTick;
        if (this.entityData.get(DATA_DISABLED) != disabled) {
            this.entityData.set(DATA_DISABLED, disabled);
        }
        if (disabled) {
            if (this.tickCount % 8 == 0) {
                sl.sendParticles(ParticleTypes.ELECTRIC_SPARK, getX(), getY() + 0.1, getZ(), 2, 0.1, 0.08, 0.1, 0.04);
            }
            return;
        }

        // Check for enemy drones every 2 ticks
        if (this.tickCount % 2 != 0 || !Wave8Config.PEST_ENABLED.get()) return;

        double capRadius = Wave8Config.PEST_CAPTURE_RADIUS.get();
        double capSq = capRadius * capRadius;
        Vec3 myCenter = this.position().add(0.0, 0.12, 0.0);
        AABB box = new AABB(myCenter, myCenter).inflate(capRadius + 0.35);
        UUID ownerUuid = getOwnerUuid();
        String team = getTeamName();

        ReconDroneEntity closest = null;
        double bestDistSq = capSq;

        for (ReconDroneEntity drone : sl.getEntitiesOfClass(ReconDroneEntity.class, box)) {
            if (!PestManager.canHackDrone(ownerUuid, team, drone)) continue;
            Vec3 droneCenter = drone.position().add(0.0, 0.15, 0.0);
            double dSq = myCenter.distanceToSqr(droneCenter);
            if (dSq > bestDistSq) continue;

            BlockHitResult clip = sl.clip(new ClipContext(
                    myCenter, droneCenter, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, this
            ));
            if (clip.getType() == HitResult.Type.BLOCK
                    && clip.getLocation().distanceToSqr(myCenter) + 0.12 < dSq) {
                continue;
            }
            bestDistSq = dSq;
            closest = drone;
        }

        if (closest != null) {
            PestManager.hackDrone(sl, ownerUuid, team, myCenter, closest);
            this.discard();
        }
    }

    @Override
    public InteractionResult interact(Player player, InteractionHand hand) {
        if (hand != InteractionHand.MAIN_HAND) return InteractionResult.PASS;
        if (!Wave8Config.PEST_ALLOW_PICKUP.get()) return InteractionResult.PASS;
        if (this.level().isClientSide()) return InteractionResult.SUCCESS;

        UUID owner = getOwnerUuid();
        if (!player.getAbilities().instabuild && (owner == null || !owner.equals(player.getUUID()))) {
            return InteractionResult.PASS;
        }

        this.discard();
        if (!player.getAbilities().instabuild) {
            ItemStack returned = new ItemStack(Breachable.PEST_LAUNCHER_ITEM.get(), 1);
            if (!player.getInventory().add(returned)) {
                player.drop(returned, false);
            }
        }
        this.level().playSound(null, this.blockPosition(), SoundEvents.ITEM_PICKUP, SoundSource.PLAYERS, 0.75f, 1.35f);
        return InteractionResult.CONSUME;
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (this.level().isClientSide() || this.isRemoved()) return false;
        this.health -= Math.max(0.5F, amount);
        if (this.health <= 0.0F) {
            if (this.level() instanceof ServerLevel sl) {
                sl.sendParticles(ParticleTypes.ELECTRIC_SPARK, getX(), getY() + 0.1, getZ(), 16, 0.18, 0.12, 0.18, 0.22);
                sl.playSound(null, this.blockPosition(), SoundEvents.ITEM_BREAK, SoundSource.BLOCKS, 0.85f, 1.45f);
            }
            this.discard();
        }
        return true;
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        if (tag.contains("AttachX")) {
            attachedBlock = new BlockPos(tag.getInt("AttachX"), tag.getInt("AttachY"), tag.getInt("AttachZ"));
            hasAttachment = true;
        }
        if (tag.contains("Face")) {
            Direction d = Direction.byName(tag.getString("Face"));
            if (d != null) this.entityData.set(DATA_FACE, d);
        }
        if (tag.hasUUID("PestOwner")) {
            this.entityData.set(DATA_OWNER, Optional.of(tag.getUUID("PestOwner")));
        }
        this.entityData.set(DATA_TEAM, tag.getString("PestTeam"));
        if (tag.contains("PestHp")) {
            this.health = tag.getFloat("PestHp");
        }
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        if (hasAttachment) {
            tag.putInt("AttachX", attachedBlock.getX());
            tag.putInt("AttachY", attachedBlock.getY());
            tag.putInt("AttachZ", attachedBlock.getZ());
        }
        tag.putString("Face", getAttachedFace().getName());
        UUID owner = getOwnerUuid();
        if (owner != null) tag.putUUID("PestOwner", owner);
        tag.putString("PestTeam", getTeamName());
        tag.putFloat("PestHp", health);
    }
}
