package com.example.breachable;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;

import java.util.List;

/**
 * Unfinished Score (SCP-012 inspired DEF gadget — Wave 29):
 * Hold Right-Click on floor (2.0s):
 *  - Phase 1 (0..55%): Places the blood-stained musical score flat on the floor.
 *  - Phase 2 (55..100%): Pulls up the CortexLink handset to optically hide the score from allies!
 */
public class BadCompositionItem extends Item {
    public static final int DEPLOY_DURATION_TICKS = 40; // 2.0s (1.1s sheet + 0.9s CortexLink phone filter)

    public BadCompositionItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Player player = context.getPlayer();
        if (player == null) return InteractionResult.PASS;
        if (!Wave8Config.BAD_COMPOSITION_ENABLED.get()) return InteractionResult.FAIL;
        if (player.getCooldowns().isOnCooldown(this)) return InteractionResult.PASS;

        Level level = context.getLevel();
        BlockPos clicked = context.getClickedPos();
        // Never spam "Place on a solid flat floor!" if clicking an already-placed score (lets pickup/completion run cleanly)
        if (level.getBlockState(clicked).getBlock() instanceof BadCompositionBlock) {
            return InteractionResult.PASS;
        }
        if (context.getClickedFace() != Direction.UP) return InteractionResult.FAIL;

        BlockPos placePos = clicked.above();
        if (level.getBlockState(placePos).getBlock() instanceof BadCompositionBlock) {
            return InteractionResult.PASS;
        }

        if (level.isClientSide()) {
            if (BadCompositionManager.canBeginPlacementClient(level, placePos)) {
                player.startUsingItem(context.getHand());
                return InteractionResult.CONSUME;
            }
            return InteractionResult.FAIL;
        }

        if (level instanceof ServerLevel sl && player instanceof ServerPlayer sp) {
            if (BadCompositionManager.beginDeployment(sl, sp, placePos, sp.getDirection().getOpposite())) {
                sp.startUsingItem(context.getHand());
                return InteractionResult.CONSUME;
            }
            sp.displayClientMessage(Component.translatable("msg.breachable.bad_composition.need_floor"), true);
        }
        return InteractionResult.FAIL;
    }

    @Override
    public int getUseDuration(ItemStack stack, LivingEntity entity) {
        return DEPLOY_DURATION_TICKS;
    }

    @Override
    public UseAnim getUseAnimation(ItemStack stack) {
        return UseAnim.NONE;
    }

    @Override
    public void onUseTick(Level level, LivingEntity entity, ItemStack stack, int remainingUseTicks) {
        if (!level.isClientSide() && level instanceof ServerLevel sl && entity instanceof ServerPlayer sp) {
            int elapsed = Math.max(0, DEPLOY_DURATION_TICKS - remainingUseTicks);
            BadCompositionManager.onDeployTick(sl, sp, elapsed, DEPLOY_DURATION_TICKS);
        }
    }

    @Override
    public ItemStack finishUsingItem(ItemStack stack, Level level, LivingEntity entity) {
        if (!level.isClientSide() && level instanceof ServerLevel sl && entity instanceof ServerPlayer sp) {
            BadCompositionManager.completeDeployment(sl, sp, stack);
        }
        return stack;
    }

    @Override
    public void releaseUsing(ItemStack stack, Level level, LivingEntity entity, int timeCharged) {
        if (!level.isClientSide() && level instanceof ServerLevel sl && entity instanceof ServerPlayer sp) {
            BadCompositionManager.cancelDeployment(sl, sp, true);
        }
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        double sec = Wave8Config.BAD_COMPOSITION_EXPOSURE_TICKS.get() / 20.0;
        tooltip.add(Component.translatable("tooltip.breachable.bad_composition.deploy").withStyle(ChatFormatting.AQUA));
        tooltip.add(Component.translatable("tooltip.breachable.bad_composition.compel", String.format("%.0f", sec)).withStyle(ChatFormatting.RED));
        tooltip.add(Component.translatable("tooltip.breachable.bad_composition.counters").withStyle(ChatFormatting.GRAY));
    }
}
