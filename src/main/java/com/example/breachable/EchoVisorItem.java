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
 * Heavy armored full-face 3D NeuraLink Echo Visor (Helmet slot: 7 Armor, 5.0 Toughness, 0.30 KB Resist).
 * Renders the wearer completely blind to normal light while replacing vision with a NeuraLink acoustic sonar:
 * - Permanent close-range room edge sonar + active [H] Echo-Ping wave
 * - Full through-wall 3D acoustic wallhack on ALL footsteps, gunshots, explosions, drones, gadgets & enemy scanners
 * - Always-on cyan NeuraLink outlines & names for teammates
 * - Blocks all IR/Thermal optics (normal red-dot/ACOG reticles stay usable)
 * - MATCH LOCK: Once equipped/carried in a live match round, the blindness & sonar remain locked until round end!
 */
public class EchoVisorItem extends ArmorItem {
    public EchoVisorItem(Holder<ArmorMaterial> material, Properties properties) {
        super(material, Type.HELMET, properties);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("tooltip.breachable.echo_visor.armor").withStyle(ChatFormatting.AQUA));
        tooltip.add(Component.translatable("tooltip.breachable.echo_visor.sonar").withStyle(ChatFormatting.GOLD));
        tooltip.add(Component.translatable("tooltip.breachable.echo_visor.lock").withStyle(ChatFormatting.RED));
        tooltip.add(Component.translatable("tooltip.breachable.echo_visor.ir_block").withStyle(ChatFormatting.GRAY));
    }
}
