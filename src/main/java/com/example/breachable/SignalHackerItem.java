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
        return UseAnim.NONE;
    }

    @Override
    public int getUseDuration(ItemStack stack, LivingEntity entity) {
        // Guarantee at least 48 ticks (2.4s) so the 5-target tap + Logic Bomb animation plays smoothly even with older configs
        return Math.max(48, BreachConfig.SIGNAL_HACKER_HACK_TICKS.get());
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
            applyFailedCooldown(player);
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
            applyFailedCooldown(player);
            return;
        }

        int total = getUseDuration(stack, livingEntity);
        int elapsed = total - remainingUseDuration;
        // Crisp ascending touchscreen tap sounds synced with each target selection & confirm click
        int stepInterval = Math.max(3, total / 6);
        if (elapsed > 2 && elapsed % stepInterval == 0) {
            float pitch = 1.25f + (elapsed / (float) Math.max(1, total)) * 0.70f;
            level.playSound(null, player.blockPosition(), SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.PLAYERS, 0.55f, pitch);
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
            } else {
                applyFailedCooldown(player);
            }
        }
        return stack;
    }

    @Override
    public void releaseUsing(ItemStack stack, Level level, LivingEntity livingEntity, int timeCharged) {
        if (!level.isClientSide() && livingEntity instanceof ServerPlayer player) {
            applyFailedCooldown(player);
        }
    }

    private void applyFailedCooldown(Player player) {
        int failCd = Math.max(0, BreachConfig.SIGNAL_HACKER_FAIL_COOLDOWN_TICKS.get());
        if (failCd > 0) {
            player.getCooldowns().addCooldown(this, failCd);
        }
    }
}
