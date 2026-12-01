package com.example.breachable;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;

public class DeployableShieldItem extends Item {
    public DeployableShieldItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Level level = context.getLevel();
        Player player = context.getPlayer();
        if (player == null) return InteractionResult.PASS;
        if (level.isClientSide()) return InteractionResult.SUCCESS;

        boolean placed = ShieldManager.tryPlaceShield(
                (ServerLevel) level,
                player,
                context.getClickedPos(),
                context.getClickedFace(),
                context.getItemInHand()
        );
        return placed ? InteractionResult.CONSUME : InteractionResult.PASS;
    }
}