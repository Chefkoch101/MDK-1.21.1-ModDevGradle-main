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
 * Heavy royal tactical crown worn in the Helmet slot (Armor 6, Toughness 4.0, KB Resist 0.25).
 * Designates the wearer as the team's KING during a match:
 * - Grants Royal Synergy (-25% cooldown, +20% Pin radius) to the Grandmaster Command Console.
 * - HIGH STAKES: If the King is eliminated during a match round, their team immediately loses by CHECKMATE!
 */
public class KingCrownItem extends ArmorItem {
    public KingCrownItem(Holder<ArmorMaterial> material, Properties properties) {
        super(material, Type.HELMET, properties);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("tooltip.breachable.king_crown.role").withStyle(ChatFormatting.GOLD));
        tooltip.add(Component.translatable("tooltip.breachable.king_crown.risk").withStyle(ChatFormatting.RED));
        tooltip.add(Component.translatable("tooltip.breachable.king_crown.synergy").withStyle(ChatFormatting.AQUA));
    }
}
