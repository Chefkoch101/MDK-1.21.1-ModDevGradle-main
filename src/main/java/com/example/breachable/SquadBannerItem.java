package com.example.breachable;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/**
 * Team Leader Command Banner.
 * - Shift + Right-Click: Open Squad Configuration UI (bot count & kit selection per minion).
 * - Right-Click: Deploy configured tactical squad, or issue live Follow / Hold / Assault orders.
 */
public class SquadBannerItem extends Item {
    public SquadBannerItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (level.isClientSide()) {
            return InteractionResultHolder.sidedSuccess(stack, true);
        }

        if (player instanceof ServerPlayer sp) {
            if (sp.isShiftKeyDown()) {
                SquadManager.openConfigScreen(sp.serverLevel(), sp);
            } else {
                SquadManager.onBannerUse(sp.serverLevel(), sp);
            }
            sp.getCooldowns().addCooldown(this, 8);
            return InteractionResultHolder.consume(stack);
        }
        return InteractionResultHolder.pass(stack);
    }
}
