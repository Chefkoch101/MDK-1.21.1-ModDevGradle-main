package com.example.breachable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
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
 * Controllable holographic decoy (Iana-style).
 * Mirrors player dimensions, skin, armor, and weapon without firing; invisible to pulse/target scanners.
 * Shatters on any hit, Mute jammer, EMP, or Bandit shock (long cooldown); safe cancel gives short cooldown.
 */
public class HoloDecoyEntity extends ReconDroneEntity {
    private static final EntityDataAccessor<Optional<UUID>> DATA_OWNER_UUID =
            SynchedEntityData.defineId(HoloDecoyEntity.class, EntityDataSerializers.OPTIONAL_UUID);
    private static final EntityDataAccessor<String> DATA_OWNER_NAME =
            SynchedEntityData.defineId(HoloDecoyEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<Integer> DATA_LIFE_LEFT =
            SynchedEntityData.defineId(HoloDecoyEntity.class, EntityDataSerializers.INT);

    private static final DustParticleOptions HOLO_SHATTER =
            new DustParticleOptions(new Vector3f(0.20f, 0.88f, 1.0f), 1.25f);
    private static final DustParticleOptions HOLO_GLITCH =
            new DustParticleOptions(new Vector3f(0.65f, 0.96f, 1.0f), 0.75f);

    private int lifeTicksRemaining = 300;
    private int maxLifeTicks = 300;
    private boolean dissolved = false;

    public HoloDecoyEntity(EntityType<? extends HoloDecoyEntity> type, Level level) {
        super(type, level);
        for (EquipmentSlot slot : EquipmentSlot.values()) {
            this.setDropChance(slot, 0.0F);
        }
    }

    public static AttributeSupplier.Builder createAttributes() {
        return ReconDroneEntity.createAttributes()
                .add(Attributes.MAX_HEALTH, 1.0)
                .add(Attributes.MOVEMENT_SPEED, 0.24)
                .add(Attributes.STEP_HEIGHT, 0.60);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(DATA_OWNER_UUID, Optional.empty());
        builder.define(DATA_OWNER_NAME, "");
        builder.define(DATA_LIFE_LEFT, 300);
    }

    @Nullable
    public UUID getSyncedOwnerUuid() {
        return this.entityData.get(DATA_OWNER_UUID).orElse(null);
    }

    public String getSyncedOwnerName() {
        return this.entityData.get(DATA_OWNER_NAME);
    }

    public int getLifeRemaining() {
        return this.entityData.get(DATA_LIFE_LEFT);
    }

    /** Repurposes the scan bar on the HUD to display remaining decoy duration. */
    @Override
    public float getScanReadyFraction() {
        return Mth.clamp(getLifeRemaining() / (float) Math.max(1, maxLifeTicks), 0.0f, 1.0f);
    }

    /** Configures a purely client-side render-only mirage for The Psychologist's NeuraLink hallucinations. */
    public void configureClientPhantom(
            UUID ownerUuid,
            ItemStack mainHand,
            ItemStack head,
            ItemStack chest,
            ItemStack legs,
            ItemStack feet
    ) {
        this.entityData.set(DATA_OWNER_UUID, Optional.of(ownerUuid));
        this.entityData.set(DATA_OWNER_NAME, "");
        this.setCustomName(null);
        this.setCustomNameVisible(false);
        this.setItemSlot(EquipmentSlot.MAINHAND, mainHand == null ? ItemStack.EMPTY : mainHand.copy());
        this.setItemSlot(EquipmentSlot.HEAD, head == null ? ItemStack.EMPTY : head.copy());
        this.setItemSlot(EquipmentSlot.CHEST, chest == null ? ItemStack.EMPTY : chest.copy());
        this.setItemSlot(EquipmentSlot.LEGS, legs == null ? ItemStack.EMPTY : legs.copy());
        this.setItemSlot(EquipmentSlot.FEET, feet == null ? ItemStack.EMPTY : feet.copy());
    }

    public void initializeFromOwner(ServerPlayer owner) {
        super.configureOwner(owner);
        this.setHealth(1.0F);
        this.entityData.set(DATA_OWNER_UUID, Optional.of(owner.getUUID()));
        this.entityData.set(DATA_OWNER_NAME, owner.getGameProfile().getName());
        this.setCustomName(null);
        this.setCustomNameVisible(false);

        this.maxLifeTicks = Math.max(40, BreachConfig.HOLO_DECOY_DURATION_TICKS.get());
        this.lifeTicksRemaining = this.maxLifeTicks;
        this.entityData.set(DATA_LIFE_LEFT, lifeTicksRemaining);

        // Mirror equipped armor 1:1
        for (EquipmentSlot slot : new EquipmentSlot[]{EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET}) {
            this.setItemSlot(slot, owner.getItemBySlot(slot).copy());
            this.setDropChance(slot, 0.0F);
        }

        // Mirror an actual weapon from the hotbar instead of the projector item itself
        ItemStack displayWeapon = pickDisplayWeapon(owner);
        this.setItemSlot(EquipmentSlot.MAINHAND, displayWeapon);
        this.setDropChance(EquipmentSlot.MAINHAND, 0.0F);

        ItemStack off = owner.getOffhandItem();
        if (!off.isEmpty() && !(off.getItem() instanceof HoloDecoyItem)) {
            this.setItemSlot(EquipmentSlot.OFFHAND, off.copy());
        }
        this.setDropChance(EquipmentSlot.OFFHAND, 0.0F);
    }

    private static ItemStack pickDisplayWeapon(ServerPlayer owner) {
        ItemStack main = owner.getMainHandItem();
        if (!main.isEmpty() && !(main.getItem() instanceof HoloDecoyItem) && !(main.getItem() instanceof MatchTabletItem)) {
            return main.copy();
        }
        for (int i = 0; i < 9; i++) {
            ItemStack st = owner.getInventory().items.get(i);
            if (!st.isEmpty() && !(st.getItem() instanceof HoloDecoyItem) && !(st.getItem() instanceof MatchTabletItem)) {
                return st.copy();
            }
        }
        return ItemStack.EMPTY;
    }

    @Override
    public boolean canPlayerPilot(Player player) {
        return ownerUuid != null && ownerUuid.equals(player.getUUID());
    }

    @Override
    public void applyControlInput(float forward, float strafe, float yaw, float pitch, boolean jump) {
        this.inputForward = Mth.clamp(forward, -1.0f, 1.0f);
        this.inputStrafe = Mth.clamp(strafe, -1.0f, 1.0f);
        this.inputJump = jump;
        this.inputTimeoutTicks = 6;

        float clampedPitch = Mth.clamp(pitch, -85.0f, 85.0f);
        this.setYRot(yaw);
        this.setYHeadRot(yaw);
        this.yBodyRot = yaw;
        this.setXRot(clampedPitch);
    }

    /** Decoys cannot fire or ping targets; strictly visual recon and bait. */
    @Override
    public void triggerScan(ServerPlayer pilot) {
        // Intentionally no scan or attack action; pure visual recon and bait
    }

    @Override
    protected void tickDroneLogic() {
        if (this.level().isClientSide()) return;

        ServerLevel serverLevel = (ServerLevel) this.level();
        if (dissolved) return;

        tickJumpCooldown();

        // Mute jammers shatter the hologram on contact
        if (BreachConfig.HOLO_DECOY_DESTROY_ON_MUTE.get() && MuteManager.isBlockJammed(serverLevel, this.blockPosition())) {
            shatterByEnemy(serverLevel);
            return;
        }

        // Electrified surfaces shatter the hologram immediately
        if (BreachConfig.HOLO_DECOY_DESTROY_ON_BANDIT.get() && this.tickCount % 3 == 0) {
            BlockPos pos = this.blockPosition();
            if (BanditManager.isBlockElectrified(serverLevel, pos)
                    || BanditManager.isBlockElectrified(serverLevel, pos.below())) {
                shatterByEnemy(serverLevel);
                return;
            }
        }

        // Tick down decoy lifetime
        lifeTicksRemaining--;
        this.entityData.set(DATA_LIFE_LEFT, lifeTicksRemaining);
        if (lifeTicksRemaining <= 0) {
            dissolveSafely(serverLevel);
            return;
        }

        // Player-paced walking and jumping (drives normal limb swing animation)
        if (inputTimeoutTicks > 0) {
            inputTimeoutTicks--;
        } else {
            inputForward = 0.0f;
            inputStrafe = 0.0f;
            inputJump = false;
        }

        Vec3 vel = this.getDeltaMovement();
        if (Math.abs(inputForward) > 0.01f || Math.abs(inputStrafe) > 0.01f) {
            double speed = BreachConfig.HOLO_DECOY_SPEED.get();
            float yawRad = this.getYRot() * Mth.DEG_TO_RAD;
            double fwdX = -Mth.sin(yawRad);
            double fwdZ = Mth.cos(yawRad);
            double leftX = Mth.cos(yawRad);
            double leftZ = Mth.sin(yawRad);

            double wishX = fwdX * inputForward + leftX * inputStrafe;
            double wishZ = fwdZ * inputForward + leftZ * inputStrafe;
            double len = Math.sqrt(wishX * wishX + wishZ * wishZ);
            if (len > 1.0) {
                wishX /= len;
                wishZ /= len;
            }

            double accel = this.onGround() ? 0.62 : 0.20;
            vel = new Vec3(Mth.lerp(accel, vel.x, wishX * speed), vel.y, Mth.lerp(accel, vel.z, wishZ * speed));
        } else {
            double drag = this.onGround() ? 0.55 : 0.92;
            vel = new Vec3(vel.x * drag, vel.y, vel.z * drag);
        }

        if (inputJump && this.onGround() && jumpCooldownTicks <= 0) {
            vel = new Vec3(vel.x, 0.42, vel.z);
            this.hasImpulse = true;
            setJumpCooldownTicks(8);
        }
        inputJump = false;

        this.setDeltaMovement(vel);
    }

    /** Holograms are light projections and can never suffocate inside walls or chiseled bits. */
    @Override
    public boolean isInWall() {
        return false;
    }

    /** Any combat/trap hit shatters the hologram immediately; ignores wall suffocation, cramming, drowning & fall damage. */
    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (this.level().isClientSide() || dissolved || amount <= 0.0f) return false;
        if (source.is(DamageTypes.IN_WALL)
                || source.is(DamageTypes.CRAMMING)
                || source.is(DamageTypes.DROWN)
                || source.is(DamageTypes.FALL)) {
            return false;
        }
        shatterByEnemy((ServerLevel) this.level());
        return true;
    }

