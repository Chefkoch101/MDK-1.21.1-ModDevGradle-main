package com.example.breachable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.ThrowableItemProjectile;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.UUID;

/** Launched Pest Bot projectile: hacks enemy Recon/Demo drones on direct hit or anchors onto surfaces. */
public class PestProjectileEntity extends ThrowableItemProjectile {
    public PestProjectileEntity(EntityType<? extends PestProjectileEntity> type, Level level) {
        super(type, level);
    }

    public PestProjectileEntity(Level level, LivingEntity shooter) {
        super(Breachable.PEST_PROJECTILE_ENTITY.get(), shooter, level);
    }

    @Override
    protected Item getDefaultItem() {
        return Breachable.PEST_LAUNCHER_ITEM.get();
    }

    @Override
    protected double getDefaultGravity() {
        return 0.025;
    }

    @Override
    protected void onHitEntity(EntityHitResult result) {
        if (this.level().isClientSide()) {
            this.discard();
            return;
        }
        ServerLevel serverLevel = (ServerLevel) this.level();
        Entity hit = result.getEntity();

        if (hit instanceof ReconDroneEntity drone) {
            UUID ownerUuid = this.getOwner() != null ? this.getOwner().getUUID() : null;
            String ownerTeam = PestManager.resolvePlayerTeamTag(this.getOwner());
            if (PestManager.canHackDrone(ownerUuid, ownerTeam, drone)) {
                PestManager.hackDrone(serverLevel, ownerUuid, ownerTeam, this.position(), drone);
                this.discard();
                return;
            }
        }

        // Bounced off non-drone entity: drop harmlessly as sparks
        serverLevel.sendParticles(ParticleTypes.ELECTRIC_SPARK, getX(), getY(), getZ(), 10, 0.15, 0.15, 0.15, 0.12);
        serverLevel.playSound(null, this.blockPosition(), SoundEvents.IRON_TRAPDOOR_CLOSE, SoundSource.BLOCKS, 0.55f, 1.7f);
        this.discard();
    }

    @Override
    protected void onHitBlock(BlockHitResult result) {
        if (this.level().isClientSide()) {
            this.discard();
            return;
        }

        ServerLevel serverLevel = (ServerLevel) this.level();
        BlockPos hitPos = result.getBlockPos();
        Direction face = result.getDirection();
        Vec3 hitLoc = result.getLocation();

        PestBotEntity pest = Breachable.PEST_BOT_ENTITY.get().create(serverLevel);
        if (pest != null) {
            Vec3 normal = Vec3.atLowerCornerOf(face.getNormal());
            double px = hitLoc.x + normal.x * 0.08;
            double py = hitLoc.y + normal.y * 0.08 - (face == Direction.DOWN ? 0.18 : 0.0);
            double pz = hitLoc.z + normal.z * 0.08;

            float yaw = face.getAxis().isHorizontal()
                    ? face.toYRot()
                    : (this.getOwner() != null ? this.getOwner().getYRot() : 0.0f);

            pest.setPos(px, py, pz);
            pest.setYRot(yaw);
            pest.setAttachment(hitPos, face);

            if (this.getOwner() instanceof ServerPlayer sp) {
                PestManager.enforceMaxPests(serverLevel, sp.getUUID());
                String team = PestManager.resolvePlayerTeamTag(sp);
                pest.initOwner(sp.getUUID(), team);
                sp.displayClientMessage(Component.translatable("msg.breachable.pest_deployed"), true);
            }

            serverLevel.addFreshEntity(pest);
            serverLevel.sendParticles(ParticleTypes.ELECTRIC_SPARK, px, py + 0.08, pz, 8, 0.12, 0.08, 0.12, 0.08);
            serverLevel.playSound(null, hitPos, SoundEvents.IRON_TRAPDOOR_CLOSE, SoundSource.BLOCKS, 0.7f, 1.65f);
            serverLevel.playSound(null, hitPos, SoundEvents.TRIPWIRE_CLICK_ON, SoundSource.BLOCKS, 0.65f, 1.95f);
        }

        this.discard();
    }
}
