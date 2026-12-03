package com.example.breachable;

import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;

/**
 * R6-style Wooden Barricade & Castle Armored Panel:
 * Hold Right-Click on a doorframe/window (1.8s Wood / 2.3s Castle) to pull the slats downward and nail both sides in.
 * Releasing early cancels cleanly without leaving partial planks behind.
 */
public class BarricadeItem extends Item {
    public static final int WOOD_DEPLOY_TICKS = 36;   // 1.8 seconds
    public static final int CASTLE_DEPLOY_TICKS = 46; // 2.3 seconds

    private final boolean armored;

    public BarricadeItem(Properties properties, boolean armored) {
        super(properties);
        this.armored = armored;
    }

    public boolean isArmored() {
        return armored;
    }

    @Override
    public UseAnim getUseAnimation(ItemStack stack) {
        return UseAnim.NONE;
    }

    @Override
    public int getUseDuration(ItemStack stack, LivingEntity entity) {
        return armored ? CASTLE_DEPLOY_TICKS : WOOD_DEPLOY_TICKS;
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Level level = context.getLevel();
        Player player = context.getPlayer();
        if (player == null) return InteractionResult.PASS;

        if (level.isClientSide()) {
            if (BarricadeManager.computePreviewBlocks(
                    level, context.getClickedPos(), context.getClickedFace(), player.getDirection()).isEmpty()) {
                return InteractionResult.FAIL;
            }
            player.startUsingItem(context.getHand());
            return InteractionResult.CONSUME;
        }

        ServerLevel serverLevel = (ServerLevel) level;
        if (!(player instanceof ServerPlayer serverPlayer)) return InteractionResult.PASS;

        boolean started = BarricadeManager.beginChannelDeployment(
                serverLevel,
                serverPlayer,
                context.getClickedPos(),
                context.getClickedFace(),
                this.armored
        );
        if (!started) {
            player.displayClientMessage(Component.translatable("msg.breachable.barricade_no_frame"), true);
            return InteractionResult.FAIL;
        }

        player.startUsingItem(context.getHand());
        return InteractionResult.CONSUME;
    }

    @Override
    public void onUseTick(Level level, LivingEntity livingEntity, ItemStack stack, int remainingUseDuration) {
        if (level.isClientSide() || !(livingEntity instanceof ServerPlayer player)) return;
        int total = getUseDuration(stack, livingEntity);
        int elapsed = total - remainingUseDuration;
        BarricadeManager.onChannelTick((ServerLevel) level, player, elapsed, total);
    }

    @Override
    public ItemStack finishUsingItem(ItemStack stack, Level level, LivingEntity livingEntity) {
        if (!level.isClientSide() && livingEntity instanceof ServerPlayer player) {
            BarricadeManager.completeChannelDeployment((ServerLevel) level, player, stack);
        }
        return stack;
    }

    @Override
    public void releaseUsing(ItemStack stack, Level level, LivingEntity livingEntity, int timeCharged) {
        if (!level.isClientSide() && livingEntity instanceof ServerPlayer player) {
            BarricadeManager.cancelChannelDeployment((ServerLevel) level, player, true);
        }
    }
}
