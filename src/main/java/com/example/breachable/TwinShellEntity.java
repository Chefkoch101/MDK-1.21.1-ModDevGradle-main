package com.example.breachable;

import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

import java.util.Optional;
import java.util.UUID;

/**
 * Parked backup android (Skopos-style).
 * Extends ReconDroneEntity so it plugs straight into the camera tablet and stays
 * invisible to heartbeat/biological scanners while guarding a fixed angle.
 */
public class TwinShellEntity extends ReconDroneEntity {
    private static final EntityDataAccessor<Optional<UUID>> DATA_OWNER_UUID =
            SynchedEntityData.defineId(TwinShellEntity.class, EntityDataSerializers.OPTIONAL_UUID);
    private static final EntityDataAccessor<Float> DATA_SHIELD_YAW =
            SynchedEntityData.defineId(TwinShellEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Boolean> DATA_EMP_DISABLED =
            SynchedEntityData.defineId(TwinShellEntity.class, EntityDataSerializers.BOOLEAN);

    private static final DustParticleOptions ACTIVE_CAM_LED =
            new DustParticleOptions(new Vector3f(0.15f, 0.85f, 1.0f), 0.55f);

    private long empDisabledUntil = 0L;
    private float storedVanillaHp = 20.0f;
    private boolean hasStoredMedLimbs = false;
    private float[] storedLimbHp = new float[7];

    public TwinShellEntity(EntityType<? extends TwinShellEntity> type, Level level) {
        super(type, level);
        for (EquipmentSlot slot : EquipmentSlot.values()) {
            this.setDropChance(slot, 0.0F);
        }
    }

    public static AttributeSupplier.Builder createAttributes() {
        return ReconDroneEntity.createAttributes()
                .add(Attributes.MAX_HEALTH, 20.0)
                .add(Attributes.KNOCKBACK_RESISTANCE, 1.0);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(DATA_OWNER_UUID, Optional.empty());
        builder.define(DATA_SHIELD_YAW, 0.0f);
        builder.define(DATA_EMP_DISABLED, false);
    }

    @Nullable
    public UUID getSyncedOwnerUuid() {
        return this.entityData.get(DATA_OWNER_UUID).orElse(null);
    }

    /** Fixed horizontal direction the ballistic shield protects (independent of camera pan). */
    public float getShieldYaw() {
        return this.entityData.get(DATA_SHIELD_YAW);
    }

    public void setShieldYaw(float yaw) {
        this.entityData.set(DATA_SHIELD_YAW, yaw);
        this.yBodyRot = yaw;
        this.yBodyRotO = yaw;
    }

    public boolean isEmpDisabled() {
        return this.entityData.get(DATA_EMP_DISABLED);
    }

    public float getStoredVanillaHp() {
        return storedVanillaHp;
    }

    public void setStoredVanillaHp(float hp) {
        this.storedVanillaHp = Math.max(1.0f, hp);
        double maxHp = this.getMaxHealth();
        this.setHealth((float) Mth.clamp(this.storedVanillaHp, 1.0, maxHp));
    }

    public boolean hasStoredMedLimbs() {
        return hasStoredMedLimbs;
    }

    public float[] getStoredLimbHp() {
        return storedLimbHp.clone();
    }

    public void setStoredLimbHp(float[] limbs) {
        if (limbs != null && limbs.length == 7) {
            this.storedLimbHp = limbs.clone();
            this.hasStoredMedLimbs = true;
        }
    }

    public void disableByEmp(long untilTick) {
        this.empDisabledUntil = Math.max(this.empDisabledUntil, untilTick);
        this.entityData.set(DATA_EMP_DISABLED, true);
        this.setJammed(true);
    }

    public void initializeFromOwner(ServerPlayer owner, float facingYaw) {
        super.configureOwner(owner);
        double shellMaxHp = Math.max(4.0, BreachConfig.TWIN_SHELL_HEALTH.get());
        var attr = this.getAttribute(Attributes.MAX_HEALTH);
        if (attr != null) attr.setBaseValue(shellMaxHp);
        this.setHealth((float) shellMaxHp);

        this.entityData.set(DATA_OWNER_UUID, Optional.of(owner.getUUID()));
        this.setCustomName(null);
        this.setCustomNameVisible(false);

        // Fresh backup shell starts at full health (both vanilla and MedSystem limbs)
        this.storedVanillaHp = owner.getMaxHealth();
        MedSystemCompat.LimbSnapshot snap = MedSystemCompat.readLimbs(owner);
        if (snap.hasMedSystem()) {
            this.storedLimbHp = snap.limbMax().clone();
            this.hasStoredMedLimbs = true;
        }

        anchorAt(this.getX(), this.getY(), this.getZ(), facingYaw);
        copyAppearanceFrom(owner);
    }

    public void anchorAt(double x, double y, double z, float yaw) {
        this.setPos(x, y, z);
        this.setDeltaMovement(Vec3.ZERO);
        this.setShieldYaw(yaw);
        this.setYRot(yaw);
        this.yRotO = yaw;
        this.setYHeadRot(yaw);
        this.yHeadRotO = yaw;
        this.setXRot(0.0f);
        this.xRotO = 0.0f;
    }

    public void copyAppearanceFrom(ServerPlayer owner) {
        for (EquipmentSlot slot : new EquipmentSlot[]{
                EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET
        }) {
            this.setItemSlot(slot, owner.getItemBySlot(slot).copy());
            this.setDropChance(slot, 0.0F);
        }

        ItemStack display = pickDisplayWeapon(owner);
        this.setItemSlot(EquipmentSlot.MAINHAND, display);
        this.setDropChance(EquipmentSlot.MAINHAND, 0.0F);
        this.setItemSlot(EquipmentSlot.OFFHAND, ItemStack.EMPTY);
        this.setDropChance(EquipmentSlot.OFFHAND, 0.0F);
    }

    private static ItemStack pickDisplayWeapon(ServerPlayer owner) {
        ItemStack main = owner.getMainHandItem();
        if (!main.isEmpty() && !(main.getItem() instanceof TwinShellControllerItem) && !(main.getItem() instanceof MatchTabletItem)) {
            return main.copy();
        }
        for (int i = 0; i < 9; i++) {
            ItemStack st = owner.getInventory().items.get(i);
            if (!st.isEmpty() && !(st.getItem() instanceof TwinShellControllerItem) && !(st.getItem() instanceof MatchTabletItem)) {
                return st.copy();
            }
        }
        return ItemStack.EMPTY;
    }

    @Override
    public void applyControlInput(float forward, float strafe, float yaw, float pitch, boolean jump) {
        if (!isJammed()) {
            // Let the camera pan freely without rotating the parked ballistic shield
            float clampedPitch = Mth.clamp(pitch, -85.0f, 85.0f);
            this.setYRot(yaw);
            this.setYHeadRot(yaw);
            this.setXRot(clampedPitch);
            this.yBodyRot = getShieldYaw();
        }
    }

    @Override
    protected void tickDroneLogic() {
        // Keep the shell planted firmly on the floor while letting gravity settle slabs/stairs
        Vec3 vel = this.getDeltaMovement();
        this.setDeltaMovement(0.0, Math.min(0.0, vel.y), 0.0);
        this.yBodyRot = getShieldYaw();

        if (this.level().isClientSide()) return;

        ServerLevel serverLevel = (ServerLevel) this.level();
        tickScanCooldown();

        // Defenders' own Mute jammers do not jam the shell camera; only EMP disables it
        long now = serverLevel.getServer().getTickCount();
        boolean empActive = now < empDisabledUntil;
        if (empActive != isEmpDisabled()) {
            this.entityData.set(DATA_EMP_DISABLED, empActive);
        }
        if (empActive != isJammed()) {
            setJammed(empActive);
        }

        if (empActive && this.tickCount % 5 == 0) {
            serverLevel.sendParticles(ParticleTypes.ELECTRIC_SPARK, getX(), getY() + 1.0, getZ(), 4, 0.3, 0.5, 0.3, 0.08);
        } else if (isCameraActive() && this.tickCount % 6 == 0) {
            serverLevel.sendParticles(ACTIVE_CAM_LED, getX(), getY() + 1.65, getZ(), 1, 0.03, 0.03, 0.03, 0.0);
        }
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (this.level().isClientSide() || amount <= 0.0f) return false;
        if (source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) {
            return super.hurt(source, amount);
        }

        // Front ballistic glass blocks direct bullets/melee; explosions and EMP bypass it
        if (!isEmpDisabled() && !source.is(DamageTypeTags.IS_EXPLOSION)) {
            Vec3 attackPos = source.getSourcePosition();
            if (attackPos == null && source.getEntity() != null) {
                attackPos = source.getEntity().getEyePosition();
            }
            if (attackPos != null) {
                Vec3 shieldForward = Vec3.directionFromRotation(0.0f, getShieldYaw()).normalize();
                Vec3 toAttacker = attackPos.subtract(this.position()).multiply(1.0, 0.0, 1.0);
                if (toAttacker.lengthSqr() > 1.0E-6) {
                    double dot = shieldForward.dot(toAttacker.normalize());
                    if (dot > BreachConfig.TWIN_SHELL_SHIELD_DOT.get()) {
                        if (this.level() instanceof ServerLevel sl) {
                            Vec3 sparkPos = this.position().add(shieldForward.scale(0.58)).add(0, 1.15, 0);
                            sl.sendParticles(ParticleTypes.ELECTRIC_SPARK, sparkPos.x, sparkPos.y, sparkPos.z, 8, 0.15, 0.25, 0.15, 0.12);
                            sl.playSound(null, this.blockPosition(), SoundEvents.SHIELD_BLOCK, SoundSource.PLAYERS, 0.85f, 1.35f);
                        }
                        return false;
                    }
                }
            }
        }

        float prevHp = this.getHealth();
        boolean damaged = super.hurt(source, amount);
        if (damaged && this.isAlive()) {
            // Propagate damage taken while parked into the stored HP pool for the next swap
            float ratio = prevHp > 0.0f ? (this.getHealth() / prevHp) : 0.0f;
            this.storedVanillaHp = Math.max(1.0f, this.storedVanillaHp * ratio);
            if (this.hasStoredMedLimbs) {
                for (int i = 0; i < storedLimbHp.length; i++) {
                    // Keep head/chest above zero while shell is still alive
                    float floor = (i == 0 || i == 1) ? 1.0f : 0.0f;
                    storedLimbHp[i] = Math.max(floor, storedLimbHp[i] * ratio);
                }
            }
        }
        return damaged;
    }

    @Override
    public void die(DamageSource source) {
        if (this.level() instanceof ServerLevel sl) {
            TwinShellManager.onShellDestroyed(sl, this);
        }
        super.die(source);
    }

    @Override
    protected InteractionResult mobInteract(Player player, InteractionHand hand) {
        if (hand != InteractionHand.MAIN_HAND || !player.isShiftKeyDown()) return InteractionResult.PASS;
        if (!BreachConfig.TWIN_SHELL_ALLOW_RECALL.get()) return InteractionResult.PASS;
        if (!(this.level() instanceof ServerLevel sl)) return InteractionResult.SUCCESS;
        if (ownerUuid == null || !ownerUuid.equals(player.getUUID())) return InteractionResult.PASS;

        TwinShellManager.recallShell(sl, this);
        sl.playSound(null, this.blockPosition(), SoundEvents.ITEM_PICKUP, SoundSource.PLAYERS, 0.8f, 1.2f);
        return InteractionResult.CONSUME;
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putFloat("ShieldYaw", getShieldYaw());
        tag.putFloat("StoredVanillaHp", storedVanillaHp);
        tag.putBoolean("HasMedLimbs", hasStoredMedLimbs);
        if (hasStoredMedLimbs) {
            for (int i = 0; i < 7; i++) {
                tag.putFloat("LimbHp_" + i, storedLimbHp[i]);
            }
        }
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        setShieldYaw(tag.getFloat("ShieldYaw"));
        storedVanillaHp = tag.contains("StoredVanillaHp") ? tag.getFloat("StoredVanillaHp") : 20.0f;
        hasStoredMedLimbs = tag.getBoolean("HasMedLimbs");
        if (hasStoredMedLimbs) {
            for (int i = 0; i < 7; i++) {
                storedLimbHp[i] = tag.getFloat("LimbHp_" + i);
            }
        }
        if (ownerUuid != null) {
            this.entityData.set(DATA_OWNER_UUID, Optional.of(ownerUuid));
        }
    }
}
