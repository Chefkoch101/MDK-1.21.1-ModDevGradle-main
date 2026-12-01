package com.example.breachable;

import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/** Throwable sticky recon cam (Valkyrie-style), accessible via the camera tablet. */
public class StickyCamItem extends Item {
    public StickyCamItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        level.playSound(null, player.blockPosition(), SoundEvents.SNOWBALL_THROW, SoundSource.PLAYERS, 0.75f, 1.25f);

        if (!level.isClientSide()) {
            StickyCamProjectileEntity proj = new StickyCamProjectileEntity(level, player);
            proj.setItem(stack.copyWithCount(1));
            proj.shootFromRotation(player, player.getXRot(), player.getYRot(), 0.0F,
                    BreachConfig.STICKY_CAM_THROW_VELOCITY.get().floatValue(), 0.8F);
            level.addFreshEntity(proj);

            if (!player.getAbilities().instabuild) {
                stack.shrink(1);
            }
            player.getCooldowns().addCooldown(this, 15);
        }

        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide());
    }
}
