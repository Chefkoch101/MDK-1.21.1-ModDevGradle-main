package com.example.breachable;

import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;

public class MiraItem extends Item {
    public MiraItem(Properties properties) {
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

        boolean placed = MiraManager.tryPlaceWindow(
                serverLevel,
                player,
                context.getClickedPos(),
                context.getClickedFace(),
                context.getItemInHand()
        );

        if (placed) {
            return InteractionResult.CONSUME;
        }

        player.displayClientMessage(Component.translatable("msg.breachable.mira_need_wall"), true);
        return InteractionResult.FAIL;
    }
}