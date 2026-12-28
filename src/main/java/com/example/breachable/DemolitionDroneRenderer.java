package com.example.breachable;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import org.joml.Matrix4f;

/** 3D renderer for the demolition drone (armored chassis, explosive pack, status LED). */
public class DemolitionDroneRenderer extends EntityRenderer<DemolitionDroneEntity> {
    private static final ResourceLocation TEXTURE =
            ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "textures/entity/demo_drone.png");

    public DemolitionDroneRenderer(EntityRendererProvider.Context context) {
        super(context);
        this.shadowRadius = 0.24f;
    }

    @Override
    protected boolean shouldShowName(DemolitionDroneEntity entity) {
        return false;
    }

    @Override
    public ResourceLocation getTextureLocation(DemolitionDroneEntity entity) {
        return TEXTURE;
    }

    @Override
    public void render(
            DemolitionDroneEntity entity,
            float entityYaw,
            float partialTick,
            PoseStack poseStack,
            MultiBufferSource buffer,
            int packedLight
    ) {
        poseStack.pushPose();
        float yaw = Mth.lerp(partialTick, entity.yRotO, entity.getYRot());
        poseStack.mulPose(Axis.YP.rotationDegrees(-yaw));

        VertexConsumer vc = buffer.getBuffer(RenderType.entityCutoutNoCull(TEXTURE));
        PoseStack.Pose pose = poseStack.last();
        Matrix4f mat = pose.pose();

        boolean armed = entity.isArmed();
        boolean jammed = entity.isJammed();
        long now = System.currentTimeMillis();
        boolean fastBlink = armed && ((now / 110L) % 2L == 0L);

        // Armored main chassis
        drawBox(vc, mat, pose, -0.17f, 0.05f, -0.22f, 0.17f, 0.20f, 0.22f, 44, 48, 54, 255, packedLight);

        // Top hazard-striped explosive pack
        drawBox(vc, mat, pose, -0.13f, 0.20f, -0.15f, 0.13f, 0.28f, 0.15f, 224, 178, 36, 255, packedLight);

        // Left and right wheels/treads
        drawBox(vc, mat, pose, -0.24f, 0.0f, -0.20f, -0.17f, 0.18f, 0.20f, 26, 28, 32, 255, packedLight);
        drawBox(vc, mat, pose, 0.17f, 0.0f, -0.20f, 0.24f, 0.18f, 0.20f, 26, 28, 32, 255, packedLight);

        // Deployed side armor flaps when anchored
        if (armed) {
            drawBox(vc, mat, pose, -0.26f, 0.04f, -0.24f, 0.26f, 0.22f, -0.22f, 68, 72, 78, 255, packedLight);
            drawBox(vc, mat, pose, -0.26f, 0.04f, 0.22f, 0.26f, 0.22f, 0.24f, 68, 72, 78, 255, packedLight);
        }

        // Front lens and top status LED (bright cyan when hijacked by Mozzie's Pest!)
        boolean hacked = entity.isHacked();
        int lr = armed ? (fastBlink ? 255 : 140) : (hacked ? 40 : (jammed ? 220 : 255));
        int lg = armed ? (fastBlink ? 40 : 18) : (hacked ? 235 : (jammed ? 50 : 120));
        int lb = armed ? 20 : (hacked ? 255 : (jammed ? 50 : 25));
        int ledLight = (armed || hacked || entity.isCameraActive()) ? LightTexture.FULL_BRIGHT : packedLight;

        drawBox(vc, mat, pose, -0.06f, 0.28f, -0.06f, 0.06f, 0.34f, 0.06f, lr, lg, lb, 255, ledLight);

        poseStack.popPose();
        super.render(entity, entityYaw, partialTick, poseStack, buffer, packedLight);
    }

    private static void drawBox(
            VertexConsumer vc, Matrix4f mat, PoseStack.Pose pose,
            float x0, float y0, float z0, float x1, float y1, float z1,
            int r, int g, int b, int a, int light
    ) {
        quad(vc, mat, pose, x1, y0, z0, x0, y0, z0, x0, y1, z0, x1, y1, z0, 0, 0, -1, r, g, b, a, light);
        quad(vc, mat, pose, x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1, 0, 0, 1, r, g, b, a, light);
        quad(vc, mat, pose, x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0, -1, 0, 0, r, g, b, a, light);
        quad(vc, mat, pose, x1, y0, z1, x1, y0, z0, x1, y1, z0, x1, y1, z1, 1, 0, 0, r, g, b, a, light);
        quad(vc, mat, pose, x0, y0, z0, x1, y0, z0, x1, y0, z1, x0, y0, z1, 0, -1, 0, r, g, b, a, light);
        quad(vc, mat, pose, x0, y1, z1, x1, y1, z1, x1, y1, z0, x0, y1, z0, 0, 1, 0, r, g, b, a, light);
    }

    private static void quad(
            VertexConsumer vc, Matrix4f mat, PoseStack.Pose pose,
            float x0, float y0, float z0, float x1, float y1, float z1,
            float x2, float y2, float z2, float x3, float y3, float z3,
            float nx, float ny, float nz,
            int r, int g, int b, int a, int light
    ) {
        vc.addVertex(mat, x0, y0, z0).setColor(r, g, b, a).setUv(0f, 1f).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, nx, ny, nz);
        vc.addVertex(mat, x1, y1, z1).setColor(r, g, b, a).setUv(1f, 1f).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, nx, ny, nz);
        vc.addVertex(mat, x2, y2, z2).setColor(r, g, b, a).setUv(1f, 0f).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, nx, ny, nz);
        vc.addVertex(mat, x3, y3, z3).setColor(r, g, b, a).setUv(0f, 0f).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, nx, ny, nz);
    }
}
