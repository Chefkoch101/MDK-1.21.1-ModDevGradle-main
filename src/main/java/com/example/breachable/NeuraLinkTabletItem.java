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
 * Psychologist's NeuraLink Intrusion Tablet (DEF).
 * Right-click opens the dual-mode NeuraLink UI:
 *   - Targeted Hack (short shared cooldown): stealthily induces a strong trip & peripheral phantom on 1 enemy
 *   - Team Breach (long shared cooldown): stealthily induces a trip on ALL living enemies simultaneously
 */
public class NeuraLinkTabletItem extends Item {
    public NeuraLinkTabletItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (!level.isClientSide() && level instanceof ServerLevel sl && player instanceof ServerPlayer sp) {
            PsychologistManager.openTablet(sl, sp);
        }
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide());
    }
}
