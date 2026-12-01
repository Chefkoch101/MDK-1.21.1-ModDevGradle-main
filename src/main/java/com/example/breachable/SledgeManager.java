package com.example.breachable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import org.jetbrains.annotations.Nullable;

public final class SledgeManager {
    private SledgeManager() {}

    public static void onLeftClickBlock(PlayerInteractEvent.LeftClickBlock event) {
        if (event.getAction() != PlayerInteractEvent.LeftClickBlock.Action.START) return;
        Player player = event.getEntity();
        ItemStack stack = player.getMainHandItem();
        if (!(stack.getItem() instanceof SledgeHammerItem)) return;

        event.setCanceled(true);
        if (!(event.getLevel() instanceof ServerLevel level)) return;

        Direction face = event.getFace() != null ? event.getFace() : player.getDirection().getOpposite();
        tryUseHammer(level, player, stack, event.getPos(), face);
    }

    public static boolean tryUseHammer(
            ServerLevel level,
            Player player,
            ItemStack stack,
            BlockPos targetPos,
            Direction clickedFace
    ) {
        if (player.getCooldowns().isOnCooldown(stack.getItem())) {
            return false;
        }
        return executeHammerSwing(level, player, stack, targetPos, clickedFace);
    }

    /**
     * Allows non-player tactical entities (such as Team Leader squad minions) to swing the Sledge Hammer
     * using the exact same [sledge] config values (width, height, depth, maxBreakableHardness,
     * oneHitCastleBarricades, borderCarveBits, gadget smashing, and item durability).
     */
    public static boolean tryUseHammerAsEntity(
            ServerLevel level,
            LivingEntity user,
            @Nullable ItemStack stack,
            BlockPos targetPos,
            Direction clickedFace
    ) {
        if (user instanceof Player player) {
            return tryUseHammer(level, player, stack != null ? stack : ItemStack.EMPTY, targetPos, clickedFace);
        }
        return executeHammerSwing(level, user, stack != null ? stack : ItemStack.EMPTY, targetPos, clickedFace);
    }

    /**
     * Checks whether the block or gadget at targetPos can currently be smashed by the Sledge Hammer
     * according to the live [sledge] config (including oneHitCastleBarricades and maxBreakableHardness).
     */
    public static boolean canTargetWithSledge(ServerLevel level, BlockPos targetPos, Direction clickedFace) {
        if (BanditData.get(level).isBattery(targetPos)
                || MuteData.get(level).isJammer(targetPos)
                || RazorWireData.get(level).isWire(targetPos)
                || EntryTrapData.get(level).isTrap(targetPos)
                || BreachChargeData.get(level).getAt(targetPos) != null
                || ShieldData.get(level).getAt(targetPos) != null) {
            return true;
        }

        MiraData.MiraWindow mira = MiraData.get(level).getAt(targetPos);
        if (mira != null) {
            return !mira.popped() && clickedFace == mira.frontFace();
        }

        BarricadeData.BarricadeGroup bGroup = BarricadeData.get(level).getAt(targetPos);
        if (bGroup != null) {
            return !bGroup.armored() || BreachConfig.SLEDGE_BREAK_CASTLE.get();
        }

        if (ReinforcementManager.isValidReinforcedBlock(level, targetPos)) {
            return false;
        }

        return canSledgeBreak(level, targetPos, level.getBlockState(targetPos));
    }

