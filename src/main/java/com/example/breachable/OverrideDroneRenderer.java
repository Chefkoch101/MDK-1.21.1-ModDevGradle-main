package com.example.breachable;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import org.joml.Matrix4f;

/** Client-only 3D renderer for the Override Drone (dual-wheel chassis + elevated emerald hack turret). */
public class OverrideDroneRenderer extends EntityRenderer<OverrideDroneEntity> {
    private static final ResourceLocation TEX =
            ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "textures/entity/override_drone_3d.png");

    @EventBusSubscriber(modid = Breachable.MOD_ID, bus = EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
    public static final class Registration {
        private Registration() {}

        @SubscribeEvent
        public static void onRegisterRenderers(EntityRenderersEvent.RegisterRenderers event) {
            event.registerEntityRenderer(Breachable.OVERRIDE_DRONE_ENTITY.get(), OverrideDroneRenderer::new);
        }
    }

    public OverrideDroneRenderer(EntityRendererProvider.Context context) {
        super(context);
        this.shadowRadius = 0.24F;
    }

    @Override
    protected boolean shouldShowName(OverrideDroneEntity entity) {
        return false;
    }

    @Override
    public ResourceLocation getTextureLocation(OverrideDroneEntity entity) {
        return TEX;
    }

    @Override
    public void render(
            OverrideDroneEntity entity,
            float entityYaw,
            float partialTick,
            PoseStack poseStack,
            MultiBufferSource buffer,
            int packedLight
    ) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.getCameraEntity() == entity && mc.options.getCameraType().isFirstPerson()) {
            return;
        }

        poseStack.pushPose();
        float yaw = Mth.rotLerp(partialTick, entity.yRotO, entity.getYRot());
        poseStack.mulPose(Axis.YP.rotationDegrees(-yaw));

        VertexConsumer vc = buffer.getBuffer(RenderType.entityCutoutNoCull(TEX));
        PoseStack.Pose pose = poseStack.last();
        Matrix4f mat = pose.pose();

        boolean jammed = entity.isJammed();
        boolean hacked = entity.isHacked();
        boolean active = entity.isCameraActive();
        int charges = entity.getChargesRemaining();
        float pulse = 0.78f + 0.22f * Mth.sin((entity.tickCount + partialTick) * 0.28f);

        drawBox(vc, mat, pose, -0.17f, 0.05f, -0.21f, 0.17f, 0.19f, 0.21f, 34, 42, 50, 255, packedLight);
        drawBox(vc, mat, pose, -0.18f, 0.08f, -0.15f, 0.18f, 0.16f, 0.15f, 36, 128, 134, 255, packedLight);
        drawBox(vc, mat, pose, -0.24f, 0.00f, -0.19f, -0.17f, 0.18f, 0.19f, 24, 28, 32, 255, packedLight);
        drawBox(vc, mat, pose,  0.17f, 0.00f, -0.19f,  0.24f, 0.18f, 0.19f, 24, 28, 32, 255, packedLight);

        drawBox(vc, mat, pose, -0.10f, 0.19f, -0.10f, 0.10f, 0.28f, 0.10f, 44, 54, 64, 255, packedLight);
        drawBox(vc, mat, pose, -0.12f, 0.19f, -0.20f, -0.09f, 0.36f, -0.17f, 42, 48, 56, 255, packedLight);
        drawBox(vc, mat, pose,  0.09f, 0.19f, -0.20f,  0.12f, 0.36f, -0.17f, 42, 48, 56, 255, packedLight);

        int lr, lg, lb;
        if (jammed) {
            lr = 235; lg = 45; lb = 45;
        } else if (hacked) {
            lr = 40; lg = Math.round(235 * pulse); lb = 255;
        } else if (charges > 0) {
            lr = 30; lg = Math.round(255 * pulse); lb = Math.round(185 * pulse);
        } else {
            lr = 65; lg = 85; lb = 80;
        }
        int ledLight = (active || jammed || hacked || charges > 0) ? LightTexture.FULL_BRIGHT : packedLight;
        drawBox(vc, mat, pose, -0.065f, 0.21f, 0.09f, 0.065f, 0.27f, 0.125f, lr, lg, lb, 255, ledLight);
        drawBox(vc, mat, pose, -0.055f, 0.28f, -0.055f, 0.055f, 0.315f, 0.055f, lr, lg, lb, 255, ledLight);

        poseStack.popPose();
        super.render(entity, entityYaw, partialTick, poseStack, buffer, packedLight);
    }

    private static void drawBox(
            VertexConsumer vc, Matrix4f mat, PoseStack.Pose pose,
            float x0, float y0, float z0, float x1, float y1, float z1,
            int r, int g, int b, int a, int light
    ) {
        quad(vc, mat, pose, x0, y1, z0, x0, y1, z1, x1, y1, z1, x1, y1, z0, r, g, b, a, light, 0, 1, 0);
        quad(vc, mat, pose, x0, y0, z1, x0, y0, z0, x1, y0, z0, x1, y0, z1, r * 3 / 4, g * 3 / 4, b * 3 / 4, a, light, 0, -1, 0);
        quad(vc, mat, pose, x1, y0, z0, x0, y0, z0, x0, y1, z0, x1, y1, z0, r * 7 / 8, g * 7 / 8, b * 7 / 8, a, light, 0, 0, -1);
        quad(vc, mat, pose, x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1, r * 7 / 8, g * 7 / 8, b * 7 / 8, a, light, 0, 0, 1);
        quad(vc, mat, pose, x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0, r * 4 / 5, g * 4 / 5, b * 4 / 5, a, light, -1, 0, 0);
        quad(vc, mat, pose, x1, y0, z1, x1, y0, z0, x1, y1, z0, x1, y1, z1, r * 4 / 5, g * 4 / 5, b * 4 / 5, a, light, 1, 0, 0);
    }

    private static void quad(
            VertexConsumer vc, Matrix4f mat, PoseStack.Pose pose,
            float x0, float y0, float z0, float x1, float y1, float z1,
            float x2, float y2, float z2, float x3, float y3, float z3,
            int r, int g, int b, int a, int light, float nx, float ny, float nz
    ) {
        vc.addVertex(mat, x0, y0, z0).setColor(r, g, b, a).setUv(0, 0).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, nx, ny, nz);
        vc.addVertex(mat, x1, y1, z1).setColor(r, g, b, a).setUv(1, 0).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, nx, ny, nz);
        vc.addVertex(mat, x2, y2, z2).setColor(r, g, b, a).setUv(1, 1).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, nx, ny, nz);
        vc.addVertex(mat, x3, y3, z3).setColor(r, g, b, a).setUv(0, 1).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, nx, ny, nz);
    }
}
