package com.example.breachable;

import net.minecraft.ChatFormatting;
import net.minecraft.core.Holder;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ArmorMaterial;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;

import java.util.List;

/**
 * Deadeye Tactical Pistol Targeting Visor (Helmet slot — Wave 28b):
 * - 1.3s Lock-On with pistols & clear Line-of-Sight.
 * - Alerts victim via HUD & sound, projects an almost-transparent red targeting laser,
 *   and engages soft Head Aim-Lock once acquired!
 */
public class DeadeyeVisorItem extends ArmorItem {
    public DeadeyeVisorItem(Holder<ArmorMaterial> material, Properties properties) {
        super(material, Type.HELMET, properties);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        double lockSec = Wave8Config.DEADEYE_LOCK_TICKS.get() / 20.0;
        tooltip.add(Component.translatable("tooltip.breachable.deadeye_visor.lock", String.format("%.1f", lockSec)).withStyle(ChatFormatting.RED));
        tooltip.add(Component.translatable("tooltip.breachable.deadeye_visor.assist").withStyle(ChatFormatting.GOLD));
        tooltip.add(Component.translatable("tooltip.breachable.deadeye_visor.warning").withStyle(ChatFormatting.GRAY));
    }
}
