package com.example.breachable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.ThrowableItemProjectile;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;

import java.util.HashSet;
import java.util.Set;

/** Bouncing sub-grenade launched by a Cluster Charge. */
public class ClusterPuckEntity extends ThrowableItemProjectile {
    private int fuseTicks = 22;
    private int bounces = 0;

    public ClusterPuckEntity(EntityType<? extends ClusterPuckEntity> type, Level level) {
        super(type, level);
    }

    public ClusterPuckEntity(Level level, double x, double y, double z, LivingEntity owner, int fuseTicks) {
        super(Breachable.CLUSTER_PUCK_ENTITY.get(), x, y, z, level);
        this.setOwner(owner);
        this.fuseTicks = Math.max(8, fuseTicks);
    }

    @Override
    protected Item getDefaultItem() {
        return Breachable.CLUSTER_CHARGE_ITEM.get();
    }

    @Override
    protected double getDefaultGravity() {
        return 0.045;
    }

    @Override
    public void tick() {
        super.tick();
        if (this.level().isClientSide()) return;

        ServerLevel serverLevel = (ServerLevel) this.level();
        if (this.tickCount % 2 == 0) {
            serverLevel.sendParticles(ParticleTypes.FLAME, getX(), getY() + 0.05, getZ(), 1, 0.02, 0.02, 0.02, 0.01);
        }

        fuseTicks--;
        if (fuseTicks <= 0) {
            detonate(serverLevel);
        }
    }

    @Override
    protected void onHitBlock(BlockHitResult result) {
        if (this.level().isClientSide()) return;

        Direction face = result.getDirection();
        Vec3 vel = this.getDeltaMovement();
        double damp = 0.52;
        double vx = face.getAxis() == Direction.Axis.X ? -vel.x * damp : vel.x * 0.78;
        double vy = face.getAxis() == Direction.Axis.Y ? -vel.y * damp : vel.y * 0.78;
        double vz = face.getAxis() == Direction.Axis.Z ? -vel.z * damp : vel.z * 0.78;

        // Nudge slightly off the block face to avoid clipping
        Vec3 n = Vec3.atLowerCornerOf(face.getNormal()).scale(0.08);
        this.setPos(result.getLocation().x + n.x, result.getLocation().y + n.y, result.getLocation().z + n.z);

        if (bounces < 3 && (vx * vx + vy * vy + vz * vz) > 0.015) {
            this.setDeltaMovement(vx, vy, vz);
            bounces++;
            this.level().playSound(null, this.blockPosition(), SoundEvents.CHAIN_HIT, SoundSource.NEUTRAL, 0.75f, 1.45f + bounces * 0.1f);
        } else {
            this.setDeltaMovement(Vec3.ZERO);
            this.setNoGravity(true);
        }
    }

    @Override
    protected void onHitEntity(EntityHitResult result) {
        if (this.level().isClientSide()) return;
        if (result.getEntity() == this.getOwner()) return;
        this.setDeltaMovement(this.getDeltaMovement().scale(-0.35));
        this.fuseTicks = Math.min(this.fuseTicks, 4);
    }

    private void detonate(ServerLevel level) {
        Vec3 center = this.position();
        BlockPos blockPos = BlockPos.containing(center);
        Entity owner = this.getOwner();

        level.sendParticles(ParticleTypes.EXPLOSION, center.x, center.y, center.z, 2, 0.25, 0.25, 0.25, 0.0);
        level.sendParticles(ParticleTypes.FLAME, center.x, center.y, center.z, 16, 0.45, 0.35, 0.45, 0.15);
        level.sendParticles(ParticleTypes.LARGE_SMOKE, center.x, center.y, center.z, 10, 0.45, 0.35, 0.45, 0.06);
        level.playSound(null, blockPos, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.BLOCKS, 1.45f, 1.25f);

        float maxDmg = BreachConfig.CLUSTER_PUCK_DAMAGE.get().floatValue();
        double radius = BreachConfig.CLUSTER_PUCK_RADIUS.get();

        // Apply blast damage to players, sticky cams, and drones
        AABB box = new AABB(center, center).inflate(radius);
        for (LivingEntity target : level.getEntitiesOfClass(LivingEntity.class, box)) {
            if (!target.isAlive() || target.isSpectator()) continue;
            double dist = target.position().add(0, target.getBbHeight() * 0.5, 0).distanceTo(center);
            if (dist > radius) continue;
            float falloff = (float) Mth.clamp(1.0 - (dist / (radius + 0.4)), 0.25, 1.0);
            target.hurt(level.damageSources().explosion(owner, owner), maxDmg * falloff);
        }

        // Clear defender utility in blast radius
        BanditManager.onExplosion(level, center, (float) radius);
        MuteManager.onExplosion(level, center, (float) radius);
        ShieldManager.onExplosion(level, center, (float) radius, 3.0f);
        RazorWireManager.onExplosion(level, center, (float) radius);
        EntryTrapManager.onExplosion(level, center, (float) radius);
        BreachChargeManager.onExplosion(level, center, (float) radius);
        GasManager.onExplosion(level, center, (float) radius);

        // Shatter adjacent wooden barricades
        BarricadeData bData = BarricadeData.get(level);
        Set<Integer> toShatter = new HashSet<>();
        for (int dx = -1; dx <= 1; dx++) {
            for (int dy = -1; dy <= 1; dy++) {
                for (int dz = -1; dz <= 1; dz++) {
                    BarricadeData.BarricadeGroup g = bData.getAt(blockPos.offset(dx, dy, dz));
                    if (g != null && !g.armored()) toShatter.add(g.id());
                }
            }
        }
        for (int id : toShatter) {
            BarricadeManager.shatterBarricade(level, bData, id, false);
        }

        // Optional small Chisels & Bits chip damage on soft surfaces
        double carveRadius = BreachConfig.CLUSTER_CARVE_RADIUS.get();
        if (carveRadius > 0.1 && BreachConfig.ENABLE_CHISEL_HOLES.get() && ModList.get().isLoaded("chiselsandbits")) {
            ChiselCompat.applyImpactBreach(level, center, carveRadius, 2.0f, owner);
        }

        this.discard();
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putInt("Fuse", fuseTicks);
        tag.putInt("Bounces", bounces);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        fuseTicks = tag.getInt("Fuse");
        bounces = tag.getInt("Bounces");
    }
}
