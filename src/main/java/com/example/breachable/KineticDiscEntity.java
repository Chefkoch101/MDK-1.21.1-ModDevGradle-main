package com.example.breachable;

import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.ThrowableProjectile;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;

public class KineticDiscEntity extends ThrowableProjectile {
    public KineticDiscEntity(EntityType<? extends KineticDiscEntity> type, Level level) {
        super(type, level);
    }

    public KineticDiscEntity(Level level, LivingEntity shooter) {
        super(Breachable.KINETIC_DISC_ENTITY.get(), shooter, level);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {}

    @Override
    protected double getDefaultGravity() {
        return 0.015;
    }

    @Override
    public void tick() {
        super.tick();
        if (this.level().isClientSide()) {
            this.level().addParticle(ParticleTypes.SMOKE, this.getX(), this.getY(), this.getZ(), 0, 0, 0);
        } else if (this.tickCount > 120) {
            this.discard();
        }
    }

    @Override
    protected void onHitBlock(BlockHitResult result) {
        super.onHitBlock(result);
        if (!this.level().isClientSide() && this.level() instanceof ServerLevel sl) {
            KineticBarrierManager.deployBarrier(sl, result.getBlockPos(), result.getDirection(), result.getLocation(), this.getOwner());
            this.discard();
        }
    }

    @Override
    protected void onHitEntity(EntityHitResult result) {
        super.onHitEntity(result);
        if (!this.level().isClientSide() && this.level() instanceof ServerLevel sl) {
            Entity target = result.getEntity();
            if (target != this.getOwner()) {
                target.hurt(sl.damageSources().thrown(this, this.getOwner()), 2.0F);
                Vec3 vel = this.getDeltaMovement();
                Direction face = Direction.getNearest(-vel.x, -vel.y, -vel.z);
                KineticBarrierManager.deployBarrier(sl, target.blockPosition(), face, result.getLocation(), this.getOwner());
                this.discard();
            }
        }
    }
}
