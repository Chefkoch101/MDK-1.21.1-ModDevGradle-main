package com.example.breachable;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

public class RiftClawsItemRenderer extends BlockEntityWithoutLevelRenderer {
    private static RiftClawsItemRenderer instance;
    @Nullable
    private RiftClawsModel model;

    private RiftClawsItemRenderer() {
        super(Minecraft.getInstance().getBlockEntityRenderDispatcher(), Minecraft.getInstance().getEntityModels());
    }

    public static RiftClawsItemRenderer getInstance() {
        if (instance == null) {
            instance = new RiftClawsItemRenderer();
        }
        return instance;
    }

    public static void invalidateModel() {
        if (instance != null) {
            instance.model = null;
        }
    }

    private RiftClawsModel getOrBakeModel() {
        if (this.model == null) {
            this.model = new RiftClawsModel(Minecraft.getInstance().getEntityModels().bakeLayer(RiftClawsModel.LAYER_LOCATION));
        }
        return this.model;
    }

    /** Direct 3D claw render helper used by TacticalAnimationClient's dual-claw first-person slash animation. */
    public void renderClawDirect(
            PoseStack poseStack,
            MultiBufferSource buffer,
            int packedLight,
            int packedOverlay,
            boolean slashing,
            float slashProgress,
            float pulse
    ) {
        RiftClawsModel clawModel = getOrBakeModel();
        clawModel.setupPose(slashing, slashProgress, pulse);
        VertexConsumer vc = buffer.getBuffer(RenderType.entityCutoutNoCull(RiftClawsModel.TEXTURE));
        clawModel.renderToBuffer(poseStack, vc, LightTexture.FULL_BRIGHT, packedOverlay, 0xFFFFFFFF);
    }

    @Override
    public void renderByItem(
            ItemStack stack,
            ItemDisplayContext displayContext,
            PoseStack poseStack,
            MultiBufferSource buffer,
            int packedLight,
            int packedOverlay
    ) {
        RiftClawsModel clawModel = getOrBakeModel();

        boolean slashing = false;
        float slashProgress = 0.0F;
        if (displayContext == ItemDisplayContext.THIRD_PERSON_RIGHT_HAND
                || displayContext == ItemDisplayContext.THIRD_PERSON_LEFT_HAND) {
            Player actor = TacticalAnimationClient.getCurrentRenderingPlayer();
            if (actor != null && actor.swinging) {
                slashing = true;
                slashProgress = actor.attackAnim;
            }
        }

        float pulse = 0.5F + 0.5F * Mth.sin(System.currentTimeMillis() * 0.012F);
        clawModel.setupPose(slashing, slashProgress, pulse);

        poseStack.pushPose();
        poseStack.translate(0.5F, 0.48F, 0.55F);
        if (displayContext == ItemDisplayContext.GUI) {
            poseStack.scale(0.88F, 0.88F, 0.88F);
        }
        poseStack.scale(-1.0F, -1.0F, 1.0F);

        VertexConsumer vc = buffer.getBuffer(RenderType.entityCutoutNoCull(RiftClawsModel.TEXTURE));
        clawModel.renderToBuffer(poseStack, vc, LightTexture.FULL_BRIGHT, packedOverlay, 0xFFFFFFFF);
        poseStack.popPose();
    }
}
