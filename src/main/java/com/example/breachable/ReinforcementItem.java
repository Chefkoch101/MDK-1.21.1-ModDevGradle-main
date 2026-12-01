package com.example.breachable;

import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;

public class ReinforcementItem extends Item {
    public ReinforcementItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Level level = context.getLevel();
        if (!(level instanceof ServerLevel serverLevel)) {
            return InteractionResult.SUCCESS;
        }

        Player player = context.getPlayer();
        if (player == null) return InteractionResult.PASS;

        boolean started = ReinforcementManager.tryStartDeployment(
                serverLevel,
                player,
                context.getClickedPos(),
                context.getClickedFace(),
                context.getItemInHand()
        );

        if (started) {
            return InteractionResult.CONSUME;
        }

        player.displayClientMessage(Component.translatable("msg.breachable.reinforcement_invalid"), true);
        return InteractionResult.FAIL;
    }
}