    private static boolean executeHammerSwing(
            ServerLevel level,
            LivingEntity user,
            ItemStack stack,
            BlockPos targetPos,
            Direction clickedFace
    ) {
        int cooldown = BreachConfig.SLEDGE_COOLDOWN_TICKS.get();

        if (BanditData.get(level).isBattery(targetPos)) {
            BanditManager.destroyBattery(level, targetPos, false);
            finishSwing(user, stack, cooldown);
            return true;
        }
        if (MuteData.get(level).isJammer(targetPos)) {
            MuteManager.destroyJammer(level, targetPos, false);
            finishSwing(user, stack, cooldown);
            return true;
        }
        if (RazorWireData.get(level).isWire(targetPos)) {
            RazorWireManager.destroyWire(level, targetPos, false);
            finishSwing(user, stack, cooldown);
            return true;
        }
        if (EntryTrapData.get(level).isTrap(targetPos)) {
            EntryTrapManager.destroyTrap(level, targetPos, false);
            finishSwing(user, stack, cooldown);
            return true;
        }

        BreachChargeData.PlacedCharge charge = BreachChargeData.get(level).getAt(targetPos);
        if (charge != null) {
            BreachChargeManager.destroyCharge(level, charge.id(), false);
            finishSwing(user, stack, cooldown);
            return true;
        }

        ShieldData.PlacedShield shield = ShieldData.get(level).getAt(targetPos);
        if (shield != null) {
            ShieldManager.destroyShield(level, shield.id(), false);
            finishSwing(user, stack, cooldown);
            return true;
        }

        MiraData.MiraWindow mira = MiraData.get(level).getAt(targetPos);
        if (mira != null) {
            if (!mira.popped() && clickedFace == mira.frontFace()) {
                MiraManager.triggerCanisterPop(level, mira);
            } else {
                playDeflect(level, targetPos);
            }
            finishSwing(user, stack, cooldown);
            return true;
        }

        BarricadeData bData = BarricadeData.get(level);
        BarricadeData.BarricadeGroup bGroup = bData.getAt(targetPos);
        if (bGroup != null) {
            if (bGroup.armored() && !BreachConfig.SLEDGE_BREAK_CASTLE.get()) {
                playDeflect(level, targetPos);
                finishSwing(user, stack, cooldown);
                return true;
            }
            BarricadeManager.shatterBarricade(level, bData, bGroup.id(), false);
            level.playSound(null, targetPos, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.BLOCKS, 0.55f, 1.35f);
            finishSwing(user, stack, cooldown);
            return true;
        }

        if (ReinforcementManager.isValidReinforcedBlock(level, targetPos)) {
            playDeflect(level, targetPos);
            finishSwing(user, stack, cooldown);
            return true;
        }

        BlockState state = level.getBlockState(targetPos);
        if (!canSledgeBreak(level, targetPos, state)) {
            if (!state.isAir()) {
                playDeflect(level, targetPos);
                finishSwing(user, stack, cooldown);
            }
            return false;
        }

        smashWallHole(level, user, targetPos, clickedFace);
        finishSwing(user, stack, cooldown);
        return true;
    }

