package com.example.breachable;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.level.Level;

import java.util.List;

/**
 * Life Siphon Whip — "Siphon Breacher" (Wave 31):
 * - Hold Right-Click to lash out with a crimson blood-siphon tether (up to 16 blocks).
 * - Once locked, if the target hides behind soft walls/barricades, the beam stays connected and carves a
 *   shoot-through Chisels & Bits hole directly along the beam! (Reinforced Walls always block it!)
 * - Intel Synergy: Enemies marked by team intel (Drone, Motion Scanner, Footprint Visor, Tactical Scanner, King Pin)
 *   can be latched directly THROUGH breachable soft walls for 5.0 seconds after being marked!
 */
public class SiphonWhipItem extends Item {
    public SiphonWhipItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (!Wave8Config.SIPHON_WHIP_ENABLED.get() || player.getCooldowns().isOnCooldown(this)) {
            return InteractionResultHolder.fail(stack);
        }
        player.startUsingItem(hand);
        if (level.isClientSide()) {
            SiphonWhipClientRenderer.triggerLocalWhipCrack();
        } else if (level instanceof ServerLevel sl && player instanceof ServerPlayer sp) {
            SiphonWhipManager.beginLash(sl, sp);
        }
        return InteractionResultHolder.consume(stack);
    }

    @Override
    public int getUseDuration(ItemStack stack, LivingEntity entity) {
        return 72000;
    }

    @Override
    public UseAnim getUseAnimation(ItemStack stack) {
        return UseAnim.NONE;
    }

    @Override
    public void onUseTick(Level level, LivingEntity entity, ItemStack stack, int remainingUseTicks) {
        if (!level.isClientSide() && level instanceof ServerLevel sl && entity instanceof ServerPlayer sp) {
            SiphonWhipManager.tickChannel(sl, sp);
        }
    }

    @Override
    public void releaseUsing(ItemStack stack, Level level, LivingEntity entity, int timeCharged) {
        if (entity instanceof Player player) {
            int cd = Math.max(0, Wave8Config.SIPHON_WHIP_RELEASE_COOLDOWN_TICKS.get());
            if (cd > 0) {
                player.getCooldowns().addCooldown(this, cd);
            }
        }
        if (!level.isClientSide() && level instanceof ServerLevel sl && entity instanceof ServerPlayer sp) {
            SiphonWhipManager.stopTether(sl, sp, false);
        }
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        double range = Wave8Config.SIPHON_WHIP_RANGE.get();
        double heal = Wave8Config.SIPHON_WHIP_HEAL_PER_SEC.get();
        tooltip.add(Component.translatable("tooltip.breachable.siphon_whip.use", String.format("%.0f", range)).withStyle(ChatFormatting.RED));
        tooltip.add(Component.translatable("tooltip.breachable.siphon_whip.drain", String.format("%.1f", heal)).withStyle(ChatFormatting.LIGHT_PURPLE));
        if (Wave8Config.SIPHON_WHIP_WALL_BREACH_ENABLED.get()) {
            double markSec = Wave8Config.SIPHON_WHIP_MARKED_WALL_LATCH_TICKS.get() / 20.0;
            tooltip.add(Component.translatable("tooltip.breachable.siphon_whip.breacher", String.format("%.0f", markSec)).withStyle(ChatFormatting.GOLD));
        } else {
            tooltip.add(Component.translatable("tooltip.breachable.siphon_whip.los").withStyle(ChatFormatting.GRAY));
        }
    }
}
