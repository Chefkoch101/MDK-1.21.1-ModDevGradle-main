package com.example.breachable;

import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.ThrowableItemProjectile;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;

/** Fast impact grenade that detonates on contact to blow clean rotation holes. */
public class ImpactGrenadeEntity extends ThrowableItemProjectile {
    public ImpactGrenadeEntity(EntityType<? extends ImpactGrenadeEntity> type, Level level) {
        super(type, level);
    }

    public ImpactGrenadeEntity(Level level, LivingEntity shooter) {
        super(Breachable.IMPACT_GRENADE_ENTITY.get(), shooter, level);
    }

    @Override
    protected Item getDefaultItem() {
        return Breachable.IMPACT_GRENADE_ITEM.get();
    }

    @Override
    public void tick() {
        super.tick();
        if (this.level() instanceof ServerLevel serverLevel && this.tickCount % 2 == 0) {
            serverLevel.sendParticles(ParticleTypes.SMOKE, getX(), getY(), getZ(), 1, 0.02, 0.02, 0.02, 0.01);
        }
        if (!this.level().isClientSide() && this.tickCount >= 100 && this.level() instanceof ServerLevel serverLevel) {
            ImpactGrenadeManager.detonateImpact(serverLevel, position(), getOwner());
            this.discard();
        }
    }

    @Override
    protected void onHitBlock(BlockHitResult result) {
        if (this.level() instanceof ServerLevel serverLevel) {
            // Offset slightly into the hit surface for a clean circular pass-through hole
            Vec3 inward = Vec3.atLowerCornerOf(result.getDirection().getOpposite().getNormal()).scale(0.18);
            ImpactGrenadeManager.detonateImpact(serverLevel, result.getLocation().add(inward), getOwner());
        }
        this.discard();
    }

    @Override
    protected void onHitEntity(EntityHitResult result) {
        if (this.level() instanceof ServerLevel serverLevel) {
            ImpactGrenadeManager.detonateImpact(serverLevel, result.getLocation(), getOwner());
        }
        this.discard();
    }
}