package com.example.breachable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

public class SiphonDisruptorItem extends Item {
    public SiphonDisruptorItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Level level = context.getLevel();
        Player player = context.getPlayer();
        if (player == null || !Wave8Config.SIPHON_ENABLED.get()) return InteractionResult.PASS;
        if (context.getClickedFace() != Direction.UP) return InteractionResult.FAIL;

        BlockPos placePos = context.getClickedPos().above();
        if (!level.getBlockState(placePos).canBeReplaced()) return InteractionResult.FAIL;

        if (!level.isClientSide()) {
            SiphonDisruptorEntity entity = new SiphonDisruptorEntity(Breachable.SIPHON_DISRUPTOR_ENTITY.get(), level);
            Vec3 click = context.getClickLocation();
            entity.setPos(click.x, placePos.getY(), click.z);
            entity.setYRot(player.getYRot() + 180.0F);
            String team = player.getTeam() != null ? player.getTeam().getName() : MatchManager.getPlayerTeam(player.getUUID());
            entity.initOwner(player.getUUID(), team);
            level.addFreshEntity(entity);

            level.playSound(null, placePos, SoundEvents.IRON_TRAPDOOR_CLOSE, SoundSource.BLOCKS, 1.0f, 0.72f);
            level.playSound(null, placePos, SoundEvents.BEACON_ACTIVATE, SoundSource.BLOCKS, 1.15f, 0.78f);

            if (!player.getAbilities().instabuild) {
                context.getItemInHand().shrink(1);
            }
        }
        return InteractionResult.sidedSuccess(level.isClientSide());
    }
}
