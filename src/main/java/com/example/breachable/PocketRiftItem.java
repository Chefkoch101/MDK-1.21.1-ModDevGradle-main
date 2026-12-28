package com.example.breachable;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

public class PocketRiftItem extends Item {
    public PocketRiftItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (!level.isClientSide() && player instanceof ServerPlayer sp) {
            boolean triggered = PocketDimensionManager.tryPullTarget(sp.serverLevel(), sp);
            if (triggered) {
                return InteractionResultHolder.sidedSuccess(stack, false);
            }
            return InteractionResultHolder.fail(stack);
        }
        return InteractionResultHolder.consume(stack);
    }
}
