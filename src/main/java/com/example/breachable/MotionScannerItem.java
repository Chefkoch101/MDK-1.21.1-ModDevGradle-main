package com.example.breachable;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/**
 * Seismic Motion Scanner (ATK):
 * Right-click triggers a map-wide seismic pulse with a short warning countdown.
 * Any enemy moving during the active wave is revealed to the entire team with pulsing 3D markers
 * (standing still or standing inside a Signal Jammer completely counters the scan).
 */
public class MotionScannerItem extends Item {
    public MotionScannerItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (!level.isClientSide() && player instanceof ServerPlayer sp) {
            if (MotionScannerManager.activate(sp, stack)) {
                sp.getCooldowns().addCooldown(this, 16);
            } else {
                sp.getCooldowns().addCooldown(this, 8);
            }
        }
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide());
    }
}
