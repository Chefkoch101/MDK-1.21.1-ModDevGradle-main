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
 * Remote Override Drone (ATK):
 * Deploys a mobile tactical hacking drone capable of firing short-range override pulses
 * that convert enemy electronic cameras, traps, laser gates, siphon towers, and bots to your team,
 * or overload non-convertible electronics like shock batteries and signal jammers.
 */
public class OverrideDroneItem extends Item {
    public OverrideDroneItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (level.isClientSide()) {
            return InteractionResultHolder.sidedSuccess(stack, true);
        }
        if (!Wave8Config.OVERRIDE_DRONE_ENABLED.get()) {
            player.displayClientMessage(Component.translatable("msg.breachable.override_drone_disabled"), true);
            return InteractionResultHolder.fail(stack);
        }

        if (player instanceof ServerPlayer serverPlayer) {
            ServerLevel serverLevel = (ServerLevel) level;
            if (MuteManager.isBlockJammed(serverLevel, serverPlayer.blockPosition())) {
                serverPlayer.displayClientMessage(Component.translatable("msg.breachable.signal_jammed"), true);
                level.playSound(null, serverPlayer.blockPosition(), SoundEvents.NOTE_BLOCK_BASS.value(), SoundSource.PLAYERS, 0.7f, 0.6f);
                return InteractionResultHolder.fail(stack);
            }

            OverrideDroneEntity deployed = DroneManager.deployOverrideDrone(serverLevel, serverPlayer);
            if (deployed != null) {
                if (!player.getAbilities().instabuild) {
                    stack.shrink(1);
                }
                player.getCooldowns().addCooldown(this, 20);
                level.playSound(null, player.blockPosition(), SoundEvents.SNOWBALL_THROW, SoundSource.PLAYERS, 0.65f, 1.15f);
                return InteractionResultHolder.consume(stack);
            }
        }
        return InteractionResultHolder.pass(stack);
    }
}
