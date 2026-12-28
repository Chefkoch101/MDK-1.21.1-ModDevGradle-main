package com.example.breachable;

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
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;

public class MiraItem extends Item {
    public static final int DEPLOY_DURATION_TICKS = 36;

    public MiraItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Player player = context.getPlayer();
        if (player == null) return InteractionResult.PASS;

        Level level = context.getLevel();
        BlockPos clickedPos = context.getClickedPos();
        Direction clickedFace = context.getClickedFace();
        if (!clickedFace.getAxis().isHorizontal()) {
            return InteractionResult.FAIL;
        }

        if (level.isClientSide()) {
            if (MiraManager.canBeginPlacementClient(level, clickedPos, clickedFace)) {
                player.startUsingItem(context.getHand());
                return InteractionResult.CONSUME;
            }
            return InteractionResult.FAIL;
        }

        if (level instanceof ServerLevel sl && player instanceof ServerPlayer sp) {
            if (MiraManager.beginChannelDeployment(sl, sp, clickedPos, clickedFace)) {
                sp.startUsingItem(context.getHand());
                return InteractionResult.CONSUME;
            }
            sp.displayClientMessage(Component.translatable("msg.breachable.mira_need_wall"), true);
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
            MiraManager.onChannelTick(sl, sp, elapsed, DEPLOY_DURATION_TICKS);
        }
    }

    @Override
    public ItemStack finishUsingItem(ItemStack stack, Level level, LivingEntity entity) {
        if (!level.isClientSide() && level instanceof ServerLevel sl && entity instanceof ServerPlayer sp) {
            MiraManager.completeChannelDeployment(sl, sp, stack);
        }
        return stack;
    }

    @Override
    public void releaseUsing(ItemStack stack, Level level, LivingEntity entity, int timeCharged) {
        if (!level.isClientSide() && level instanceof ServerLevel sl && entity instanceof ServerPlayer sp) {
            MiraManager.cancelChannelDeployment(sl, sp, true);
        }
    }
}
