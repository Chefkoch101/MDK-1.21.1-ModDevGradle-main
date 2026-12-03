package com.example.breachable;

import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;

public class SuryaGateItem extends Item {
    public SuryaGateItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Level level = context.getLevel();
        Player player = context.getPlayer();
        if (player == null || !Wave8Config.SURYA_ENABLED.get()) return InteractionResult.PASS;

        if (level.isClientSide()) {
            return BarricadeManager.computePreviewBlocks(
                    level, context.getClickedPos(), context.getClickedFace(), player.getDirection()
            ).isEmpty() ? InteractionResult.FAIL : InteractionResult.SUCCESS;
        }

        if (!(player instanceof ServerPlayer serverPlayer)) return InteractionResult.PASS;
        boolean placed = SuryaGateManager.tryPlaceGate(
                (ServerLevel) level,
                serverPlayer,
                context.getClickedPos(),
                context.getClickedFace(),
                context.getItemInHand()
        );
        if (!placed) {
            player.displayClientMessage(Component.translatable("msg.breachable.surya_no_frame"), true);
            return InteractionResult.FAIL;
        }
        return InteractionResult.CONSUME;
    }
}
