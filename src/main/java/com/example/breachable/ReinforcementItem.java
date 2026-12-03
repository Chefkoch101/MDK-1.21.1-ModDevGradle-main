package com.example.breachable;

import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;

/**
 * R6-style Steel Wall Reinforcement:
 * Hold Right-Click on a soft wall (2.7s / 54 ticks) to push the steel panel upward and slam the red locking crossbar.
 * Releasing early cancels cleanly and restores the original wall.
 */
public class ReinforcementItem extends Item {
    public static final int DEPLOY_DURATION_TICKS = 54; // 2.7 seconds

    public ReinforcementItem(Properties properties) {
        super(properties);
    }

    @Override
    public UseAnim getUseAnimation(ItemStack stack) {
        return UseAnim.NONE;
    }

    @Override
    public int getUseDuration(ItemStack stack, LivingEntity entity) {
        return DEPLOY_DURATION_TICKS;
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Level level = context.getLevel();
        Player player = context.getPlayer();
        if (player == null) return InteractionResult.PASS;

        if (level.isClientSide()) {
            if (ReinforcementManager.computePreviewBlocks(level, context.getClickedPos(), context.getClickedFace()).isEmpty()) {
                return InteractionResult.FAIL;
            }
            player.startUsingItem(context.getHand());
            return InteractionResult.CONSUME;
        }

        ServerLevel serverLevel = (ServerLevel) level;
        if (!(player instanceof ServerPlayer serverPlayer)) return InteractionResult.PASS;

        boolean started = ReinforcementManager.beginChannelDeployment(
                serverLevel,
                serverPlayer,
                context.getClickedPos(),
                context.getClickedFace()
        );
        if (!started) {
            player.displayClientMessage(Component.translatable("msg.breachable.reinforcement_invalid"), true);
            return InteractionResult.FAIL;
        }

        player.startUsingItem(context.getHand());
        return InteractionResult.CONSUME;
    }

    @Override
    public void onUseTick(Level level, LivingEntity livingEntity, ItemStack stack, int remainingUseDuration) {
        if (level.isClientSide() || !(livingEntity instanceof ServerPlayer player)) return;
        int total = getUseDuration(stack, livingEntity);
        int elapsed = total - remainingUseDuration;
        ReinforcementManager.onChannelTick((ServerLevel) level, player, elapsed, total);
    }

    @Override
    public ItemStack finishUsingItem(ItemStack stack, Level level, LivingEntity livingEntity) {
        if (!level.isClientSide() && livingEntity instanceof ServerPlayer player) {
            ReinforcementManager.completeChannelDeployment((ServerLevel) level, player, stack);
        }
        return stack;
    }

    @Override
    public void releaseUsing(ItemStack stack, Level level, LivingEntity livingEntity, int timeCharged) {
        if (!level.isClientSide() && livingEntity instanceof ServerPlayer player) {
            ReinforcementManager.cancelChannelDeployment((ServerLevel) level, player, true);
        }
    }
}
