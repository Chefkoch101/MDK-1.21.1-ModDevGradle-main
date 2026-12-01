package com.example.breachable;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/** Remote-detonated toxic gas canister (Right-Click throws; Shift+Right-Click or detonator triggers). */
public class GasCanisterItem extends Item {
    public GasCanisterItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);

        // Shortcut: Shift+Right-Click detonates your oldest canister without switching to the detonator
        if (player.isShiftKeyDown()) {
            if (!level.isClientSide()) {
                GasManager.tryDetonateOldest((ServerLevel) level, player);
                player.getCooldowns().addCooldown(this, 10);
            }
            return InteractionResultHolder.sidedSuccess(stack, level.isClientSide());
        }

        level.playSound(null, player.blockPosition(), SoundEvents.SNOWBALL_THROW, SoundSource.PLAYERS, 0.75f, 0.95f);

        if (!level.isClientSide()) {
            GasCanisterEntity canister = new GasCanisterEntity(level, player);
            canister.setItem(stack.copyWithCount(1));
            canister.shootFromRotation(player, player.getXRot(), player.getYRot(), 0.0F,
                    BreachConfig.GAS_THROW_VELOCITY.get().floatValue(), 0.8F);
            level.addFreshEntity(canister);

            if (!player.getAbilities().instabuild) {
                stack.shrink(1);
            }
            player.getCooldowns().addCooldown(this, 12);
        }

        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide());
    }
}
