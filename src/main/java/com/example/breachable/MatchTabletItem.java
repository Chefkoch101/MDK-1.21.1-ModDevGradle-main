package com.example.breachable;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/** Tactical Match Tablet: right-click opens the arena, team, kit, and spawn GUI. */
public class MatchTabletItem extends Item {
    public MatchTabletItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (!level.isClientSide() && player instanceof ServerPlayer sp) {
            MatchManager.openMenuForPlayer((ServerLevel) level, sp);
        }
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide());
    }
}
