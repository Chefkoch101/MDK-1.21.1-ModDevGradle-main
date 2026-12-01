package com.example.breachable;

import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.ThrowableItemProjectile;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

/** Expanding foam projectile that hardens into patch blocks on impact. */
public class FoamBlobEntity extends ThrowableItemProjectile {
    private static final DustParticleOptions FOAM_TRAIL =
            new DustParticleOptions(new Vector3f(0.95f, 0.86f, 0.45f), 1.15f);

    public FoamBlobEntity(EntityType<? extends FoamBlobEntity> type, Level level) {
        super(type, level);
    }

    public FoamBlobEntity(Level level, LivingEntity shooter) {
        super(Breachable.FOAM_BLOB_ENTITY.get(), shooter, level);
    }

    @Override
    protected Item getDefaultItem() {
        return Items.HONEYCOMB;
    }

    @Override
    public void tick() {
        super.tick();
        if (this.level() instanceof ServerLevel serverLevel && this.tickCount % 2 == 0) {
            serverLevel.sendParticles(FOAM_TRAIL, getX(), getY(), getZ(), 2, 0.04, 0.04, 0.04, 0.01);
        }
        if (!this.level().isClientSide() && this.tickCount > 100) {
            this.discard();
        }
    }

    @Override
    protected void onHitBlock(BlockHitResult result) {
        if (this.level() instanceof ServerLevel serverLevel) {
            Vec3 hitPos = result.getLocation();
            Vec3 offset = Vec3.atLowerCornerOf(result.getDirection().getNormal()).scale(0.18);
            FoamManager.deployFoam(serverLevel, hitPos.add(offset), BreachConfig.FOAM_BLOB_RADIUS.get());
        }
        this.discard();
    }

    @Override
    protected void onHitEntity(EntityHitResult result) {
        if (this.level() instanceof ServerLevel serverLevel) {
            Entity target = result.getEntity();
            if (target instanceof LivingEntity living) {
                int slowTicks = BreachConfig.FOAM_ENTITY_SLOW_TICKS.get();
                if (slowTicks > 0) {
                    living.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, slowTicks, 2));
                }
            }
            Vec3 loc = result.getLocation();
            serverLevel.sendParticles(FOAM_TRAIL, loc.x, loc.y, loc.z, 18, 0.35, 0.35, 0.35, 0.06);
            serverLevel.sendParticles(ParticleTypes.CLOUD, loc.x, loc.y, loc.z, 6, 0.2, 0.2, 0.2, 0.04);
            serverLevel.playSound(null, target.blockPosition(), SoundEvents.SLIME_SQUISH, SoundSource.PLAYERS, 1.0f, 0.85f);
        }
        this.discard();
    }
}