    private static void smashWallHole(ServerLevel level, LivingEntity user, BlockPos anchor, Direction clickedFace) {
        int width = BreachConfig.SLEDGE_WIDTH.get();
        int height = BreachConfig.SLEDGE_HEIGHT.get();
        int depth = BreachConfig.SLEDGE_DEPTH.get();
        double maxHardness = BreachConfig.SLEDGE_MAX_HARDNESS.get();
        boolean dropBlocks = BreachConfig.DROP_BLOCKS.get();
        boolean chiselLoaded = BreachConfig.ENABLE_CHISEL_HOLES.get() && ModList.get().isLoaded("chiselsandbits");

        Direction inward = clickedFace.getOpposite();
        Direction uDir;
        Direction vDir;
        int uMin;
        int uMax;
        int vMin;
        int vMax;

        if (clickedFace.getAxis().isHorizontal()) {
            uDir = clickedFace.getClockWise();
            vDir = Direction.UP;
            uMin = -(width - 1) / 2;
            uMax = uMin + width - 1;

            if (height >= 2 && canSledgeBreak(level, anchor.below(), level.getBlockState(anchor.below()))) {
                vMin = -1;
                vMax = height - 2;
            } else {
                vMin = 0;
                vMax = height - 1;
            }
        } else {
            uDir = user.getDirection().getClockWise();
            vDir = user.getDirection();
            uMin = -(width - 1) / 2;
            uMax = uMin + width - 1;
            vMin = uMin;
            vMax = uMax;
        }

        BlockHealthData healthData = BlockHealthData.get(level);
        FoamData foamData = FoamData.get(level);
        BlockState anchorState = level.getBlockState(anchor);

        for (int d = 0; d < depth; d++) {
            for (int u = uMin; u <= uMax; u++) {
                for (int v = vMin; v <= vMax; v++) {
                    BlockPos pos = anchor.relative(uDir, u).relative(vDir, v).relative(inward, d);
                    BlockState s = level.getBlockState(pos);
                    if (!canSledgeBreak(level, pos, s)) continue;

                    ResetData.recordOriginal(level, pos);
                    boolean wasFoam = foamData.removeFoamBlock(pos);
                    healthData.remove(pos);
                    level.destroyBlockProgress(pos.hashCode(), pos, -1);

                    if (chiselLoaded && ChiselCompat.isVerticalFloorContext(level, pos, s)) {
                        ChiselCompat.placeFloorJoists(level, pos);
                    } else {
                        level.destroyBlock(pos, !wasFoam && dropBlocks, user);
                    }

                    level.sendParticles(
                            new BlockParticleOption(ParticleTypes.BLOCK, s),
                            pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5,
                            14, 0.35, 0.35, 0.35, 0.22
                    );
                }
            }
        }

        double borderBits = BreachConfig.SLEDGE_BORDER_CARVE_BITS.get();
        if (borderBits > 0.0 && chiselLoaded) {
            for (int d = 0; d < depth; d++) {
                for (int u = uMin - 1; u <= uMax + 1; u++) {
                    for (int v = vMin - 1; v <= vMax + 1; v++) {
                        boolean onU = (u == uMin - 1 || u == uMax + 1);
                        boolean onV = (v == vMin - 1 || v == vMax + 1);
                        if (onU == onV) continue;

                        BlockPos pos = anchor.relative(uDir, u).relative(vDir, v).relative(inward, d);
                        Direction towardHole;
                        if (u == uMin - 1) towardHole = uDir;
                        else if (u == uMax + 1) towardHole = uDir.getOpposite();
                        else if (v == vMin - 1) towardHole = vDir;
                        else towardHole = vDir.getOpposite();

                        ChiselCompat.carveThermiteRim(
                                level,
                                pos,
                                towardHole,
                                borderBits,
                                (float) maxHardness,
                                false,
                                user
                        );
                    }
                }
            }
        }

        level.playSound(null, anchor, SoundEvents.ZOMBIE_BREAK_WOODEN_DOOR, SoundSource.BLOCKS, 1.0f, 0.75f);
        level.playSound(null, anchor, anchorState.getSoundType(level, anchor, user).getBreakSound(), SoundSource.BLOCKS, 1.0f, 0.8f);
    }

    public static boolean canSledgeBreak(ServerLevel level, BlockPos pos, BlockState state) {
        if (state.isAir() || state.getDestroySpeed(level, pos) < 0f) return false;
        if (ReinforcementManager.isValidReinforcedBlock(level, pos)) return false;
        if (MiraData.get(level).isMiraBlock(pos)) return false;
        if (ShieldData.get(level).isShieldBlock(pos)) return false;

        double maxHardness = BreachConfig.SLEDGE_MAX_HARDNESS.get();
        if (FoamData.get(level).isFoamBlock(pos)) {
            return BreachConfig.FOAM_HARDNESS.get() <= maxHardness;
        }

        BreachConfig.BlockSpec spec = BreachConfig.getBlockSpec(state);
        if (spec != null) {
            return spec.hardness() <= maxHardness;
        }

        return BuiltInRegistries.BLOCK.getKey(state.getBlock()).getNamespace().equals("chiselsandbits");
    }

    private static void playDeflect(ServerLevel level, BlockPos pos) {
        level.sendParticles(ParticleTypes.ELECTRIC_SPARK, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, 10, 0.25, 0.25, 0.25, 0.2);
        level.playSound(null, pos, SoundEvents.ANVIL_LAND, SoundSource.BLOCKS, 0.7f, 1.3f);
    }

    private static void finishSwing(LivingEntity user, ItemStack stack, int cooldownTicks) {
        user.swing(InteractionHand.MAIN_HAND, true);
        if (user instanceof Player player) {
            if (!stack.isEmpty()) {
                player.getCooldowns().addCooldown(stack.getItem(), cooldownTicks);
                if (!player.getAbilities().instabuild) {
                    stack.hurtAndBreak(1, player, EquipmentSlot.MAINHAND);
                }
            }
        } else if (!stack.isEmpty()) {
            stack.hurtAndBreak(1, user, EquipmentSlot.MAINHAND);
        }
    }
}
