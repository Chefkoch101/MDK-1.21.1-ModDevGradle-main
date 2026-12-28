package com.example.breachable;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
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
 * Wendigo Blood Totem (ATK Folklore Finisher — Wave 29):
 * Right-Click to awaken Blood Scent (10s duration):
 * - Full-HP enemies stay completely hidden (fair!).
 * - Wounded (<75% HP) or MedSystem-bleeding enemies emit rising 3D crimson blood-vapor trails visible ONLY to you!
 * - Grants Bloodlust Speed I while pursuing a fresh blood trail!
 */
public class WendigoTotemItem extends Item {
    public WendigoTotemItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (!Wave8Config.WENDIGO_ENABLED.get() || player.getCooldowns().isOnCooldown(this)) {
            return InteractionResultHolder.fail(stack);
        }
        if (!level.isClientSide() && level instanceof ServerLevel sl && player instanceof ServerPlayer sp) {
            if (WendigoManager.tryActivate(sl, sp, this)) {
                return InteractionResultHolder.success(stack);
            }
            return InteractionResultHolder.fail(stack);
        }
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide());
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        int durSec = Math.round(Wave8Config.WENDIGO_DURATION_TICKS.get() / 20.0F);
        int hpPct = Math.round(Wave8Config.WENDIGO_WOUNDED_HP_THRESHOLD.get().floatValue() * 100.0F);
        tooltip.add(Component.translatable("tooltip.breachable.wendigo_totem.use", durSec).withStyle(ChatFormatting.RED));
        tooltip.add(Component.translatable("tooltip.breachable.wendigo_totem.scent", hpPct).withStyle(ChatFormatting.GOLD));
        tooltip.add(Component.translatable("tooltip.breachable.wendigo_totem.counter").withStyle(ChatFormatting.GRAY));
    }
}
