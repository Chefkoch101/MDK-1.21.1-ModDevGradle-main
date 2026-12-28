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
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import org.joml.Matrix4f;

/** Client-only 3D renderer for Deimos's hovering crimson DeathMARK micro-drone. */
public class DeathmarkDroneRenderer extends EntityRenderer<DeathmarkDroneEntity> {
    private static final ResourceLocation TEX =
            ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "textures/entity/deathmark_drone_3d.png");

    @EventBusSubscriber(modid = Breachable.MOD_ID, bus = EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
    public static final class Registration {
        private Registration() {}

        @SubscribeEvent
        public static void onRegisterRenderers(EntityRenderersEvent.RegisterRenderers event) {
            event.registerEntityRenderer(Breachable.DEATHMARK_DRONE_ENTITY.get(), DeathmarkDroneRenderer::new);
        }
    }

    public DeathmarkDroneRenderer(EntityRendererProvider.Context context) {
        super(context);
        this.shadowRadius = 0.14F;
    }

    @Override
    protected boolean shouldShowName(DeathmarkDroneEntity entity) {
        return false;
    }

    @Override
    public ResourceLocation getTextureLocation(DeathmarkDroneEntity entity) {
        return TEX;
    }

    @Override
    public void render(
            DeathmarkDroneEntity entity,
            float entityYaw,
            float partialTick,
            PoseStack poseStack,
            MultiBufferSource buffer,
            int packedLight
    ) {
        poseStack.pushPose();

        float t = entity.tickCount + partialTick;
        float spinDeg = (t * 28.0F) % 360.0F;
        float pulse = 0.72f + 0.28f * Mth.sin(t * 0.35f);
        boolean locked = entity.isLocked();
        boolean jammed = entity.isJammed();

        poseStack.mulPose(Axis.YP.rotationDegrees(spinDeg));

        VertexConsumer vc = buffer.getBuffer(RenderType.entityCutoutNoCull(TEX));
        PoseStack.Pose pose = poseStack.last();
        Matrix4f mat = pose.pose();

        // Dark tactical quad-rotor core
        drawBox(vc, mat, pose, -0.09f, -0.05f, -0.09f, 0.09f, 0.07f, 0.09f, 28, 32, 40, 255, packedLight);
        // 4 rotor arms (X-cross)
        drawBox(vc, mat, pose, -0.22f, 0.04f, -0.025f, 0.22f, 0.07f, 0.025f, 44, 48, 58, 255, packedLight);
        drawBox(vc, mat, pose, -0.025f, 0.04f, -0.22f, 0.025f, 0.07f, 0.22f, 44, 48, 58, 255, packedLight);

        // Glowing crimson DeathMARK scanner ring & bottom eye
        int cr = jammed ? 110 : Math.round((locked ? 255 : 225) * pulse);
        int cg = jammed ? 90 : (locked ? 28 : 95);
        int cb = jammed ? 120 : (locked ? 36 : 30);
        int glowLight = jammed ? packedLight : LightTexture.FULL_BRIGHT;
        drawBox(vc, mat, pose, -0.105f, -0.02f, -0.06f, 0.105f, 0.03f, 0.06f, cr, cg, cb, 255, glowLight);
        drawBox(vc, mat, pose, -0.06f, -0.02f, -0.105f, 0.06f, 0.03f, 0.105f, cr, cg, cb, 255, glowLight);
        drawBox(vc, mat, pose, -0.045f, -0.095f, -0.045f, 0.045f, -0.045f, 0.045f, cr, cg, cb, 255, glowLight);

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
