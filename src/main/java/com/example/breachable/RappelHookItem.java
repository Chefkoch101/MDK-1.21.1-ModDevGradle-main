package com.example.breachable;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/** Rappel hook item: right-click a wall or roof ledge to rappel while keeping weapons usable. */
public class RappelHookItem extends Item {
    public RappelHookItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (level.isClientSide()) {
            return InteractionResultHolder.sidedSuccess(stack, true);
        }

        ServerLevel serverLevel = (ServerLevel) level;
        ServerPlayer serverPlayer = (ServerPlayer) player;

        if (RappelManager.isRappelling(serverPlayer.getUUID())) {
            RappelManager.stopRappel(serverLevel, serverPlayer, true);
            player.getCooldowns().addCooldown(this, 10);
            return InteractionResultHolder.sidedSuccess(stack, false);
        }

        boolean attached = RappelManager.tryStartRappel(serverLevel, serverPlayer);
        if (attached) {
            player.getCooldowns().addCooldown(this, 12);
            return InteractionResultHolder.sidedSuccess(stack, false);
        }
        return InteractionResultHolder.fail(stack);
    }
}
