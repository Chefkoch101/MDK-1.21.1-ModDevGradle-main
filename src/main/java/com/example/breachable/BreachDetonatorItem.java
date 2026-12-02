package com.example.breachable;

import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/** Remote Detonator clacker: triggers BOTH placed Remote Wall Charges AND placed Exothermic Thermite Mats. */
public class BreachDetonatorItem extends Item {
    public BreachDetonatorItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (level instanceof ServerLevel serverLevel) {
            int breachRes = BreachChargeManager.tryDetonateOwnedDetailed(serverLevel, player);
            int thermiteRes = ThermiteManager.tryDetonateOwnedDetailed(serverLevel, player);

            boolean armedAny = (breachRes == BreachChargeManager.DETONATE_ARMED)
                    || (thermiteRes == ThermiteManager.DETONATE_ARMED);
            boolean jammedAny = (breachRes == BreachChargeManager.DETONATE_JAMMED)
                    || (thermiteRes == ThermiteManager.DETONATE_JAMMED);

            if (!armedAny) {
                if (jammedAny) {
                    player.displayClientMessage(Component.translatable("msg.breachable.signal_jammed"), true);
                    serverLevel.playSound(null, player.blockPosition(), SoundEvents.NOTE_BLOCK_BASS.value(), SoundSource.PLAYERS, 0.8f, 0.6f);
                } else {
                    player.displayClientMessage(Component.translatable("msg.breachable.breach_none"), true);
                }
            }
            player.getCooldowns().addCooldown(this, 10);
        }
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide());
    }
}
