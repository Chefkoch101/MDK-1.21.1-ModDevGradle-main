package com.example.breachable;

import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.Level;

import java.util.List;

/**
 * M99-HE Anti-Materiel Breaching Sniper Rifle:
 * - Right-Click (hold): ADS Thermal Sniper Scope (toggle thermal with V)
 * - Left-Click: Fires high-damage explosive breaching shell (both hip-fire and while scoped)
 * - R key: Reloads using Explosive Shells (breachable:explosive_shell)
 */
public class BreachSniperItem extends Item {
    private static final String TAG_AMMO = "breach_sniper_ammo";
    private static final String TAG_INIT = "breach_sniper_init";

    public BreachSniperItem(Properties properties) {
        super(properties);
    }

    public static int getLoadedAmmo(ItemStack stack) {
        if (stack.isEmpty() || !(stack.getItem() instanceof BreachSniperItem)) return 0;
        CompoundTag tag = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        int maxMag = Math.max(1, Wave8Config.SNIPER_MAGAZINE_SIZE.get());
        if (!tag.getBoolean(TAG_INIT)) {
            return maxMag;
        }
        return Math.max(0, Math.min(maxMag, tag.getInt(TAG_AMMO)));
    }

    public static void setLoadedAmmo(ItemStack stack, int ammo) {
        if (stack.isEmpty() || !(stack.getItem() instanceof BreachSniperItem)) return;
        int maxMag = Math.max(1, Wave8Config.SNIPER_MAGAZINE_SIZE.get());
        int clamped = Math.max(0, Math.min(maxMag, ammo));
        CompoundTag tag = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        tag.putBoolean(TAG_INIT, true);
        tag.putInt(TAG_AMMO, clamped);
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
    }

    public static void ensureInitialized(ItemStack stack) {
        if (stack.isEmpty() || !(stack.getItem() instanceof BreachSniperItem)) return;
        CompoundTag tag = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        if (!tag.getBoolean(TAG_INIT)) {
            tag.putBoolean(TAG_INIT, true);
            tag.putInt(TAG_AMMO, Math.max(1, Wave8Config.SNIPER_MAGAZINE_SIZE.get()));
            stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        }
    }

    @Override
    public void inventoryTick(ItemStack stack, Level level, Entity entity, int slotId, boolean isSelected) {
        if (!level.isClientSide()) {
            ensureInitialized(stack);
        }
    }

    @Override
    public UseAnim getUseAnimation(ItemStack stack) {
        return UseAnim.NONE;
    }

    @Override
    public int getUseDuration(ItemStack stack, LivingEntity entity) {
        return 72000;
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (!Wave8Config.SNIPER_ENABLED.get()) {
            return InteractionResultHolder.fail(stack);
        }
        if (hand != InteractionHand.MAIN_HAND) {
            return InteractionResultHolder.pass(stack);
        }
        player.startUsingItem(hand);
        return InteractionResultHolder.consume(stack);
    }

    @Override
    public boolean shouldCauseReequipAnimation(ItemStack oldStack, ItemStack newStack, boolean slotChanged) {
        return slotChanged || oldStack.getItem() != newStack.getItem();
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        int loaded = getLoadedAmmo(stack);
        int maxMag = Math.max(1, Wave8Config.SNIPER_MAGAZINE_SIZE.get());
        tooltip.add(Component.translatable("tooltip.breachable.breach_sniper_ammo", loaded, maxMag).withStyle(ChatFormatting.GOLD));
        tooltip.add(Component.translatable("tooltip.breachable.breach_sniper_controls").withStyle(ChatFormatting.GRAY));
    }
}
