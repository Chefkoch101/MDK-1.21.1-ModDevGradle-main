package com.example.breachable;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;

import java.util.List;

/**
 * "The Bad Doctor" — Cloaked Biotoxin Floor Trap (Wave 32 DEF Gadget):
 * - Right-Click on any solid floor to deploy a near-invisible Biotoxin Injector Pod (arms in 1.0s).
 * - Triggering inflicts 1 random non-lethal Disease (Coughing Fit, Sensitivity Drift, Migraine,
 *   Muscle Weakness, Delirium, or Contagious Fever Aura).
 * - Counterplay: Destroyable by gunfire/EMP/explosions/melee; Diseases are instantly cured by
 *   Tactical Scanner Heal-Scan or King's Gambit Tempo!
 */
public class BadDoctorTrapItem extends Item {
    public BadDoctorTrapItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResult useOn(UseOnContext ctx) {
        Level level = ctx.getLevel();
        if (!Wave8Config.BAD_DOCTOR_ENABLED.get()) return InteractionResult.FAIL;
        if (!(ctx.getPlayer() instanceof ServerPlayer sp)) {
            return level.isClientSide() ? InteractionResult.SUCCESS : InteractionResult.PASS;
        }
        if (sp.getCooldowns().isOnCooldown(this)) return InteractionResult.FAIL;

        Direction face = ctx.getClickedFace();
        if (face != Direction.UP) {
            sp.displayClientMessage(Component.translatable("msg.breachable.bad_doctor.floor_only"), true);
            return InteractionResult.FAIL;
        }

        BlockPos floorPos = ctx.getClickedPos();
        BlockPos trapPos = floorPos.above();
        ServerLevel sl = (ServerLevel) level;
        if (!BadDoctorManager.tryPlaceTrap(sl, sp, floorPos, trapPos, ctx.getClickLocation())) {
            return InteractionResult.FAIL;
        }

        if (!sp.getAbilities().instabuild) {
            ctx.getItemInHand().shrink(1);
        }
        sp.getCooldowns().addCooldown(this, 10);
        return InteractionResult.CONSUME;
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("tooltip.breachable.bad_doctor.place").withStyle(ChatFormatting.GREEN));
        tooltip.add(Component.translatable("tooltip.breachable.bad_doctor.diseases").withStyle(ChatFormatting.YELLOW));
        tooltip.add(Component.translatable("tooltip.breachable.bad_doctor.counter").withStyle(ChatFormatting.AQUA));
    }
}
