package com.example.breachable;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;

/**
 * Renders the 3D Drone Controller Tablet between both hands whenever a player is piloting a drone/camera,
 * even if they entered via auto-connect without holding the controller item in their active slot.
 */
public class DroneControllerPlayerLayer extends RenderLayer<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> {
    private static ItemStack controllerDisplayStack = ItemStack.EMPTY;

    public DroneControllerPlayerLayer(RenderLayerParent<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> parent) {
        super(parent);
    }

    @Override
    public void render(
            PoseStack poseStack,
            MultiBufferSource buffer,
            int packedLight,
            AbstractClientPlayer player,
            float limbSwing,
            float limbSwingAmount,
            float partialTick,
            float ageInTicks,
            float netHeadYaw,
            float headPitch
    ) {
        if (player.isSpectator() || player.isInvisible()) return;
        if (!TacticalAnimationClient.isPlayerPiloting(player)) return;

        // If the player already holds the 3D Drone Controller in hand, Vanilla's ItemInHandLayer renders it
        if (player.getMainHandItem().is(Breachable.DRONE_CONTROLLER_ITEM.get())
                || player.getOffhandItem().is(Breachable.DRONE_CONTROLLER_ITEM.get())) {
            return;
        }

        if (controllerDisplayStack.isEmpty()) {
            controllerDisplayStack = new ItemStack(Breachable.DRONE_CONTROLLER_ITEM.get());
        }

        poseStack.pushPose();
        this.getParentModel().body.translateAndRotate(poseStack);

        // Position centered between both CROSSBOW_HOLD hands in front of the player's chest
        poseStack.translate(0.0F, 0.36F, -0.46F);
        // Flip upright from PlayerModel space and tilt screen upward toward the pilot's downward 34 deg gaze
        poseStack.mulPose(Axis.ZP.rotationDegrees(180.0F));
        poseStack.mulPose(Axis.XP.rotationDegrees(-50.0F));
        poseStack.scale(0.68F, 0.68F, 0.68F);

        Minecraft.getInstance().getItemRenderer().renderStatic(
                controllerDisplayStack,
                ItemDisplayContext.FIXED,
                packedLight,
                OverlayTexture.NO_OVERLAY,
                poseStack,
                buffer,
                player.level(),
                player.getId()
        );
        poseStack.popPose();
    }
}
