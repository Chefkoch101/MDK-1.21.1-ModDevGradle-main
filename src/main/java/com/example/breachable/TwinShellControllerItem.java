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
 * Twin-Shell Controller (Skopos-style).
 * Right-click to deploy your backup shell; hold right-click to transfer consciousness and swap shells.
 */
public class TwinShellControllerItem extends Item {
    public TwinShellControllerItem(Properties properties) {
        super(properties);
    }

    @Override
    public UseAnim getUseAnimation(ItemStack stack) {
        return UseAnim.BOW;
    }

    @Override
    public int getUseDuration(ItemStack stack, LivingEntity entity) {
        return Math.max(10, BreachConfig.TWIN_SHELL_SWAP_TICKS.get());
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (level.isClientSide()) {
            return InteractionResultHolder.sidedSuccess(stack, true);
        }
        if (!(player instanceof ServerPlayer sp)) return InteractionResultHolder.pass(stack);
        ServerLevel sl = (ServerLevel) level;

        TwinShellEntity shell = TwinShellManager.getShell(sl, sp);
        if (shell == null) {
            boolean deployed = TwinShellManager.tryDeployShell(sl, sp);
            if (deployed) {
                sp.getCooldowns().addCooldown(this, 20);
                return InteractionResultHolder.consume(stack);
            }
            return InteractionResultHolder.fail(stack);
        }

        if (!TwinShellManager.canStartSwap(sl, sp, shell)) {
            return InteractionResultHolder.fail(stack);
        }

        TwinShellManager.markChannelStart(sp);
        sp.startUsingItem(hand);
        sl.playSound(null, sp.blockPosition(), SoundEvents.TRIPWIRE_CLICK_ON, SoundSource.PLAYERS, 0.55f, 1.55f);
        sl.playSound(null, shell.blockPosition(), SoundEvents.BEACON_ACTIVATE, SoundSource.PLAYERS, 0.7f, 1.4f);
        return InteractionResultHolder.consume(stack);
    }

    @Override
    public void onUseTick(Level level, LivingEntity living, ItemStack stack, int remainingUseDuration) {
        if (level.isClientSide() || !(living instanceof ServerPlayer sp)) return;
        ServerLevel sl = (ServerLevel) level;

        TwinShellEntity shell = TwinShellManager.getShell(sl, sp);
        if (shell == null || !TwinShellManager.validateChannelTick(sl, sp, shell)) {
            sp.stopUsingItem();
            TwinShellManager.clearChannelStart(sp);
            return;
        }

        int total = getUseDuration(stack, living);
        int elapsed = total - remainingUseDuration;
        if (elapsed % 6 == 0) {
            float pitch = 1.1f + (elapsed / (float) Math.max(1, total)) * 0.7f;
            sl.playSound(null, shell.blockPosition(), SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.PLAYERS, 0.65f, pitch);
            TwinShellManager.spawnWarmupSparks(sl, shell);
        }
        sp.displayClientMessage(TwinShellManager.buildTransferBar(elapsed, total), true);
    }

    @Override
    public void releaseUsing(ItemStack stack, Level level, LivingEntity living, int timeCharged) {
        if (!level.isClientSide() && living instanceof ServerPlayer sp) {
            TwinShellManager.clearChannelStart(sp);
            sp.displayClientMessage(Component.translatable("msg.breachable.twin_shell_cancelled"), true);
        }
    }

    @Override
    public ItemStack finishUsingItem(ItemStack stack, Level level, LivingEntity living) {
        if (!level.isClientSide() && living instanceof ServerPlayer sp) {
            TwinShellManager.clearChannelStart(sp);
            boolean swapped = TwinShellManager.executeSwap((ServerLevel) level, sp);
            if (swapped) {
                int cd = Math.max(10, BreachConfig.TWIN_SHELL_SWAP_COOLDOWN_TICKS.get());
                sp.getCooldowns().addCooldown(this, cd);
            }
        }
        return stack;
    }
}
