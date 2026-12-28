package com.example.breachable;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;

import java.util.List;

/** High-explosive anti-materiel shell fired by the M99-HE Breaching Sniper. */
public class ExplosiveShellItem extends Item {
    public ExplosiveShellItem(Properties properties) {
        super(properties);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("tooltip.breachable.explosive_shell").withStyle(ChatFormatting.GRAY));
    }
}
