package com.example.breachable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

/**
 * Wall/ceiling-mounted recon camera (Valkyrie-style).
 * Extends ReconDroneEntity to reuse the camera tablet, cycling, scanning, and HUD,
 * while staying anchored with +-85 deg look angles and ignoring friendly Mute jammers.
 */
public class StickyCamEntity extends ReconDroneEntity {
    private static final EntityDataAccessor<Boolean> DATA_DEFAULT_CAM =
            SynchedEntityData.defineId(StickyCamEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<String> DATA_CAM_NAME =
            SynchedEntityData.defineId(StickyCamEntity.class, EntityDataSerializers.STRING);
    private static final DustParticleOptions DEFAULT_CAM_LED_PARTICLE =
            new DustParticleOptions(new Vector3f(1.0f, 0.22f, 0.16f), 0.42f);
    private static final DustParticleOptions ACTIVE_LED_PARTICLE =
            new DustParticleOptions(new Vector3f(0.15f, 0.85f, 1.0f), 0.42f);

    private BlockPos attachedBlock = BlockPos.ZERO;
    private Direction attachedFace = Direction.UP;
    private double anchorX;
    private double anchorY;
    private double anchorZ;
    private boolean hasAnchor = false;
    private long empDisabledUntil = 0L;

    public StickyCamEntity(EntityType<? extends StickyCamEntity> type, Level level) {
        super(type, level);
        this.setNoGravity(true);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(DATA_DEFAULT_CAM, false);
        builder.define(DATA_CAM_NAME, "");
    }

    public boolean isDefaultCam() { return this.entityData.get(DATA_DEFAULT_CAM); }
    public String getCamLabel() { return this.entityData.get(DATA_CAM_NAME); }

    public void configureAsDefaultCam(String camName) {
        this.ownerUuid = null;
        this.teamName = "DEF";
        this.entityData.set(DATA_DEFAULT_CAM, true);
        this.entityData.set(DATA_CAM_NAME, camName != null ? camName : "CAM");
        double maxHp = Wave8Config.DEFAULT_CAM_HP.get();
        var attr = this.getAttribute(Attributes.MAX_HEALTH);
        if (attr != null) attr.setBaseValue(maxHp);
        this.setHealth((float) maxHp);
    }

    public static AttributeSupplier.Builder createAttributes() {
        return ReconDroneEntity.createAttributes()
                .add(Attributes.MAX_HEALTH, 2.0);
    }

    public void setAnchor(BlockPos blockPos, Direction face, double x, double y, double z) {
        this.attachedBlock = blockPos.immutable();
        this.attachedFace = face;
        this.anchorX = x;
        this.anchorY = y;
        this.anchorZ = z;
        this.hasAnchor = true;
        this.setNoGravity(true);
        this.setPos(x, y, z);
    }

    public void disableByEmp(long untilTick) {
        this.empDisabledUntil = Math.max(this.empDisabledUntil, untilTick);
        this.setJammed(true);
    }

    @Override
    public void configureOwner(Player owner) {
        super.configureOwner(owner);
        double maxHp = BreachConfig.STICKY_CAM_HEALTH.get();
        var attr = this.getAttribute(Attributes.MAX_HEALTH);
        if (attr != null) attr.setBaseValue(maxHp);
        this.setHealth((float) maxHp);
    }

    @Override
    public void applyControlInput(float forward, float strafe, float yaw, float pitch, boolean jump) {
        if (!isJammed()) {
            float clampedPitch = Mth.clamp(pitch, -85.0f, 85.0f);
            this.setYRot(yaw);
            this.setYHeadRot(yaw);
            this.yBodyRot = yaw;
            this.setXRot(clampedPitch);
        }
    }

    @Override
    public void tick() {
        this.setNoGravity(true);
        this.setDeltaMovement(Vec3.ZERO);
        if (hasAnchor && this.distanceToSqr(anchorX, anchorY, anchorZ) > 0.0001) {
            this.setPos(anchorX, anchorY, anchorZ);
        }
        this.baseTick();

        if (this.level().isClientSide()) return;

        ServerLevel serverLevel = (ServerLevel) this.level();
        tickScanCooldown();

        // Break the camera if its supporting wall/ceiling block is destroyed
        if (hasAnchor && serverLevel.getBlockState(attachedBlock).isAir()) {
            this.hurt(serverLevel.damageSources().generic(), 100.0f);
            return;
        }

        // Deliberately ignore Mute jammers here so defenders never jam their own cams
        long now = serverLevel.getServer().getTickCount();
        boolean empActive = now < empDisabledUntil;
        if (empActive != isJammed()) {
            setJammed(empActive);
        }

        // Faint blue LED while someone is watching live (visual tell for attackers)
        if (isCameraActive() && !empActive && this.tickCount % 6 == 0) {
            serverLevel.sendParticles(isDefaultCam() ? DEFAULT_CAM_LED_PARTICLE : ACTIVE_LED_PARTICLE, getX(), getY() + 0.14, getZ(), 1, 0.02, 0.02, 0.02, 0.0);
        }
    }

    @Override
    protected InteractionResult mobInteract(Player player, InteractionHand hand) {
        if (hand != InteractionHand.MAIN_HAND) return InteractionResult.PASS;
        if (!player.isShiftKeyDown()) return InteractionResult.PASS;
        if (!(this.level() instanceof ServerLevel serverLevel)) return InteractionResult.SUCCESS;

        if (isDefaultCam() || !canPlayerPilot(player)) {
            return InteractionResult.PASS;
        }

        DroneManager.onDroneRemoved(serverLevel, this, false);
        this.discard();

        if (BreachConfig.STICKY_CAM_RETURN_ON_PICKUP.get() && !player.getAbilities().instabuild) {
            ItemStack returned = new ItemStack(Breachable.STICKY_CAM_ITEM.get());
            if (!player.getInventory().add(returned)) {
                player.drop(returned, false);
            }
        }

        serverLevel.playSound(null, this.blockPosition(), SoundEvents.ITEM_PICKUP, SoundSource.PLAYERS, 0.8f, 1.3f);
        return InteractionResult.CONSUME;
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putBoolean("HasAnchor", hasAnchor);
        tag.putLong("AttachBlock", attachedBlock.asLong());
        tag.putByte("AttachFace", (byte) attachedFace.get3DDataValue());
        tag.putDouble("AX", anchorX);
        tag.putDouble("AY", anchorY);
        tag.putDouble("AZ", anchorZ);
        tag.putBoolean("IsDefaultCam", isDefaultCam());
        tag.putString("CamLabel", getCamLabel());
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        hasAnchor = tag.getBoolean("HasAnchor");
        attachedBlock = BlockPos.of(tag.getLong("AttachBlock"));
        attachedFace = Direction.from3DDataValue(tag.getByte("AttachFace"));
        anchorX = tag.getDouble("AX");
        anchorY = tag.getDouble("AY");
        anchorZ = tag.getDouble("AZ");
        this.entityData.set(DATA_DEFAULT_CAM, tag.getBoolean("IsDefaultCam"));
        this.entityData.set(DATA_CAM_NAME, tag.getString("CamLabel"));
    }
}
