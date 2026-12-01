package com.example.breachable;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/**
 * Acoustic Dampener (Caveira-style Silent Step).
 * Auto-draws a pistol from the hotbar on activation and silences footsteps/movement
 * while keeping the user detectable by heartbeat and tactical scanners.
 */
public class SilentStepItem extends Item {
    public SilentStepItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (level.isClientSide()) {
            return InteractionResultHolder.sidedSuccess(stack, true);
        }

        if (player instanceof ServerPlayer sp) {
            SilentStepManager.toggle(sp);
            sp.getCooldowns().addCooldown(this, 8);
            return InteractionResultHolder.consume(stack);
        }
        return InteractionResultHolder.pass(stack);
    }
}
