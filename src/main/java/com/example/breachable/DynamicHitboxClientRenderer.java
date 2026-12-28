package com.example.breachable;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.entity.player.Player;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLivingEvent;

import java.util.List;

/**
 * Standalone F3+B debug visualizer for DynamicHitboxManager when MedSystem is NOT installed.
 * (When MedSystem IS installed, MedSystem's own EntityRenderDispatcherMixin renders the 7 colored boxes
 * directly from our MedSystemLimbHitboxMixin transforms, so nothing ever renders twice.)
 */
@EventBusSubscriber(modid = Breachable.MOD_ID, bus = EventBusSubscriber.Bus.GAME, value = Dist.CLIENT)
public final class DynamicHitboxClientRenderer {
    private DynamicHitboxClientRenderer() {}

    @SubscribeEvent
    public static void onRenderLivingPost(RenderLivingEvent.Post<?, ?> event) {
        if (!DynamicHitboxManager.isEnabled()) return;
        if (MedSystemCompat.isLoaded() && Wave8Config.DYN_HITBOX_SYNC_MEDSYSTEM.get()) return;
        if (!(event.getEntity() instanceof Player player)) return;
        if (player.isSpectator() || player.isInvisible()) return;

        Minecraft mc = Minecraft.getInstance();
        if (!mc.getEntityRenderDispatcher().shouldRenderHitBoxes()) return;

        List<DynamicHitboxManager.LimbBox> localLimbs = DynamicHitboxManager.computeNativeLocalLimbBoxes(player);
        if (localLimbs.isEmpty()) return;

        PoseStack poseStack = event.getPoseStack();
        VertexConsumer vc = event.getMultiBufferSource().getBuffer(RenderType.lines());

        for (DynamicHitboxManager.LimbBox lb : localLimbs) {
            float r, g, b;
            switch (lb.code()) {
                case "head" -> { r = 1.0f; g = 0.15f; b = 0.15f; }
                case "body" -> { r = 1.0f; g = 0.90f; b = 0.15f; }
                case "stomach" -> { r = 0.20f; g = 0.95f; b = 0.25f; }
                case "left_arm", "right_arm" -> { r = 0.15f; g = 0.90f; b = 1.0f; }
                default -> { r = 0.25f; g = 0.45f; b = 1.0f; }
            }
            LevelRenderer.renderLineBox(poseStack, vc, lb.box(), r, g, b, 1.0f);
        }
    }
}
