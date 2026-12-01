package com.example.breachable;

import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/**
 * Hologram projector (Iana-style).
 * Deploys a controllable decoy copying the player's skin, armor, and weapon.
 * Short cooldown on safe cancel (SHIFT); longer cooldown if destroyed.
 */
public class HoloDecoyItem extends Item {
    public HoloDecoyItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (level.isClientSide()) {
            return InteractionResultHolder.sidedSuccess(stack, true);
        }

        if (player instanceof ServerPlayer serverPlayer) {
            ServerLevel serverLevel = (ServerLevel) level;
            if (BreachConfig.HOLO_DECOY_DESTROY_ON_MUTE.get()
                    && MuteManager.isBlockJammed(serverLevel, serverPlayer.blockPosition())) {
                serverPlayer.displayClientMessage(Component.translatable("msg.breachable.signal_jammed"), true);
                level.playSound(null, serverPlayer.blockPosition(), SoundEvents.NOTE_BLOCK_BASS.value(), SoundSource.PLAYERS, 0.7f, 0.6f);
                return InteractionResultHolder.fail(stack);
            }

            HoloDecoyEntity decoy = DroneManager.deployHoloDecoy(serverLevel, serverPlayer);
            if (decoy != null) {
                level.playSound(null, serverPlayer.blockPosition(), SoundEvents.BEACON_ACTIVATE, SoundSource.PLAYERS, 0.55f, 1.65f);
                return InteractionResultHolder.consume(stack);
            }
        }
        return InteractionResultHolder.pass(stack);
    }
}