    @Override
    public void die(DamageSource source) {
        if (this.level() instanceof ServerLevel sl && !dissolved) {
            shatterByEnemy(sl);
        } else {
            this.discard();
        }
    }

    public void shatterByEnemy(ServerLevel level) {
        if (dissolved) return;
        dissolved = true;

        spawnHologramBurst(level, 32);
        level.playSound(null, this.blockPosition(), SoundEvents.BEACON_DEACTIVATE, SoundSource.PLAYERS, 0.95f, 1.75f);
        level.playSound(null, this.blockPosition(), SoundEvents.GLASS_BREAK, SoundSource.PLAYERS, 0.75f, 1.85f);

        DroneManager.onDroneRemoved(level, this, false);
        applyOwnerCooldown(level, true);
        this.discard();
    }

    public void dissolveSafely(ServerLevel level) {
        if (dissolved) return;
        dissolved = true;

        spawnHologramBurst(level, 16);
        level.playSound(null, this.blockPosition(), SoundEvents.BEACON_DEACTIVATE, SoundSource.PLAYERS, 0.55f, 1.55f);

        DroneManager.onDroneRemoved(level, this, false);
        applyOwnerCooldown(level, false);
        this.discard();
    }

    private void applyOwnerCooldown(ServerLevel level, boolean destroyed) {
        if (ownerUuid == null) return;
        ServerPlayer owner = level.getServer().getPlayerList().getPlayer(ownerUuid);
        if (owner == null) return;

        int cd = Math.max(20, destroyed
                ? BreachConfig.HOLO_DECOY_DESTROY_COOLDOWN_TICKS.get()
                : BreachConfig.HOLO_DECOY_CANCEL_COOLDOWN_TICKS.get());
        owner.getCooldowns().addCooldown(Breachable.HOLO_DECOY_ITEM.get(), cd);

        owner.displayClientMessage(
                Component.translatable(destroyed ? "msg.breachable.holo_destroyed" : "msg.breachable.holo_deactivated", cd / 20),
                true
        );
        if (destroyed) {
            owner.playNotifySound(SoundEvents.GLASS_BREAK, SoundSource.PLAYERS, 0.7f, 1.4f);
        }
    }

