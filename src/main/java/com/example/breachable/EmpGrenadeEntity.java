package com.example.breachable;

import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.ThrowableItemProjectile;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

/** Thrown EMP grenade entity that settles briefly, beeps, and pulses through walls. */
public class EmpGrenadeEntity extends ThrowableItemProjectile {
    private static final EntityDataAccessor<Boolean> DATA_STUCK =
            SynchedEntityData.defineId(EmpGrenadeEntity.class, EntityDataSerializers.BOOLEAN);
    private static final DustParticleOptions BLUE_PULSE =
            new DustParticleOptions(new Vector3f(0.15f, 0.72f, 1.0f), 0.9f);

    private int fuseTicks = 0;
    private int airTicks = 0;

    public EmpGrenadeEntity(EntityType<? extends EmpGrenadeEntity> type, Level level) {
        super(type, level);
    }

    public EmpGrenadeEntity(Level level, LivingEntity shooter) {
        super(Breachable.EMP_GRENADE_ENTITY.get(), shooter, level);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(DATA_STUCK, false);
    }

    @Override
    protected Item getDefaultItem() {
        return Breachable.EMP_GRENADE_ITEM.get();
    }

    public boolean isStuck() {
        return this.entityData.get(DATA_STUCK);
    }

    private void setStuck(boolean stuck) {
        this.entityData.set(DATA_STUCK, stuck);
    }

    @Override
    public void tick() {
        if (isStuck()) {
            this.setDeltaMovement(Vec3.ZERO);
            if (this.level() instanceof ServerLevel serverLevel) {
                fuseTicks++;
                int maxFuse = BreachConfig.EMP_FUSE_TICKS.get();

                if (fuseTicks % 3 == 0) {
                    serverLevel.sendParticles(BLUE_PULSE, getX(), getY() + 0.12, getZ(), 3, 0.1, 0.1, 0.1, 0.02);
                    serverLevel.sendParticles(ParticleTypes.ELECTRIC_SPARK, getX(), getY() + 0.12, getZ(), 2, 0.1, 0.1, 0.1, 0.08);
                }
                if (fuseTicks % 6 == 0) {
                    float pitch = 1.1f + (float) fuseTicks / Math.max(1, maxFuse) * 0.8f;
                    serverLevel.playSound(null, blockPosition(), SoundEvents.TRIPWIRE_CLICK_ON, SoundSource.NEUTRAL, 0.7f, pitch);
                }

                if (fuseTicks >= maxFuse) {
                    EmpManager.detonateEmp(serverLevel, position(), getOwner());
                    this.discard();
                }
            }
            return;
        }

        super.tick();

        if (!this.level().isClientSide()) {
            airTicks++;
            if (airTicks >= 100 && this.level() instanceof ServerLevel serverLevel) {
                EmpManager.detonateEmp(serverLevel, position(), getOwner());
                this.discard();
            }
        }
    }

    @Override
    protected void onHitBlock(BlockHitResult result) {
        if (isStuck()) return;
        Vec3 normalOffset = Vec3.atLowerCornerOf(result.getDirection().getNormal()).scale(0.12);
        Vec3 landPos = result.getLocation().add(normalOffset);
        this.setPos(landPos.x, landPos.y, landPos.z);
        this.setDeltaMovement(Vec3.ZERO);
        this.setNoGravity(true);
        this.setStuck(true);

        if (!this.level().isClientSide()) {
            this.level().playSound(null, blockPosition(), SoundEvents.ANVIL_LAND, SoundSource.NEUTRAL, 0.4f, 1.75f);
        }
    }

    @Override
    protected void onHitEntity(EntityHitResult result) {
        if (isStuck()) return;
        this.setDeltaMovement(Vec3.ZERO);
        this.setNoGravity(true);
        this.setStuck(true);

        if (!this.level().isClientSide()) {
            this.level().playSound(null, blockPosition(), SoundEvents.ANVIL_LAND, SoundSource.NEUTRAL, 0.4f, 1.6f);
        }
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putBoolean("Stuck", isStuck());
        tag.putInt("FuseTicks", fuseTicks);
        tag.putInt("AirTicks", airTicks);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        setStuck(tag.getBoolean("Stuck"));
        fuseTicks = tag.getInt("FuseTicks");
        airTicks = tag.getInt("AirTicks");
        if (isStuck()) {
            setNoGravity(true);
            setDeltaMovement(Vec3.ZERO);
        }
    }
}