package com.example.breachable;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;

public class ReconDroneRenderer extends EntityRenderer<ReconDroneEntity> {
    private static final ResourceLocation TEX_IDLE =
            ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "textures/entity/recon_drone.png");
    private static final ResourceLocation TEX_ACTIVE =
            ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "textures/entity/recon_drone_active.png");
    private static final ResourceLocation TEX_JAMMED =
            ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "textures/entity/recon_drone_jammed.png");

    private final ReconDroneModel model;

    public ReconDroneRenderer(EntityRendererProvider.Context context) {
        super(context);
        this.model = new ReconDroneModel(context.bakeLayer(ReconDroneModel.LAYER_LOCATION));
        this.shadowRadius = 0.24F;
    }

    @Override
    public void render(
            ReconDroneEntity entity,
            float entityYaw,
            float partialTick,
            PoseStack poseStack,
            MultiBufferSource buffer,
            int packedLight
    ) {
        // Skip rendering the drone model while viewing first-person through its own camera
        Minecraft mc = Minecraft.getInstance();
        if (mc.getCameraEntity() == entity && mc.options.getCameraType().isFirstPerson()) {
            return;
        }

        poseStack.pushPose();
        float yaw = Mth.rotLerp(partialTick, entity.yRotO, entity.getYRot());
        float pitch = Mth.lerp(partialTick, entity.xRotO, entity.getXRot());
        float spin = Mth.lerp(partialTick, entity.wheelSpinO, entity.wheelSpin);

        poseStack.mulPose(Axis.YP.rotationDegrees(180.0F - yaw));
        poseStack.scale(-1.0F, -1.0F, 1.0F);
        poseStack.translate(0.0F, -1.501F, 0.0F);

        this.model.setupAnim(entity, spin, 0.0F, entity.tickCount + partialTick, 0.0F, pitch);

        VertexConsumer vc = buffer.getBuffer(RenderType.entityCutoutNoCull(getTextureLocation(entity)));
        this.model.renderToBuffer(poseStack, vc, packedLight, OverlayTexture.NO_OVERLAY, 0xFFFFFFFF);

        poseStack.popPose();
        super.render(entity, entityYaw, partialTick, poseStack, buffer, packedLight);
    }

    @Override
    protected boolean shouldShowName(ReconDroneEntity entity) {
        return false;
    }

    @Override
    public ResourceLocation getTextureLocation(ReconDroneEntity entity) {
        if (entity.isJammed()) return TEX_JAMMED;
        if (entity.isCameraActive()) return TEX_ACTIVE;
        return TEX_IDLE;
    }
}
