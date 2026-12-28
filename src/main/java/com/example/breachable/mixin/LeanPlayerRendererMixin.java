package com.example.breachable.mixin;

import com.example.breachable.LeanClientController;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Prevents LeanHumanoidModelMixin from tilting or shifting the player's arms during
 * first-person hand rendering (PlayerRenderer.renderRightHand / renderLeftHand, used by Vanilla & TaCZ).
 */
@Mixin(PlayerRenderer.class)
public abstract class LeanPlayerRendererMixin {

    @Inject(method = "renderRightHand", at = @At("HEAD"))
    private void breachable$beforeRightHand(
            PoseStack poseStack,
            MultiBufferSource buffer,
            int combinedLight,
            AbstractClientPlayer player,
            CallbackInfo ci
    ) {
        LeanClientController.enterFirstPersonHandRender();
    }

    @Inject(method = "renderRightHand", at = @At("RETURN"))
    private void breachable$afterRightHand(
            PoseStack poseStack,
            MultiBufferSource buffer,
            int combinedLight,
            AbstractClientPlayer player,
            CallbackInfo ci
    ) {
        LeanClientController.exitFirstPersonHandRender();
    }

    @Inject(method = "renderLeftHand", at = @At("HEAD"))
    private void breachable$beforeLeftHand(
            PoseStack poseStack,
            MultiBufferSource buffer,
            int combinedLight,
            AbstractClientPlayer player,
            CallbackInfo ci
    ) {
        LeanClientController.enterFirstPersonHandRender();
    }

    @Inject(method = "renderLeftHand", at = @At("RETURN"))
    private void breachable$afterLeftHand(
            PoseStack poseStack,
            MultiBufferSource buffer,
            int combinedLight,
            AbstractClientPlayer player,
            CallbackInfo ci
    ) {
        LeanClientController.exitFirstPersonHandRender();
    }
}
