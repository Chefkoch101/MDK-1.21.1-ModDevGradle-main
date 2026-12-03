package com.example.breachable;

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
 * R6-style Soft Breach Charge:
 * - Hold Right-Click on a soft wall/barricade/hatch (1.5s / 30 ticks) to slap & smooth the mat onto the surface.
 * - Right-click air (or use the Remote Detonator) to detonate your placed charges.
 */
public class BreachChargeItem extends Item {
    public static final int PLACE_DURATION_TICKS = 30; // 1.5 seconds (snappier than Thermite's 2.5s!)

    public BreachChargeItem(Properties properties) {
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
            if (!BreachChargeManager.canClientStartPlacement(level, context.getClickedPos(), context.getClickedFace())) {
                return InteractionResult.FAIL;
            }
            player.startUsingItem(context.getHand());
            return InteractionResult.CONSUME;
        }

        ServerLevel serverLevel = (ServerLevel) level;
        if (!(player instanceof ServerPlayer serverPlayer)) return InteractionResult.PASS;

        boolean started = BreachChargeManager.beginPlacement(
                serverLevel,
                serverPlayer,
                context.getClickedPos(),
                context.getClickedFace()
        );
        if (!started) {
            return InteractionResult.FAIL;
        }

        player.startUsingItem(context.getHand());
        return InteractionResult.CONSUME;
    }

    /** Right-clicking air detonates your own placed breach charges without needing the detonator item. */
    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (level instanceof ServerLevel serverLevel) {
            if (BreachChargeManager.tryDetonateOwned(serverLevel, player)) {
                player.getCooldowns().addCooldown(this, 10);
                return InteractionResultHolder.success(stack);
            }
        }
        return InteractionResultHolder.pass(stack);
    }

    @Override
    public void onUseTick(Level level, LivingEntity livingEntity, ItemStack stack, int remainingUseDuration) {
        if (level.isClientSide() || !(livingEntity instanceof ServerPlayer player)) return;
        int total = getUseDuration(stack, livingEntity);
        int elapsed = total - remainingUseDuration;
        BreachChargeManager.onPlaceUseTick((ServerLevel) level, player, elapsed, total);
    }

    @Override
    public ItemStack finishUsingItem(ItemStack stack, Level level, LivingEntity livingEntity) {
        if (!level.isClientSide() && livingEntity instanceof ServerPlayer player) {
            BreachChargeManager.completePlacement((ServerLevel) level, player, stack);
        }
        return stack;
    }

    @Override
    public void releaseUsing(ItemStack stack, Level level, LivingEntity livingEntity, int timeCharged) {
        if (!level.isClientSide() && livingEntity instanceof ServerPlayer player) {
            BreachChargeManager.cancelPlacement(player);
        }
    }
}
