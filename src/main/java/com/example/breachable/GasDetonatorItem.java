package com.example.breachable;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/** Remote detonator for placed gas canisters (still works after throwing the last canister). */
public class GasDetonatorItem extends Item {
    public GasDetonatorItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (!level.isClientSide()) {
            boolean triggered = GasManager.tryDetonateOldest((ServerLevel) level, player);
            player.getCooldowns().addCooldown(this, triggered ? 12 : 6);
        }
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide());
    }
}
