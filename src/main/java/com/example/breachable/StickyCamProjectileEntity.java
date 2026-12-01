package com.example.breachable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.ThrowableItemProjectile;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/** Thrown camera projectile that spawns an anchored StickyCamEntity on impact. */
public class StickyCamProjectileEntity extends ThrowableItemProjectile {
    public StickyCamProjectileEntity(EntityType<? extends StickyCamProjectileEntity> type, Level level) {
        super(type, level);
    }

    public StickyCamProjectileEntity(Level level, LivingEntity shooter) {
        super(Breachable.STICKY_CAM_PROJECTILE_ENTITY.get(), shooter, level);
    }

    @Override
    protected Item getDefaultItem() {
        return Breachable.STICKY_CAM_ITEM.get();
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

        StickyCamEntity cam = Breachable.STICKY_CAM_ENTITY.get().create(serverLevel);
        if (cam != null) {
            Vec3 hitLoc = result.getLocation();
            Vec3 offset = Vec3.atLowerCornerOf(face.getNormal()).scale(0.16);
            double cx = hitLoc.x + offset.x;
            double cy = hitLoc.y + offset.y - 0.12;
            double cz = hitLoc.z + offset.z;

            // Orient camera away from the attached surface (angled slightly down on ceilings)
            float yaw = face.getAxis().isHorizontal() ? face.toYRot() : (this.getOwner() != null ? this.getOwner().getYRot() : 0.0f);
            float pitch = face == Direction.DOWN ? 35.0f : (face == Direction.UP ? -25.0f : 10.0f);

            cam.moveTo(cx, cy, cz, yaw, pitch);
            cam.setYHeadRot(yaw);
            cam.setAnchor(hitPos, face, cx, cy, cz);

            if (this.getOwner() instanceof ServerPlayer sp) {
                DroneManager.enforceMaxStickyCams(serverLevel, sp.getUUID());
                cam.configureOwner(sp);
                sp.displayClientMessage(Component.translatable("msg.breachable.sticky_cam_deployed"), true);
            }

            serverLevel.addFreshEntity(cam);
            serverLevel.playSound(null, hitPos, SoundEvents.IRON_TRAPDOOR_CLOSE, SoundSource.BLOCKS, 0.7f, 1.55f);
            serverLevel.playSound(null, hitPos, SoundEvents.TRIPWIRE_CLICK_ON, SoundSource.BLOCKS, 0.65f, 1.9f);
        }

        this.discard();
    }
}
