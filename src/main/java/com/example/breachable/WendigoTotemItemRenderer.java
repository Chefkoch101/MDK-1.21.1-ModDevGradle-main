package com.example.breachable;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

public class WendigoTotemItemRenderer extends BlockEntityWithoutLevelRenderer {
    private static WendigoTotemItemRenderer instance;
    @Nullable
    private WendigoTotemModel model;

    private WendigoTotemItemRenderer() {
        super(Minecraft.getInstance().getBlockEntityRenderDispatcher(), Minecraft.getInstance().getEntityModels());
    }

    public static WendigoTotemItemRenderer getInstance() {
        if (instance == null) {
            instance = new WendigoTotemItemRenderer();
        }
        return instance;
    }

    public static void invalidateModel() {
        if (instance != null) {
            instance.model = null;
        }
    }

    private WendigoTotemModel getOrBakeModel() {
        if (this.model == null) {
            this.model = new WendigoTotemModel(
                    Minecraft.getInstance().getEntityModels().bakeLayer(WendigoTotemModel.LAYER_LOCATION)
            );
        }
        return this.model;
    }

    @Override
    public void renderByItem(
            ItemStack stack,
            ItemDisplayContext ctx,
            PoseStack poseStack,
            MultiBufferSource buffer,
            int packedLight,
            int packedOverlay
    ) {
        WendigoTotemModel m = getOrBakeModel();
        boolean active = (ctx == ItemDisplayContext.FIRST_PERSON_RIGHT_HAND || ctx == ItemDisplayContext.FIRST_PERSON_LEFT_HAND)
                && WendigoClientState.getLatest().active();

        poseStack.pushPose();
        poseStack.translate(0.5F, 0.5F, 0.5F);
        if (ctx == ItemDisplayContext.GUI) {
            poseStack.translate(0.0F, -0.34F, 0.0F);
            poseStack.mulPose(Axis.YP.rotationDegrees(155.0F));
            poseStack.mulPose(Axis.XP.rotationDegrees(10.0F));
            poseStack.scale(0.84F, 0.84F, 0.84F);
        } else if (ctx == ItemDisplayContext.GROUND) {
            poseStack.translate(0.0F, -0.25F, 0.0F);
            poseStack.scale(0.60F, 0.60F, 0.60F);
        } else if (ctx == ItemDisplayContext.THIRD_PERSON_RIGHT_HAND || ctx == ItemDisplayContext.THIRD_PERSON_LEFT_HAND) {
            poseStack.translate(0.0F, -0.32F, 0.02F);
            poseStack.mulPose(Axis.YP.rotationDegrees(180.0F));
            poseStack.scale(0.85F, 0.85F, 0.85F);
        } else {
            float vib = active ? Mth.sin(System.currentTimeMillis() * 0.024F) * 0.012F : 0.0F;
            poseStack.translate(vib, -0.36F + vib * 0.5F, 0.0F);
            poseStack.mulPose(Axis.YP.rotationDegrees(165.0F));
            poseStack.scale(0.92F, 0.92F, 0.92F);
        }

        VertexConsumer vc = buffer.getBuffer(RenderType.entityCutoutNoCull(WendigoTotemModel.TEXTURE));
        m.renderBody(poseStack, vc, packedLight, packedOverlay);
        m.renderGlow(poseStack, vc, LightTexture.FULL_BRIGHT, packedOverlay);
        poseStack.popPose();
    }
}
