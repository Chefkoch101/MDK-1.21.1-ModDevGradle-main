package com.example.breachable;

import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.level.Level;

/**
 * Tactical Signal Hacker (Dokkaebi-style).
 * Hold right-click to trigger enemy phone calls; targets must crouch still to silence before overload.
 */
public class SignalHackerItem extends Item {
    public SignalHackerItem(Properties properties) {
        super(properties);
    }

    @Override
    public UseAnim getUseAnimation(ItemStack stack) {
        return UseAnim.BOW;
    }

    @Override
    public int getUseDuration(ItemStack stack, LivingEntity entity) {
        return Math.max(10, BreachConfig.SIGNAL_HACKER_HACK_TICKS.get());
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (level.isClientSide()) {
            player.startUsingItem(hand);
            return InteractionResultHolder.consume(stack);
        }

        ServerLevel serverLevel = (ServerLevel) level;
        if (BreachConfig.SIGNAL_HACKER_BLOCKED_BY_MUTE.get() && MuteManager.isBlockJammed(serverLevel, player.blockPosition())) {
            player.displayClientMessage(Component.translatable("msg.breachable.signal_jammed"), true);
            level.playSound(null, player.blockPosition(), SoundEvents.NOTE_BLOCK_BASS.value(), SoundSource.PLAYERS, 0.7f, 0.55f);
            return InteractionResultHolder.fail(stack);
        }

        player.startUsingItem(hand);
        level.playSound(null, player.blockPosition(), SoundEvents.TRIPWIRE_CLICK_ON, SoundSource.PLAYERS, 0.55f, 1.75f);
        return InteractionResultHolder.consume(stack);
    }

    @Override
    public void onUseTick(Level level, LivingEntity livingEntity, ItemStack stack, int remainingUseDuration) {
        if (level.isClientSide() || !(livingEntity instanceof ServerPlayer player)) return;
        ServerLevel serverLevel = (ServerLevel) level;

        if (BreachConfig.SIGNAL_HACKER_BLOCKED_BY_MUTE.get() && MuteManager.isBlockJammed(serverLevel, player.blockPosition())) {
            player.stopUsingItem();
            player.displayClientMessage(Component.translatable("msg.breachable.signal_jammed"), true);
            return;
        }

        int total = getUseDuration(stack, livingEntity);
        int elapsed = total - remainingUseDuration;
        if (elapsed % 6 == 0) {
            level.playSound(null, player.blockPosition(), SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.PLAYERS, 0.45f, 1.35f + (elapsed / (float) Math.max(1, total)) * 0.55f);
        }
        player.displayClientMessage(SignalHackerManager.buildHackBar(elapsed, total), true);
    }

    @Override
    public ItemStack finishUsingItem(ItemStack stack, Level level, LivingEntity livingEntity) {
        if (!level.isClientSide() && livingEntity instanceof ServerPlayer player) {
            boolean triggered = SignalHackerManager.triggerHack((ServerLevel) level, player);
            if (triggered) {
                int cd = Math.max(20, BreachConfig.SIGNAL_HACKER_COOLDOWN_TICKS.get());
                player.getCooldowns().addCooldown(this, cd);
            }
        }
        return stack;
    }
}
