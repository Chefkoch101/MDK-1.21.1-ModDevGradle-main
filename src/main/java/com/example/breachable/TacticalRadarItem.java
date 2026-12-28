package com.example.breachable;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/**
 * Handheld Tactical Floor Radar (ATK):
 * - Passive while held: live rotating 2D floorplan radar + enemy security camera detection + Green/Yellow/Red threat level.
 * - Right-click: activates Precision Mode for a short burst, revealing exact enemy positions & live look cones
 *   on the current floor (and warning scanned enemies with "You have been spotted by <KitName>!").
 */
public class TacticalRadarItem extends Item {
    public TacticalRadarItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (!level.isClientSide() && player instanceof ServerPlayer sp) {
            TacticalRadarManager.triggerPrecisionMode(sp);
            sp.getCooldowns().addCooldown(this, 10);
        }
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide());
    }
}
