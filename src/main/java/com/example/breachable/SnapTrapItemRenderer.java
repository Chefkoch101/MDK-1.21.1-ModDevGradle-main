package com.example.breachable;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

public class SnapTrapItemRenderer extends BlockEntityWithoutLevelRenderer {
    private static SnapTrapItemRenderer instance;
    @Nullable
    private SnapTrapModel model;

    private SnapTrapItemRenderer() {
        super(Minecraft.getInstance().getBlockEntityRenderDispatcher(), Minecraft.getInstance().getEntityModels());
    }

    public static SnapTrapItemRenderer getInstance() {
        if (instance == null) {
            instance = new SnapTrapItemRenderer();
        }
        return instance;
    }

    public static void invalidateModel() {
        if (instance != null) {
            instance.model = null;
        }
    }

    private SnapTrapModel getOrBakeModel() {
        if (this.model == null) {
            this.model = new SnapTrapModel(Minecraft.getInstance().getEntityModels().bakeLayer(SnapTrapModel.LAYER_LOCATION));
        }
        return this.model;
    }

    /** Direct 3D render helper used by TacticalAnimationClient's two-handed floor placement animation. */
    public void renderMatDirect(
            PoseStack poseStack,
            MultiBufferSource buffer,
            int packedLight,
            int packedOverlay,
            float openFraction,
            float platePress
    ) {
        SnapTrapModel m = getOrBakeModel();
        m.setOpenFraction(openFraction, platePress);
        VertexConsumer vc = buffer.getBuffer(RenderType.entityCutoutNoCull(SnapTrapModel.TEXTURE));
        m.renderToBuffer(poseStack, vc, packedLight, packedOverlay, 0xFFFFFFFF);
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
        SnapTrapModel m = getOrBakeModel();
        float open = (displayContext == ItemDisplayContext.GUI) ? 1.0F : 0.25F;
        m.setOpenFraction(open, 0.0F);

        poseStack.pushPose();
        poseStack.translate(0.5F, 0.48F, 0.50F);
        if (displayContext == ItemDisplayContext.GUI) {
            poseStack.mulPose(Axis.XP.rotationDegrees(52.0F));
            poseStack.mulPose(Axis.YP.rotationDegrees(35.0F));
            poseStack.scale(0.85F, 0.85F, 0.85F);
        } else {
            poseStack.mulPose(Axis.XP.rotationDegrees(72.0F));
            poseStack.scale(0.82F, 0.82F, 0.82F);
        }
        poseStack.scale(-1.0F, -1.0F, 1.0F);

        VertexConsumer vc = buffer.getBuffer(RenderType.entityCutoutNoCull(SnapTrapModel.TEXTURE));
        m.renderToBuffer(poseStack, vc, packedLight, packedOverlay, 0xFFFFFFFF);
        poseStack.popPose();
    }
}
