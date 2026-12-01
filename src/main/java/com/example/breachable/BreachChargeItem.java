package com.example.breachable;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;

public class BreachChargeItem extends Item {
    public BreachChargeItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Level level = context.getLevel();
        Player player = context.getPlayer();
        if (player == null) return InteractionResult.PASS;
        if (level.isClientSide()) return InteractionResult.SUCCESS;

        boolean placed = BreachChargeManager.tryPlaceCharge(
                (ServerLevel) level,
                player,
                context.getClickedPos(),
                context.getClickedFace(),
                context.getItemInHand()
        );
        return placed ? InteractionResult.CONSUME : InteractionResult.PASS;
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
}