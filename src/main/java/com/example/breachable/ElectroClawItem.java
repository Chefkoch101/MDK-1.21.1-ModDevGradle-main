package com.example.breachable;

import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * Throwable remote electrification gadget (Kaid-inspired Electroclaw):
 * Sticks to walls, floors, ceilings, and hatch undersides, arms after a short delay,
 * and electrifies all reinforced walls/hatches, shields, armored barricades, and razor wire in a 3D sphere!
 */
public class ElectroClawItem extends Item {
    public ElectroClawItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (!Wave8Config.ELECTRO_CLAW_ENABLED.get()) {
            return InteractionResultHolder.fail(stack);
        }
        if (!level.isClientSide()) {
            ElectroClawEntity entity = new ElectroClawEntity(Breachable.ELECTRO_CLAW_ENTITY.get(), level);
            Vec3 eye = player.getEyePosition();
            Vec3 look = player.getLookAngle().normalize();
            double vel = Wave8Config.ELECTRO_CLAW_THROW_VELOCITY.get();
            entity.setPos(eye.x + look.x * 0.42, eye.y + look.y * 0.42 - 0.08, eye.z + look.z * 0.42);
            entity.setDeltaMovement(look.scale(vel));
            String team = player.getTeam() != null ? player.getTeam().getName() : MatchManager.getPlayerTeam(player.getUUID());
            entity.initOwner(player.getUUID(), team);
            level.addFreshEntity(entity);

            level.playSound(null, player.blockPosition(), SoundEvents.SNOWBALL_THROW, SoundSource.PLAYERS, 0.75F, 1.15F);
            level.playSound(null, player.blockPosition(), SoundEvents.IRON_TRAPDOOR_OPEN, SoundSource.PLAYERS, 0.45F, 1.55F);
            if (!player.getAbilities().instabuild) {
                stack.shrink(1);
            }
            player.getCooldowns().addCooldown(this, 10);
        }
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide());
    }
}
