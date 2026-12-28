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
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

import java.util.UUID;

/**
 * Flying 3D DeathMARK micro-drone that hovers above a hunted Defender during Deimos's active hunt.
 * Visual & audio presence cue (sparks & turns dim when suppressed by a Mute Jammer).
 */
public class DeathmarkDroneEntity extends Entity {
    private static final EntityDataAccessor<Boolean> DATA_LOCKED =
            SynchedEntityData.defineId(DeathmarkDroneEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Boolean> DATA_JAMMED =
            SynchedEntityData.defineId(DeathmarkDroneEntity.class, EntityDataSerializers.BOOLEAN);
    private static final DustParticleOptions RED_SCAN =
            new DustParticleOptions(new Vector3f(1.0f, 0.14f, 0.18f), 0.45f);

    @Nullable private UUID hunterUuid;
    @Nullable private UUID targetUuid;

    public DeathmarkDroneEntity(EntityType<?> type, Level level) {
        super(type, level);
        this.noPhysics = true;
    }

    public void initHunt(UUID hunterUuid, UUID targetUuid) {
        this.hunterUuid = hunterUuid;
        this.targetUuid = targetUuid;
    }

    public boolean isLocked() { return this.entityData.get(DATA_LOCKED); }
    public boolean isJammed() { return this.entityData.get(DATA_JAMMED); }

    public void setStatus(boolean locked, boolean jammed) {
        if (this.entityData.get(DATA_LOCKED) != locked) this.entityData.set(DATA_LOCKED, locked);
        if (this.entityData.get(DATA_JAMMED) != jammed) this.entityData.set(DATA_JAMMED, jammed);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(DATA_LOCKED, false);
        builder.define(DATA_JAMMED, false);
    }

    @Override
    public boolean isPickable() {
        return false;
    }

    @Override
    public void tick() {
        super.tick();
        if (this.level().isClientSide() || !(this.level() instanceof ServerLevel sl)) return;

        if (hunterUuid == null || targetUuid == null || !DeimosManager.isHuntMatching(hunterUuid, targetUuid)) {
            this.discard();
            return;
        }

        LivingEntity target = DeimosManager.resolveLivingTarget(sl, targetUuid);
        if (target == null || !target.isAlive() || target.isSpectator()) {
            this.discard();
            return;
        }

        // Hover smoothly ~1.45 blocks above target with slight orbital drift
        double angle = this.tickCount * 0.08;
        double desiredX = target.getX() + Math.cos(angle) * 0.45;
        double desiredY = target.getY() + target.getBbHeight() + 0.85 + Math.sin(this.tickCount * 0.14) * 0.08;
        double desiredZ = target.getZ() + Math.sin(angle) * 0.45;

        double nx = Mth.lerp(0.28, this.getX(), desiredX);
        double ny = Mth.lerp(0.28, this.getY(), desiredY);
        double nz = Mth.lerp(0.28, this.getZ(), desiredZ);
        this.setPos(nx, ny, nz);
        this.setYRot((this.getYRot() + 8.0F) % 360.0F);

        if (isJammed()) {
            if (this.tickCount % 6 == 0) {
                sl.sendParticles(ParticleTypes.ELECTRIC_SPARK, nx, ny, nz, 3, 0.14, 0.08, 0.14, 0.06);
            }
        } else {
            if (this.tickCount % 8 == 0) {
                sl.sendParticles(RED_SCAN, nx, ny - 0.15, nz, 2, 0.08, 0.06, 0.08, 0.0);
            }
            if (this.tickCount % 18 == 0) {
                sl.playSound(null, this.blockPosition(), SoundEvents.BEE_LOOP, SoundSource.NEUTRAL, 0.14f, 1.85f);
            }
        }
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        if (tag.hasUUID("Hunter")) hunterUuid = tag.getUUID("Hunter");
        if (tag.hasUUID("Target")) targetUuid = tag.getUUID("Target");
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        if (hunterUuid != null) tag.putUUID("Hunter", hunterUuid);
        if (targetUuid != null) tag.putUUID("Target", targetUuid);
    }
}
