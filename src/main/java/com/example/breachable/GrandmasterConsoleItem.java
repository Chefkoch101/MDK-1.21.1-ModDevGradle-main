package com.example.breachable;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;

import java.util.List;

/**
 * Grandmaster Command Console (Idee 4 — King's Tactical Chess Commands):
 * - Shift + Right-Click: Cycle command mode (0 = Gambit Tempo / Opferzug, 1 = Tactical Pin / Fesselung)
 * - Right-Click: Execute the selected team command!
 */
public class GrandmasterConsoleItem extends Item {
    public GrandmasterConsoleItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (!Wave8Config.KING_KIT_ENABLED.get()) {
            return InteractionResultHolder.fail(stack);
        }
        if (!level.isClientSide() && player instanceof ServerPlayer sp) {
            if (player.isShiftKeyDown()) {
                KingManager.cycleCommandMode(sp);
            } else {
                KingManager.triggerCommand(sp, stack);
            }
        }
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide());
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("tooltip.breachable.grandmaster_console.use").withStyle(ChatFormatting.GOLD));
        tooltip.add(Component.translatable("tooltip.breachable.grandmaster_console.tempo").withStyle(ChatFormatting.AQUA));
        tooltip.add(Component.translatable("tooltip.breachable.grandmaster_console.pin").withStyle(ChatFormatting.YELLOW));
    }
}
