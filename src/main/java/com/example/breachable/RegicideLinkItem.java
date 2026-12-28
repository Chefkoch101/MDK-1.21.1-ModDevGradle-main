package com.example.breachable;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.level.Level;

import java.util.List;

/**
 * Regicide Gambit Link (DEF King Hard-Counter, Wave 28a):
 * - Hold Right-Click while aiming at an enemy (3.0s, penetrates intact Mira one-way windows from transparent side)
 *   to establish a fatal Chess Gambit Link.
 * - Shift + Right-Click while locked triggers the 2.5s Sacrifice Sequence (both die; King Checkmate overrides 1v1 & plant!).
 */
public class RegicideLinkItem extends Item {
    public static final int MAX_USE_TICKS = 72000;

    public RegicideLinkItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (!Wave8Config.REGICIDE_ENABLED.get()) {
            return InteractionResultHolder.fail(stack);
        }
        if (player.isShiftKeyDown()) {
            if (!level.isClientSide() && player instanceof ServerPlayer sp) {
                RegicideManager.tryTriggerSacrifice(sp);
            }
            return InteractionResultHolder.sidedSuccess(stack, level.isClientSide());
        }
        if (!level.isClientSide() && player instanceof ServerPlayer sp) {
            if (RegicideManager.hasCompletedLock(sp.getUUID())) {
                sp.displayClientMessage(Component.translatable("msg.breachable.regicide.shift_to_sacrifice"), true);
                return InteractionResultHolder.sidedSuccess(stack, false);
            }
            if (!RegicideManager.canStartLock(sp)) {
                return InteractionResultHolder.fail(stack);
            }
        }
        player.startUsingItem(hand);
        return InteractionResultHolder.consume(stack);
    }

    @Override
    public int getUseDuration(ItemStack stack, LivingEntity entity) {
        return MAX_USE_TICKS;
    }

    @Override
    public UseAnim getUseAnimation(ItemStack stack) {
        return UseAnim.BOW;
    }

    @Override
    public void onUseTick(Level level, LivingEntity entity, ItemStack stack, int remainingUseTicks) {
        if (!level.isClientSide() && entity instanceof ServerPlayer sp) {
            RegicideManager.onChannelLockTick(sp);
        }
    }

    @Override
    public void releaseUsing(ItemStack stack, Level level, LivingEntity entity, int timeCharged) {
        if (!level.isClientSide() && entity instanceof ServerPlayer sp) {
            RegicideManager.onStopChanneling(sp);
        }
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("tooltip.breachable.regicide.lock").withStyle(ChatFormatting.RED));
        tooltip.add(Component.translatable("tooltip.breachable.regicide.mira").withStyle(ChatFormatting.AQUA));
        tooltip.add(Component.translatable("tooltip.breachable.regicide.sacrifice").withStyle(ChatFormatting.GOLD));
    }
}
