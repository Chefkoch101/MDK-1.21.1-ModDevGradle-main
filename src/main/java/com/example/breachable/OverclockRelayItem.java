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

/** Deployable Overclock Relay station item (Wave 28b — DEF gadget booster). */
public class OverclockRelayItem extends Item {
    public static final int DEPLOY_DURATION_TICKS = 24; // 1.2s placement

    public OverclockRelayItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Player player = context.getPlayer();
        if (player == null) return InteractionResult.PASS;
        if (!Wave8Config.OVERCLOCK_RELAY_ENABLED.get()) return InteractionResult.FAIL;
        if (context.getClickedFace() != Direction.UP) return InteractionResult.FAIL;

        Level level = context.getLevel();
        BlockPos placePos = context.getClickedPos().above();

        if (level.isClientSide()) {
            if (OverclockRelayManager.canBeginPlacementClient(level, placePos)) {
                player.startUsingItem(context.getHand());
                return InteractionResult.CONSUME;
            }
            return InteractionResult.FAIL;
        }

        if (level instanceof ServerLevel sl && player instanceof ServerPlayer sp) {
            if (OverclockRelayManager.beginDeployment(sl, sp, placePos, sp.getDirection().getOpposite())) {
                sp.startUsingItem(context.getHand());
                return InteractionResult.CONSUME;
            }
            sp.displayClientMessage(Component.translatable("msg.breachable.overclock_relay.need_floor"), true);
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
            OverclockRelayManager.onDeployTick(sl, sp, elapsed, DEPLOY_DURATION_TICKS);
        }
    }

    @Override
    public ItemStack finishUsingItem(ItemStack stack, Level level, LivingEntity entity) {
        if (!level.isClientSide() && level instanceof ServerLevel sl && entity instanceof ServerPlayer sp) {
            OverclockRelayManager.completeDeployment(sl, sp, stack);
        }
        return stack;
    }

    @Override
    public void releaseUsing(ItemStack stack, Level level, LivingEntity entity, int timeCharged) {
        if (!level.isClientSide() && level instanceof ServerLevel sl && entity instanceof ServerPlayer sp) {
            OverclockRelayManager.cancelDeployment(sl, sp, true);
        }
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        double r = Wave8Config.OVERCLOCK_RELAY_RANGE.get();
        tooltip.add(Component.translatable("tooltip.breachable.overclock_relay.deploy", String.format("%.0f", r)).withStyle(ChatFormatting.AQUA));
        tooltip.add(Component.translatable("tooltip.breachable.overclock_relay.buffs").withStyle(ChatFormatting.GOLD));
        tooltip.add(Component.translatable("tooltip.breachable.overclock_relay.los").withStyle(ChatFormatting.GRAY));
    }
}
