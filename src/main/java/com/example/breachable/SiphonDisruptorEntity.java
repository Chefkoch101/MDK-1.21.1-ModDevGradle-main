package com.example.breachable;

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
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

public class SiphonDisruptorEntity extends Entity {
    private static final EntityDataAccessor<Boolean> DATA_DISABLED =
            SynchedEntityData.defineId(SiphonDisruptorEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Boolean> DATA_DRAINING =
            SynchedEntityData.defineId(SiphonDisruptorEntity.class, EntityDataSerializers.BOOLEAN);

    @Nullable
    private UUID ownerUuid;
    private String teamName = "";
    private float health = 12.0F;
    private long empDisabledUntilTick = 0L;

    public SiphonDisruptorEntity(EntityType<?> type, Level level) {
        super(type, level);
        this.blocksBuilding = true;
        this.health = Wave8Config.SIPHON_HEALTH.get().floatValue();
    }

    public void initOwner(UUID ownerUuid, String teamName) {
        this.ownerUuid = ownerUuid;
        this.teamName = teamName != null ? teamName : "";
    }

    @Nullable public UUID getOwnerUuid() { return ownerUuid; }
    public String getTeamName() { return teamName; }
    public boolean isVisuallyDisabled() { return this.entityData.get(DATA_DISABLED); }
    public boolean isDraining() { return this.entityData.get(DATA_DRAINING); }

    public void setDraining(boolean draining) {
        if (this.entityData.get(DATA_DRAINING) != draining) {
            this.entityData.set(DATA_DRAINING, draining);
        }
    }

    public boolean isEmpDisabled(long serverTick) {
        return serverTick < empDisabledUntilTick;
    }

    public void disableByEmp(long untilTick) {
        this.empDisabledUntilTick = Math.max(this.empDisabledUntilTick, untilTick);
        this.entityData.set(DATA_DISABLED, true);
        this.entityData.set(DATA_DRAINING, false);
    }

    public Vec3 getEmitterPos() {
        return this.position().add(0.0, 0.56, 0.0);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(DATA_DISABLED, false);
        builder.define(DATA_DRAINING, false);
    }

    @Override
    public boolean isPickable() {
        return true;
    }

    @Override
    public void tick() {
        super.tick();
        if (this.level().isClientSide() || !(this.level() instanceof ServerLevel sl)) return;

        long now = sl.getServer().getTickCount();
        boolean disabled = now < empDisabledUntilTick;
        if (this.entityData.get(DATA_DISABLED) != disabled) {
            this.entityData.set(DATA_DISABLED, disabled);
        }

        if (disabled) {
            if (now % 10 == 0) {
                sl.sendParticles(ParticleTypes.SMOKE, getX(), getY() + 0.55, getZ(), 2, 0.12, 0.12, 0.12, 0.01);
            }
            return;
        }

        // LOUD acoustic hum/pulse audible across rooms & through walls!
        int pulseInterval = Math.max(6, Wave8Config.SIPHON_ACOUSTIC_PULSE_INTERVAL_TICKS.get());
        float pulseVol = Wave8Config.SIPHON_ACOUSTIC_PULSE_VOLUME.get().floatValue();
        if (pulseVol > 0.0f && now % pulseInterval == 0) {
            sl.playSound(null, blockPosition(), SoundEvents.BEACON_AMBIENT, SoundSource.BLOCKS, pulseVol, 0.65f);
            sl.playSound(null, blockPosition(), SoundEvents.NOTE_BLOCK_BASS.value(), SoundSource.BLOCKS, pulseVol * 0.92f, 0.52f);
            sl.playSound(null, blockPosition(), SoundEvents.PISTON_EXTEND, SoundSource.BLOCKS, pulseVol * 0.42f, 1.65f);
            sl.sendParticles(ParticleTypes.WITCH, getX(), getY() + 0.58, getZ(), 4, 0.18, 0.14, 0.18, 0.02);
        }
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (this.isInvulnerableTo(source) || this.level().isClientSide()) return false;
        this.health -= amount;
        ServerLevel sl = (ServerLevel) this.level();
        sl.sendParticles(ParticleTypes.ELECTRIC_SPARK, getX(), getY() + 0.45, getZ(), 10, 0.2, 0.2, 0.2, 0.22);
        if (this.health <= 0.0F) {
            destroyDisruptor(sl, false);
        } else {
            sl.playSound(null, blockPosition(), SoundEvents.ANVIL_LAND, SoundSource.BLOCKS, 0.55f, 1.5f);
        }
        return true;
    }

    @Override
    public InteractionResult interact(Player player, InteractionHand hand) {
        if (hand != InteractionHand.MAIN_HAND || !player.isShiftKeyDown() || !Wave8Config.SIPHON_ALLOW_OWNER_PICKUP.get()) return InteractionResult.PASS;
        if (this.level().isClientSide()) return InteractionResult.SUCCESS;
        if (ownerUuid != null && !ownerUuid.equals(player.getUUID()) && !player.getAbilities().instabuild) {
            return InteractionResult.PASS;
        }
        destroyDisruptor((ServerLevel) this.level(), true);
        if (!player.getAbilities().instabuild) {
            ItemStack ret = new ItemStack(Breachable.SIPHON_DISRUPTOR_ITEM.get());
            if (!player.getInventory().add(ret)) {
                player.drop(ret, false);
            }
        }
        return InteractionResult.CONSUME;
    }

    public void destroyDisruptor(ServerLevel level, boolean silentPickup) {
        if (!silentPickup) {
            level.sendParticles(ParticleTypes.ELECTRIC_SPARK, getX(), getY() + 0.45, getZ(), 24, 0.28, 0.28, 0.28, 0.25);
            level.sendParticles(ParticleTypes.SMOKE, getX(), getY() + 0.45, getZ(), 10, 0.2, 0.2, 0.2, 0.04);
            level.playSound(null, blockPosition(), SoundEvents.BEACON_DEACTIVATE, SoundSource.BLOCKS, 1.0f, 0.7f);
            level.playSound(null, blockPosition(), SoundEvents.ITEM_BREAK, SoundSource.BLOCKS, 0.9f, 0.9f);
        } else {
            level.playSound(null, blockPosition(), SoundEvents.IRON_TRAPDOOR_OPEN, SoundSource.BLOCKS, 0.7f, 1.2f);
        }
        this.discard();
        GadgetLaserSyncPayload.broadcastLevel(level);
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        if (tag.hasUUID("Owner")) this.ownerUuid = tag.getUUID("Owner");
        this.teamName = tag.getString("Team");
        this.health = tag.contains("Health") ? tag.getFloat("Health") : 12.0F;
        this.empDisabledUntilTick = tag.getLong("EmpUntil");
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        if (this.ownerUuid != null) tag.putUUID("Owner", this.ownerUuid);
        tag.putString("Team", this.teamName);
        tag.putFloat("Health", this.health);
        tag.putLong("EmpUntil", this.empDisabledUntilTick);
    }
}
