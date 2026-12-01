package com.example.breachable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.ThrowableItemProjectile;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/** Sticky gas canister entity that adheres to surfaces until detonated or shot. */
public class GasCanisterEntity extends ThrowableItemProjectile {
    private boolean stuck = false;
    private BlockPos attachedBlock = BlockPos.ZERO;
    private double stuckX;
    private double stuckY;
    private double stuckZ;
    @Nullable
    private UUID ownerUuid;
    private String teamName = "";
    private long placedTick = 0L;

    public GasCanisterEntity(EntityType<? extends GasCanisterEntity> type, Level level) {
        super(type, level);
    }

    public GasCanisterEntity(Level level, LivingEntity shooter) {
        super(Breachable.GAS_CANISTER_ENTITY.get(), shooter, level);
        this.ownerUuid = shooter.getUUID();
        this.teamName = shooter.getTeam() != null ? shooter.getTeam().getName() : "";
        if (level instanceof ServerLevel sl) {
            this.placedTick = sl.getServer().getTickCount();
        }
    }

    @Override
    protected Item getDefaultItem() {
        return Breachable.GAS_CANISTER_ITEM.get();
    }

    public boolean isStuck() { return stuck; }
    @Nullable public UUID getOwnerUuid() { return ownerUuid; }
    public String getTeamName() { return teamName; }
    public long getPlacedTick() { return placedTick; }

    @Override
    public boolean isPickable() {
        return true;
    }

    @Override
    public float getPickRadius() {
        return 0.25f;
    }

    @Override
    public void tick() {
        if (stuck) {
            this.setNoGravity(true);
            this.setDeltaMovement(Vec3.ZERO);
            this.setPos(stuckX, stuckY, stuckZ);
            this.baseTick();
            if (!this.level().isClientSide()) {
                ServerLevel sl = (ServerLevel) this.level();
                if (sl.getBlockState(attachedBlock).isAir()) {
                    destroyHarmlessly(sl);
                }
            }
            return;
        }
        super.tick();
    }

    @Override
    protected void onHitBlock(BlockHitResult result) {
        if (stuck) return;
        Direction face = result.getDirection();
        Vec3 loc = result.getLocation().add(Vec3.atLowerCornerOf(face.getNormal()).scale(0.10));
        this.stuck = true;
        this.attachedBlock = result.getBlockPos().immutable();
        this.stuckX = loc.x;
        this.stuckY = loc.y;
        this.stuckZ = loc.z;
        this.setPos(stuckX, stuckY, stuckZ);
        this.setDeltaMovement(Vec3.ZERO);
        this.setNoGravity(true);

        if (!this.level().isClientSide()) {
            this.level().playSound(null, attachedBlock, SoundEvents.IRON_TRAPDOOR_CLOSE, SoundSource.BLOCKS, 0.75f, 1.35f);
            this.level().playSound(null, attachedBlock, SoundEvents.TRIPWIRE_CLICK_ON, SoundSource.BLOCKS, 0.55f, 1.8f);
        }
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (this.level().isClientSide() || this.isRemoved()) return false;
        destroyHarmlessly((ServerLevel) this.level());
        return true;
    }

    @Override
    public InteractionResult interact(Player player, InteractionHand hand) {
        if (hand != InteractionHand.MAIN_HAND || !player.isShiftKeyDown()) return InteractionResult.PASS;
        if (!(this.level() instanceof ServerLevel serverLevel)) return InteractionResult.SUCCESS;

        boolean canPickup = player.getAbilities().instabuild
                || (ownerUuid != null && ownerUuid.equals(player.getUUID()))
                || (!teamName.isEmpty() && player.getTeam() != null && teamName.equals(player.getTeam().getName()));
        if (!canPickup) return InteractionResult.PASS;

        this.discard();
        if (BreachConfig.GAS_RETURN_ON_PICKUP.get() && !player.getAbilities().instabuild) {
            ItemStack ret = new ItemStack(Breachable.GAS_CANISTER_ITEM.get());
            if (!player.getInventory().add(ret)) {
                player.drop(ret, false);
            }
        }
        serverLevel.playSound(null, this.blockPosition(), SoundEvents.ITEM_PICKUP, SoundSource.PLAYERS, 0.75f, 1.25f);
        return InteractionResult.CONSUME;
    }

    public void destroyHarmlessly(ServerLevel level) {
        if (this.isRemoved()) return;
        level.sendParticles(ParticleTypes.ELECTRIC_SPARK, getX(), getY() + 0.1, getZ(), 12, 0.15, 0.15, 0.15, 0.16);
        level.sendParticles(ParticleTypes.SMOKE, getX(), getY() + 0.1, getZ(), 6, 0.12, 0.12, 0.12, 0.03);
        level.playSound(null, this.blockPosition(), SoundEvents.ITEM_BREAK, SoundSource.BLOCKS, 0.85f, 1.15f);
        this.discard();
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putBoolean("Stuck", stuck);
        tag.putLong("AttachBlock", attachedBlock.asLong());
        tag.putDouble("SX", stuckX);
        tag.putDouble("SY", stuckY);
        tag.putDouble("SZ", stuckZ);
        if (ownerUuid != null) tag.putUUID("GasOwner", ownerUuid);
        if (!teamName.isEmpty()) tag.putString("GasTeam", teamName);
        tag.putLong("PlacedTick", placedTick);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        stuck = tag.getBoolean("Stuck");
        attachedBlock = BlockPos.of(tag.getLong("AttachBlock"));
        stuckX = tag.getDouble("SX");
        stuckY = tag.getDouble("SY");
        stuckZ = tag.getDouble("SZ");
        ownerUuid = tag.hasUUID("GasOwner") ? tag.getUUID("GasOwner") : null;
        teamName = tag.getString("GasTeam");
        placedTick = tag.getLong("PlacedTick");
        if (stuck) this.setNoGravity(true);
    }
}
