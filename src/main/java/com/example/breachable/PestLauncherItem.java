package com.example.breachable;

import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/**
 * Mozzie-style Pest Launcher:
 * Fires a spider-like Pest Bot that latches onto floors, walls, ceilings, or drone holes
 * and automatically hijacks enemy Recon Drones and unarmed Demolition Drones on approach or direct hit.
 */
public class PestLauncherItem extends Item {
    public PestLauncherItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (!Wave8Config.PEST_ENABLED.get()) {
            if (!level.isClientSide()) {
                player.displayClientMessage(Component.translatable("msg.breachable.pest_disabled"), true);
            }
            return InteractionResultHolder.fail(stack);
        }

        level.playSound(null, player.getX(), player.getY(), player.getZ(),
                SoundEvents.PISTON_EXTEND, SoundSource.PLAYERS, 0.65f, 1.85f);
        level.playSound(null, player.getX(), player.getY(), player.getZ(),
                SoundEvents.CROSSBOW_SHOOT, SoundSource.PLAYERS, 0.55f, 1.65f);

        if (!level.isClientSide()) {
            PestProjectileEntity proj = new PestProjectileEntity(level, player);
            proj.setItem(stack.copyWithCount(1));
            proj.shootFromRotation(player, player.getXRot(), player.getYRot(), 0.0F, 1.85F, 0.35F);
            level.addFreshEntity(proj);

            if (!player.getAbilities().instabuild) {
                stack.shrink(1);
            }
            player.getCooldowns().addCooldown(this, 12);
        }

        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide());
    }
}
