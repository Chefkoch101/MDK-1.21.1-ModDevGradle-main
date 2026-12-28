package com.example.breachable;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.ThrownItemRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import org.joml.Matrix4f;

import java.util.UUID;

/**
 * Client-only 3D spider-bot renderer for Mozzie's Pest Bot Entity,
 * including a subtle friendly cyan capture-radius ring for Defenders.
 */
public class PestBotRenderer extends EntityRenderer<PestBotEntity> {
    private static final ResourceLocation TEX =
            ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "textures/entity/pest_bot_3d.png");

    @EventBusSubscriber(modid = Breachable.MOD_ID, bus = EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
    public static final class Registration {
        private Registration() {}

        @SubscribeEvent
        public static void onRegisterRenderers(EntityRenderersEvent.RegisterRenderers event) {
            event.registerEntityRenderer(Breachable.PEST_BOT_ENTITY.get(), PestBotRenderer::new);
            event.registerEntityRenderer(Breachable.PEST_PROJECTILE_ENTITY.get(), ThrownItemRenderer::new);
        }
    }

    public PestBotRenderer(EntityRendererProvider.Context context) {
        super(context);
        this.shadowRadius = 0.14F;
    }

    @Override
    protected boolean shouldShowName(PestBotEntity entity) {
        return false;
    }

    @Override
    public ResourceLocation getTextureLocation(PestBotEntity entity) {
        return TEX;
    }

    @Override
    public void render(
            PestBotEntity entity,
            float entityYaw,
            float partialTick,
            PoseStack poseStack,
            MultiBufferSource buffer,
            int packedLight
    ) {
        poseStack.pushPose();

        Direction face = entity.getAttachedFace();
        // Orient spider belly onto the attached block face
        switch (face) {
            case DOWN -> {
                poseStack.translate(0.0, 0.18, 0.0);
                poseStack.mulPose(Axis.XP.rotationDegrees(180.0F));
            }
            case NORTH -> {
                poseStack.translate(0.0, 0.09, 0.08);
                poseStack.mulPose(Axis.XP.rotationDegrees(-90.0F));
            }
            case SOUTH -> {
                poseStack.translate(0.0, 0.09, -0.08);
                poseStack.mulPose(Axis.XP.rotationDegrees(90.0F));
            }
            case WEST -> {
                poseStack.translate(0.08, 0.09, 0.0);
                poseStack.mulPose(Axis.ZP.rotationDegrees(90.0F));
            }
            case EAST -> {
                poseStack.translate(-0.08, 0.09, 0.0);
                poseStack.mulPose(Axis.ZP.rotationDegrees(-90.0F));
            }
            default -> poseStack.mulPose(Axis.YP.rotationDegrees(-entity.getYRot()));
        }

        boolean disabled = entity.isVisuallyDisabled();
        float pulse = 0.78f + 0.22f * Mth.sin((entity.tickCount + partialTick) * 0.28f);

        VertexConsumer vc = buffer.getBuffer(RenderType.entityCutoutNoCull(TEX));
        PoseStack.Pose pose = poseStack.last();
        Matrix4f mat = pose.pose();

        // Compact matte dark spider thorax
        drawBox(vc, mat, pose, -0.095f, 0.03f, -0.105f, 0.095f, 0.105f, 0.105f, 38, 44, 54, 255, packedLight);
        // Orange/titanium top armor shell
        drawBox(vc, mat, pose, -0.075f, 0.105f, -0.08f, 0.075f, 0.132f, 0.08f, 224, 134, 34, 255, packedLight);

        // 4 splayed mechanical spider legs
        drawBox(vc, mat, pose, -0.175f, 0.0f, -0.155f, -0.085f, 0.048f, -0.075f, 52, 60, 72, 255, packedLight);
        drawBox(vc, mat, pose,  0.085f, 0.0f, -0.155f,  0.175f, 0.048f, -0.075f, 52, 60, 72, 255, packedLight);
        drawBox(vc, mat, pose, -0.175f, 0.0f,  0.075f, -0.085f, 0.048f,  0.155f, 52, 60, 72, 255, packedLight);
        drawBox(vc, mat, pose,  0.085f, 0.0f,  0.075f,  0.175f, 0.048f,  0.155f, 52, 60, 72, 255, packedLight);

        // Glowing optic visor (cyan when armed, dim red when EMP-disabled)
        int er = disabled ? 180 : Math.round(40 * pulse);
        int eg = disabled ? 45 : Math.round(230 * pulse);
        int eb = disabled ? 45 : Math.round(255 * pulse);
        int eyeLight = disabled ? packedLight : LightTexture.FULL_BRIGHT;
        drawBox(vc, mat, pose, -0.055f, 0.052f, -0.118f, 0.055f, 0.088f, -0.102f, er, eg, eb, 255, eyeLight);

        // Subtle friendly capture-radius ring for teammates / owner
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer viewer = mc.player;
        if (viewer != null && !disabled && isFriendlyToViewer(entity, viewer)
                && viewer.distanceToSqr(entity) <= 15.0 * 15.0) {
            float r = Wave8Config.PEST_CAPTURE_RADIUS.get().floatValue();
            VertexConsumer tvc = buffer.getBuffer(RenderType.entityTranslucent(TEX));
            int ringAlpha = Math.round(78 * pulse);
            int segs = 28;
            float ringW = 0.032f;
            for (int i = 0; i < segs; i++) {
                float a0 = (float) (i * Math.PI * 2.0 / segs);
                float a1 = (float) ((i + 1) * Math.PI * 2.0 / segs);
                float x0i = Mth.cos(a0) * (r - ringW);
                float z0i = Mth.sin(a0) * (r - ringW);
                float x0o = Mth.cos(a0) * (r + ringW);
                float z0o = Mth.sin(a0) * (r + ringW);
                float x1i = Mth.cos(a1) * (r - ringW);
                float z1i = Mth.sin(a1) * (r - ringW);
                float x1o = Mth.cos(a1) * (r + ringW);
                float z1o = Mth.sin(a1) * (r + ringW);
                float y = 0.025f;
                tvc.addVertex(mat, x0i, y, z0i).setColor(50, 225, 255, ringAlpha).setUv(0, 0).setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(pose, 0, 1, 0);
                tvc.addVertex(mat, x0o, y, z0o).setColor(50, 225, 255, ringAlpha).setUv(1, 0).setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(pose, 0, 1, 0);
                tvc.addVertex(mat, x1o, y, z1o).setColor(50, 225, 255, ringAlpha).setUv(1, 1).setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(pose, 0, 1, 0);
                tvc.addVertex(mat, x1i, y, z1i).setColor(50, 225, 255, ringAlpha).setUv(0, 1).setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(pose, 0, 1, 0);
            }
        }

        poseStack.popPose();
        super.render(entity, entityYaw, partialTick, poseStack, buffer, packedLight);
    }

    public static boolean isFriendlyToViewer(PestBotEntity pest, LocalPlayer viewer) {
        UUID owner = pest.getOwnerUuid();
        if (owner != null && owner.equals(viewer.getUUID())) return true;
        String pt = pest.getTeamName();
        if (pt.isEmpty()) return false;
        MatchSyncPayload mst = MatchClientState.getLatest();
        if (mst != null && pt.equals(mst.myTeam())) return true;
        return viewer.getTeam() != null && pt.equals(viewer.getTeam().getName());
    }

    private static void drawBox(
            VertexConsumer vc, Matrix4f mat, PoseStack.Pose pose,
            float x0, float y0, float z0, float x1, float y1, float z1,
            int r, int g, int b, int a, int light
    ) {
        // Top
        quad(vc, mat, pose, x0, y1, z0, x0, y1, z1, x1, y1, z1, x1, y1, z0, r, g, b, a, light, 0, 1, 0);
        // Bottom
        quad(vc, mat, pose, x0, y0, z1, x0, y0, z0, x1, y0, z0, x1, y0, z1, r * 3 / 4, g * 3 / 4, b * 3 / 4, a, light, 0, -1, 0);
        // North
        quad(vc, mat, pose, x1, y0, z0, x0, y0, z0, x0, y1, z0, x1, y1, z0, r * 7 / 8, g * 7 / 8, b * 7 / 8, a, light, 0, 0, -1);
        // South
        quad(vc, mat, pose, x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1, r * 7 / 8, g * 7 / 8, b * 7 / 8, a, light, 0, 0, 1);
        // West
        quad(vc, mat, pose, x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0, r * 4 / 5, g * 4 / 5, b * 4 / 5, a, light, -1, 0, 0);
        // East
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
