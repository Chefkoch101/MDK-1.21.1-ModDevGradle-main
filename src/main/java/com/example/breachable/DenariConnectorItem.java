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

public class DenariConnectorItem extends Item {
    public DenariConnectorItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (!Wave8Config.DENARI_ENABLED.get()) {
            return InteractionResultHolder.fail(stack);
        }
        if (!level.isClientSide()) {
            DenariConnectorEntity entity = new DenariConnectorEntity(Breachable.DENARI_CONNECTOR_ENTITY.get(), level);
            Vec3 eye = player.getEyePosition();
            Vec3 look = player.getLookAngle().normalize();
            double vel = Wave8Config.DENARI_THROW_VELOCITY.get();
            entity.setPos(eye.x + look.x * 0.4, eye.y + look.y * 0.4 - 0.1, eye.z + look.z * 0.4);
            entity.setDeltaMovement(look.scale(vel));
            String team = player.getTeam() != null ? player.getTeam().getName() : MatchManager.getPlayerTeam(player.getUUID());
            entity.initOwner(player.getUUID(), team);
            level.addFreshEntity(entity);

            level.playSound(null, player.blockPosition(), SoundEvents.SNOWBALL_THROW, SoundSource.PLAYERS, 0.7f, 1.35f);
            if (!player.getAbilities().instabuild) {
                stack.shrink(1);
            }
            player.getCooldowns().addCooldown(this, 8);
        }
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide());
    }
}
