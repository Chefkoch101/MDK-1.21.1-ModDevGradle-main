package com.example.breachable;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/**
 * Deimos's DeathMARK Tracker (ATK):
 * - Right-click opens the DeathMARK target selector listing living Defenders (only identified enemies in matches).
 * - Right-clicking while a hunt is already active cancels it cleanly.
 */
public class DeathmarkTrackerItem extends Item {
    public DeathmarkTrackerItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (!level.isClientSide() && player instanceof ServerPlayer sp) {
            if (DeimosManager.isHunterActive(sp.getUUID())) {
                DeimosManager.cancelHuntByHunter(sp);
            } else {
                DeimosManager.openMenu((ServerLevel) level, sp);
            }
            sp.getCooldowns().addCooldown(this, 8);
        }
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide());
    }
}
