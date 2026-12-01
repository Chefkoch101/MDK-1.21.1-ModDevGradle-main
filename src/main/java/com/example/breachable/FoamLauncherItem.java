package com.example.breachable;

import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.stats.Stats;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

public class FoamLauncherItem extends Item {
    public FoamLauncherItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);

        level.playSound(
                null,
                player.getX(), player.getY(), player.getZ(),
                SoundEvents.SLIME_SQUISH,
                SoundSource.PLAYERS,
                0.85f,
                1.25f
        );
        level.playSound(
                null,
                player.getX(), player.getY(), player.getZ(),
                SoundEvents.PISTON_EXTEND,
                SoundSource.PLAYERS,
                0.55f,
                1.5f
        );

        player.getCooldowns().addCooldown(this, BreachConfig.FOAM_COOLDOWN_TICKS.get());

        if (!level.isClientSide()) {
            FoamBlobEntity blob = new FoamBlobEntity(level, player);
            blob.shootFromRotation(player, player.getXRot(), player.getYRot(), 0.0F, 1.55F, 1.5F);
            level.addFreshEntity(blob);
        }

        player.awardStat(Stats.ITEM_USED.get(this));
        if (!player.getAbilities().instabuild) {
            EquipmentSlot slot = (hand == InteractionHand.MAIN_HAND) ? EquipmentSlot.MAINHAND : EquipmentSlot.OFFHAND;
            stack.hurtAndBreak(1, player, slot);
        }

        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide());
    }
}