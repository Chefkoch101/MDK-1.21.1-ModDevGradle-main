package com.example.breachable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

public final class ShieldManager {
    private ShieldManager() {}

    public static BreachConfig.BlockSpec getShieldSpec() {
        return new BreachConfig.BlockSpec(
                400.0f,
                BreachConfig.SHIELD_BULLET_HARDNESS.get().floatValue()
        );
    }

    public static boolean tryPlaceShield(
            ServerLevel level,
            Player player,
            BlockPos clickedPos,
            Direction clickedFace,
            ItemStack stack
    ) {
        BlockPos bottomPos;
        if (clickedFace == Direction.UP) {
            bottomPos = clickedPos.above();
        } else if (clickedFace.getAxis().isHorizontal()) {
            bottomPos = clickedPos.relative(clickedFace);
        } else {
            return false;
        }

        BlockPos topPos = bottomPos.above();
        BlockPos below = bottomPos.below();

        if (!level.getBlockState(below).isFaceSturdy(level, below, Direction.UP)) return false;
        if (!level.getBlockState(bottomPos).canBeReplaced() || !level.getBlockState(topPos).canBeReplaced()) return false;

        if (isOccupiedByGadget(level, bottomPos) || isOccupiedByGadget(level, topPos)) return false;

        Direction facing = player.getDirection().getOpposite();

        if (BreachConfig.ENABLE_CHISEL_HOLES.get() && ModList.get().isLoaded("chiselsandbits")) {
            ChiselCompat.placeDeployableShieldBlock(level, bottomPos, facing, false);
            ChiselCompat.placeDeployableShieldBlock(level, topPos, facing, true);
        } else {
            level.setBlock(bottomPos, Blocks.IRON_BLOCK.defaultBlockState(), 3);
            level.setBlock(topPos, Blocks.IRON_BARS.defaultBlockState(), 3);
        }

        ShieldData.get(level).registerShield(facing, bottomPos);

        if (!player.getAbilities().instabuild) {
            stack.shrink(1);
        }

        level.playSound(null, bottomPos, SoundEvents.ANVIL_PLACE, SoundSource.BLOCKS, 0.85f, 0.95f);
        level.playSound(null, bottomPos, SoundEvents.IRON_TRAPDOOR_CLOSE, SoundSource.BLOCKS, 0.9f, 0.8f);
        return true;
    }

    /** Pick up with Shift + Right-Click. */
    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        if (event.getHand() != InteractionHand.MAIN_HAND) return;
        Player player = event.getEntity();
        if (!player.isShiftKeyDown()) return;
        if (!(event.getLevel() instanceof ServerLevel level)) return;

        ShieldData.PlacedShield shield = ShieldData.get(level).getAt(event.getPos());
        if (shield == null) return;

        destroyShield(level, shield.id(), true);

        if (BreachConfig.SHIELD_RETURN_ON_PICKUP.get() && !player.getAbilities().instabuild) {
            ItemStack returned = new ItemStack(Breachable.DEPLOYABLE_SHIELD_ITEM.get());
            if (!player.getInventory().add(returned)) {
                player.drop(returned, false);
            }
        }

        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
    }

    /** Unbreakable by hand in Survival; Shift+Left-Click removes it in Creative. */
    public static void onLeftClickBlock(PlayerInteractEvent.LeftClickBlock event) {
        if (event.getAction() != PlayerInteractEvent.LeftClickBlock.Action.START) return;
        if (!(event.getLevel() instanceof ServerLevel level)) return;

        BlockPos pos = event.getPos();
        ShieldData.PlacedShield shield = ShieldData.get(level).getAt(pos);
        if (shield == null) return;

        Player player = event.getEntity();
        if (player.getAbilities().instabuild && player.isShiftKeyDown()) {
            return;
        }

        event.setCanceled(true);
        level.playSound(null, pos, SoundEvents.SHIELD_BLOCK, SoundSource.BLOCKS, 0.7f, 1.15f);
    }

    /** Explosives (grenades, RPGs, C4, Thermite, breach charges) destroy deployable shields. */
    public static void onExplosion(ServerLevel level, Vec3 center, float rawRadius, float blastPen) {
        if (blastPen < BreachConfig.SHIELD_EXPLOSION_HARDNESS.get().floatValue()) return;
        double maxDist = Math.max(2.5, rawRadius * 0.9);
        for (ShieldData.PlacedShield shield : ShieldData.get(level).getAllShields()) {
            Vec3 shieldCenter = Vec3.atCenterOf(shield.bottomPos()).add(0, 0.4, 0);
            if (shieldCenter.distanceTo(center) <= maxDist) {
                destroyShield(level, shield.id(), false);
            }
        }
    }

    public static void destroyShield(ServerLevel level, int shieldId, boolean pickup) {
        ShieldData.PlacedShield removed = ShieldData.get(level).removeShield(shieldId);
        if (removed == null) return;

        BlockPos bottom = removed.bottomPos();
        BlockPos top = removed.topPos();

        if (!level.getBlockState(top).isAir()) {
            level.setBlock(top, Blocks.AIR.defaultBlockState(), 3);
        }
        if (!level.getBlockState(bottom).isAir()) {
            level.setBlock(bottom, Blocks.AIR.defaultBlockState(), 3);
        }

        if (pickup) {
            level.playSound(null, bottom, SoundEvents.IRON_TRAPDOOR_OPEN, SoundSource.BLOCKS, 0.9f, 1.1f);
        } else {
            level.sendParticles(
                    new BlockParticleOption(ParticleTypes.BLOCK, Blocks.IRON_BLOCK.defaultBlockState()),
                    bottom.getX() + 0.5, bottom.getY() + 0.7, bottom.getZ() + 0.5,
                    22, 0.35, 0.45, 0.35, 0.22
            );
            level.sendParticles(
                    new BlockParticleOption(ParticleTypes.BLOCK, Blocks.GRAY_STAINED_GLASS.defaultBlockState()),
                    top.getX() + 0.5, top.getY() + 0.2, top.getZ() + 0.5,
                    12, 0.25, 0.15, 0.25, 0.18
            );
            level.playSound(null, bottom, SoundEvents.ANVIL_LAND, SoundSource.BLOCKS, 1.0f, 0.75f);
            level.playSound(null, top, SoundEvents.GLASS_BREAK, SoundSource.BLOCKS, 0.9f, 0.9f);
        }
    }

    private static boolean isOccupiedByGadget(ServerLevel level, BlockPos pos) {
        return ShieldData.get(level).isShieldBlock(pos)
                || BarricadeData.get(level).isBarricade(pos)
                || BanditData.get(level).isBattery(pos)
                || MuteData.get(level).isJammer(pos)
                || BreachChargeData.get(level).isChargeBlock(pos);
    }
}