package com.example.breachable;

import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;

/**
 * Exothermic Breach Charge (Thermite Mat):
 * - Hold Right-Click on a valid wall/hatch for 2.5s (50 ticks) to unroll and attach the mat.
 * - Trigger remotely with the Remote Detonator (or right-click air with Thermite Charge).
 */
public class ThermiteItem extends Item {
    public static final int PLACE_DURATION_TICKS = 50; // 2.5 seconds

    public ThermiteItem(Properties properties) {
        super(properties);
    }

    @Override
    public UseAnim getUseAnimation(ItemStack stack) {
        return UseAnim.NONE;
    }

    @Override
    public int getUseDuration(ItemStack stack, LivingEntity entity) {
        return PLACE_DURATION_TICKS;
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Level level = context.getLevel();
        Player player = context.getPlayer();
        if (player == null) return InteractionResult.PASS;

        if (level.isClientSide()) {
            if (!ThermiteManager.canClientStartPlacement(level, context.getClickedPos(), context.getClickedFace())) {
                return InteractionResult.FAIL;
            }
            player.startUsingItem(context.getHand());
            return InteractionResult.CONSUME;
        }

        ServerLevel serverLevel = (ServerLevel) level;
        boolean started = ThermiteManager.beginPlacement(
                serverLevel,
                player,
                context.getClickedPos(),
                context.getClickedFace()
        );
        if (!started) {
            player.displayClientMessage(Component.translatable("msg.breachable.thermite_invalid"), true);
            return InteractionResult.FAIL;
        }

        player.startUsingItem(context.getHand());
        return InteractionResult.CONSUME;
    }

    /** Right-clicking air detonates your own placed Thermite mats conveniently (same as Breach Charge). */
    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (level instanceof ServerLevel serverLevel) {
            int res = ThermiteManager.tryDetonateOwnedDetailed(serverLevel, player);
            if (res == ThermiteManager.DETONATE_ARMED) {
                player.getCooldowns().addCooldown(this, 10);
                return InteractionResultHolder.success(stack);
            } else if (res == ThermiteManager.DETONATE_JAMMED) {
                player.displayClientMessage(Component.translatable("msg.breachable.signal_jammed"), true);
                player.getCooldowns().addCooldown(this, 10);
                return InteractionResultHolder.fail(stack);
            }
        }
        return InteractionResultHolder.pass(stack);
    }

    @Override
    public void onUseTick(Level level, LivingEntity livingEntity, ItemStack stack, int remainingUseDuration) {
        if (level.isClientSide() || !(livingEntity instanceof ServerPlayer player)) return;
        int total = getUseDuration(stack, livingEntity);
        int elapsed = total - remainingUseDuration;
        ThermiteManager.onPlaceUseTick((ServerLevel) level, player, elapsed, total);
    }

    @Override
    public ItemStack finishUsingItem(ItemStack stack, Level level, LivingEntity livingEntity) {
        if (!level.isClientSide() && livingEntity instanceof ServerPlayer player) {
            ThermiteManager.completePlacement((ServerLevel) level, player, stack);
        }
        return stack;
    }

    @Override
    public void releaseUsing(ItemStack stack, Level level, LivingEntity livingEntity, int timeCharged) {
        if (!level.isClientSide() && livingEntity instanceof ServerPlayer player) {
            ThermiteManager.cancelPlacement(player);
        }
    }
}
