package com.example.breachable;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix4f;

/** Compact 3D renderer for the Sticky Recon Cam with active/EMP status LED. */
public class StickyCamRenderer extends EntityRenderer<StickyCamEntity> {
    private static final ResourceLocation TEXTURE =
            ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "textures/entity/sticky_cam.png");

    public StickyCamRenderer(EntityRendererProvider.Context context) {
        super(context);
        this.shadowRadius = 0.08f;
    }

    @Override
    protected boolean shouldShowName(StickyCamEntity entity) {
        return false;
    }

    @Override
    public ResourceLocation getTextureLocation(StickyCamEntity entity) {
        return TEXTURE;
    }

    @Override
    public void render(
            StickyCamEntity entity,
            float entityYaw,
            float partialTick,
            PoseStack poseStack,
            MultiBufferSource buffer,
            int packedLight
    ) {
        poseStack.pushPose();
        poseStack.translate(0.0, 0.14, 0.0);

        VertexConsumer vc = buffer.getBuffer(RenderType.entityCutoutNoCull(TEXTURE));
        PoseStack.Pose pose = poseStack.last();
        Matrix4f mat = pose.pose();

        // Dark camera housing (0.20m cube)
        drawBox(vc, mat, pose, -0.10f, -0.10f, -0.10f, 0.10f, 0.10f, 0.10f, 36, 42, 50, 255, packedLight);

        // Status dome: Overridden cams glow bright emerald; Default Cams glow red when watched; Sticky Cams glow cyan
        boolean isDefault = entity.isDefaultCam();
        boolean hacked = entity.isHacked();
        boolean active = entity.isCameraActive();
        boolean jammed = entity.isJammed();
        int r = jammed ? 220 : (hacked ? (active ? 32 : 20) : (active ? (isDefault ? 255 : 40) : (isDefault ? 58 : 28)));
        int g = jammed ? 45  : (hacked ? (active ? 255 : 175) : (active ? (isDefault ? 48  : 225) : (isDefault ? 34 : 40)));
        int b = jammed ? 45  : (hacked ? (active ? 175 : 125) : (active ? (isDefault ? 36  : 255) : (isDefault ? 38 : 52)));
        int ledLight = (active || jammed || hacked) ? LightTexture.FULL_BRIGHT : packedLight;

        drawBox(vc, mat, pose, -0.055f, -0.055f, -0.108f, 0.055f, 0.055f, 0.108f, r, g, b, 255, ledLight);
        drawBox(vc, mat, pose, -0.108f, -0.055f, -0.055f, 0.108f, 0.055f, 0.055f, r, g, b, 255, ledLight);

        poseStack.popPose();
        super.render(entity, entityYaw, partialTick, poseStack, buffer, packedLight);
    }

    private static void drawBox(
            VertexConsumer vc,
            Matrix4f mat,
            PoseStack.Pose pose,
            float x0, float y0, float z0,
            float x1, float y1, float z1,
            int r, int g, int b, int a,
            int light
    ) {
        // North (-Z)
        quad(vc, mat, pose, x1, y0, z0, x0, y0, z0, x0, y1, z0, x1, y1, z0, 0, 0, -1, r, g, b, a, light);
        // South (+Z)
        quad(vc, mat, pose, x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1, 0, 0, 1, r, g, b, a, light);
        // West (-X)
        quad(vc, mat, pose, x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0, -1, 0, 0, r, g, b, a, light);
        // East (+X)
        quad(vc, mat, pose, x1, y0, z1, x1, y0, z0, x1, y1, z0, x1, y1, z1, 1, 0, 0, r, g, b, a, light);
        // Down (-Y)
        quad(vc, mat, pose, x0, y0, z0, x1, y0, z0, x1, y0, z1, x0, y0, z1, 0, -1, 0, r, g, b, a, light);
        // Up (+Y)
        quad(vc, mat, pose, x0, y1, z1, x1, y1, z1, x1, y1, z0, x0, y1, z0, 0, 1, 0, r, g, b, a, light);
    }

    private static void quad(
            VertexConsumer vc, Matrix4f mat, PoseStack.Pose pose,
            float x0, float y0, float z0,
            float x1, float y1, float z1,
            float x2, float y2, float z2,
            float x3, float y3, float z3,
            float nx, float ny, float nz,
            int r, int g, int b, int a, int light
    ) {
        vc.addVertex(mat, x0, y0, z0).setColor(r, g, b, a).setUv(0f, 1f).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, nx, ny, nz);
        vc.addVertex(mat, x1, y1, z1).setColor(r, g, b, a).setUv(1f, 1f).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, nx, ny, nz);
        vc.addVertex(mat, x2, y2, z2).setColor(r, g, b, a).setUv(1f, 0f).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, nx, ny, nz);
        vc.addVertex(mat, x3, y3, z3).setColor(r, g, b, a).setUv(0f, 0f).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, nx, ny, nz);
    }
}