    private void spawnHologramBurst(ServerLevel level, int count) {
        level.sendParticles(HOLO_SHATTER, getX(), getY() + 0.95, getZ(), count, 0.35, 0.65, 0.35, 0.06);
        level.sendParticles(HOLO_GLITCH, getX(), getY() + 1.0, getZ(), count / 2, 0.3, 0.55, 0.3, 0.08);
        level.sendParticles(ParticleTypes.ELECTRIC_SPARK, getX(), getY() + 0.95, getZ(), count / 2, 0.3, 0.6, 0.3, 0.16);
    }

    @Override
    protected InteractionResult mobInteract(Player player, InteractionHand hand) {
        return InteractionResult.PASS;
    }

    @Override
    protected SoundEvent getHurtSound(DamageSource source) { return SoundEvents.GLASS_BREAK; }

    @Override
    protected SoundEvent getDeathSound() { return SoundEvents.BEACON_DEACTIVATE; }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putInt("HoloLife", lifeTicksRemaining);
        tag.putInt("HoloMaxLife", maxLifeTicks);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        lifeTicksRemaining = tag.getInt("HoloLife");
        maxLifeTicks = Math.max(40, tag.getInt("HoloMaxLife"));
        this.entityData.set(DATA_LIFE_LEFT, lifeTicksRemaining);
    }
}
