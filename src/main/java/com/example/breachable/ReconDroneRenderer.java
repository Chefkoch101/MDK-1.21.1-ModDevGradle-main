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
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix4f;
import net.minecraft.util.Mth;

public class ReconDroneRenderer extends EntityRenderer<ReconDroneEntity> {
    private static final ResourceLocation TEX_IDLE =
            ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "textures/entity/recon_drone.png");
    private static final ResourceLocation TEX_ACTIVE =
            ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "textures/entity/recon_drone_active.png");
    private static final ResourceLocation TEX_JAMMED =
            ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "textures/entity/recon_drone_jammed.png");
    private static final ResourceLocation TEX_PEST =
            ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "textures/entity/pest_bot_3d.png");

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
        int tint = entity.isHacked() ? 0xFFA8F2FF : 0xFFFFFFFF;
        this.model.renderToBuffer(poseStack, vc, packedLight, OverlayTexture.NO_OVERLAY, tint);

        poseStack.popPose();

        // Draw latched Mozzie Pest + glowing cyan indicator on top of hacked drones!
        if (entity.isHacked()) {
            poseStack.pushPose();
            poseStack.mulPose(Axis.YP.rotationDegrees(-yaw));
            VertexConsumer pvc = buffer.getBuffer(RenderType.entityCutoutNoCull(TEX_PEST));
            PoseStack.Pose p = poseStack.last();
            Matrix4f m = p.pose();
            float pulse = 0.78f + 0.22f * Mth.sin((entity.tickCount + partialTick) * 0.28f);
            int cg = Math.round(235 * pulse);
            drawMiniCube(pvc, m, p, -0.08f, 0.20f, -0.08f, 0.08f, 0.255f, 0.08f, 224, 134, 34, packedLight);
            drawMiniCube(pvc, m, p, -0.055f, 0.255f, -0.055f, 0.055f, 0.305f, 0.055f, 40, cg, 255, LightTexture.FULL_BRIGHT);
            poseStack.popPose();
        }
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

    private static void drawMiniCube(
            VertexConsumer vc, Matrix4f mat, PoseStack.Pose pose,
            float x0, float y0, float z0, float x1, float y1, float z1,
            int r, int g, int b, int light
    ) {
        q(vc, mat, pose, x0, y1, z0, x0, y1, z1, x1, y1, z1, x1, y1, z0, r, g, b, light, 0, 1, 0);
        q(vc, mat, pose, x1, y0, z0, x0, y0, z0, x0, y1, z0, x1, y1, z0, r, g, b, light, 0, 0, -1);
        q(vc, mat, pose, x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1, r, g, b, light, 0, 0, 1);
        q(vc, mat, pose, x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0, r, g, b, light, -1, 0, 0);
        q(vc, mat, pose, x1, y0, z1, x1, y0, z0, x1, y1, z0, x1, y1, z1, r, g, b, light, 1, 0, 0);
    }

    private static void q(
            VertexConsumer vc, Matrix4f mat, PoseStack.Pose pose,
            float x0, float y0, float z0, float x1, float y1, float z1,
            float x2, float y2, float z2, float x3, float y3, float z3,
            int r, int g, int b, int light, float nx, float ny, float nz
    ) {
        vc.addVertex(mat, x0, y0, z0).setColor(r, g, b, 255).setUv(0, 0).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, nx, ny, nz);
        vc.addVertex(mat, x1, y1, z1).setColor(r, g, b, 255).setUv(1, 0).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, nx, ny, nz);
        vc.addVertex(mat, x2, y2, z2).setColor(r, g, b, 255).setUv(1, 1).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, nx, ny, nz);
        vc.addVertex(mat, x3, y3, z3).setColor(r, g, b, 255).setUv(0, 1).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, nx, ny, nz);
    }
}
