package com.example.breachable;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/**
 * Tactical Footprint Visor (Jackal-style Eyenox without wallhack scanning).
 * Right-click toggles the visor on/off so you can immediately swap back to your weapon and track trails live.
 */
public class FootprintVisorItem extends Item {
    public FootprintVisorItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (level.isClientSide()) {
            return InteractionResultHolder.sidedSuccess(stack, true);
        }

        if (player instanceof ServerPlayer sp) {
            FootprintManager.toggle(sp);
            sp.getCooldowns().addCooldown(this, 8);
            return InteractionResultHolder.consume(stack);
        }
        return InteractionResultHolder.pass(stack);
    }
}
