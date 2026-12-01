package com.example.breachable;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.HumanoidMobRenderer;
import net.minecraft.client.renderer.entity.layers.HumanoidArmorLayer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix4f;

import java.util.UUID;

/** Renders the parked Twin-Shell body alongside its fixed front ballistic glass shield. */
public class TwinShellRenderer extends HumanoidMobRenderer<TwinShellEntity, PlayerModel<TwinShellEntity>> {
    private static final ResourceLocation FRAME_TEX =
            ResourceLocation.withDefaultNamespace("textures/block/white_concrete.png");
    private static final ResourceLocation GLASS_TEX =
            ResourceLocation.withDefaultNamespace("textures/block/light_blue_stained_glass.png");

    private final PlayerModel<TwinShellEntity> wideModel;
    private final PlayerModel<TwinShellEntity> slimModel;

    public TwinShellRenderer(EntityRendererProvider.Context context) {
        super(context, new PlayerModel<>(context.bakeLayer(ModelLayers.PLAYER), false), 0.5F);
        this.wideModel = this.model;
        this.slimModel = new PlayerModel<>(context.bakeLayer(ModelLayers.PLAYER_SLIM), true);
        this.addLayer(new HumanoidArmorLayer<>(
                this,
                new HumanoidModel<>(context.bakeLayer(ModelLayers.PLAYER_INNER_ARMOR)),
                new HumanoidModel<>(context.bakeLayer(ModelLayers.PLAYER_OUTER_ARMOR)),
                context.getModelManager()
        ));
    }

    @Override
    public void render(
            TwinShellEntity entity,
            float entityYaw,
            float partialTick,
            PoseStack poseStack,
            MultiBufferSource buffer,
            int packedLight
    ) {
        // Hide own model when viewing first-person through this shell's camera
        if (Minecraft.getInstance().getCameraEntity() == entity) {
            return;
        }

        PlayerSkin skin = resolveSkin(entity);
        this.model = (skin.model() == PlayerSkin.Model.SLIM) ? slimModel : wideModel;
        super.render(entity, entityYaw, partialTick, poseStack, buffer, packedLight);

        renderFrontShield(entity, poseStack, buffer, packedLight);
    }

    private void renderFrontShield(
            TwinShellEntity entity,
            PoseStack poseStack,
            MultiBufferSource buffer,
            int packedLight
    ) {
        boolean emp = entity.isEmpDisabled();
        long now = System.currentTimeMillis();
        // Flicker off intermittently while EMP-disabled so attackers can visually confirm the opening
        if (emp && ((now / 120L) % 3L != 0L)) {
            return;
        }

        poseStack.pushPose();
        poseStack.mulPose(Axis.YP.rotationDegrees(-entity.getShieldYaw()));

        PoseStack.Pose pose = poseStack.last();
        Matrix4f mat = pose.pose();

        // Dark titanium frame standing ~0.58m in front of the parked shell (+Z is forward in local space)
        VertexConsumer frameVc = buffer.getBuffer(RenderType.entityCutoutNoCull(FRAME_TEX));
        int fr = emp ? 140 : 42;
        int fg = emp ? 36 : 48;
        int fb = emp ? 36 : 58;
        drawBox(frameVc, mat, pose, -0.58f, 0.05f, 0.54f, -0.49f, 1.88f, 0.63f, fr, fg, fb, 255, packedLight);
        drawBox(frameVc, mat, pose, 0.49f, 0.05f, 0.54f, 0.58f, 1.88f, 0.63f, fr, fg, fb, 255, packedLight);
        drawBox(frameVc, mat, pose, -0.58f, 0.05f, 0.52f, 0.58f, 0.24f, 0.65f, 30, 34, 40, 255, packedLight);
        drawBox(frameVc, mat, pose, -0.58f, 1.80f, 0.54f, 0.58f, 1.88f, 0.63f, fr, fg, fb, 255, packedLight);

        // Status LED strip at top center of shield
        int lr = emp ? 255 : (entity.isCameraActive() ? 50 : 240);
        int lg = emp ? 45 : (entity.isCameraActive() ? 225 : 175);
        int lb = emp ? 45 : (entity.isCameraActive() ? 255 : 40);
        drawBox(frameVc, mat, pose, -0.14f, 1.88f, 0.55f, 0.14f, 1.94f, 0.62f, lr, lg, lb, 255, LightTexture.FULL_BRIGHT);

        // Translucent bulletproof glass core
        VertexConsumer glassVc = buffer.getBuffer(RenderType.entityTranslucent(GLASS_TEX));
        int gr = emp ? 255 : 135;
        int gg = emp ? 70 : 215;
        int gb = emp ? 70 : 245;
        int ga = emp ? 115 : 135;
        drawBox(glassVc, mat, pose, -0.49f, 0.24f, 0.565f, 0.49f, 1.80f, 0.605f, gr, gg, gb, ga, packedLight);

        poseStack.popPose();
    }

    @Override
    protected boolean shouldShowName(TwinShellEntity entity) {
        return false;
    }

    @Override
    public ResourceLocation getTextureLocation(TwinShellEntity entity) {
        return resolveSkin(entity).texture();
    }

    private PlayerSkin resolveSkin(TwinShellEntity entity) {
        UUID uuid = entity.getSyncedOwnerUuid();
        if (uuid != null) {
            ClientPacketListener conn = Minecraft.getInstance().getConnection();
            if (conn != null) {
                PlayerInfo info = conn.getPlayerInfo(uuid);
                if (info != null) return info.getSkin();
            }
            return DefaultPlayerSkin.get(uuid);
        }
        return DefaultPlayerSkin.get(Util.NIL_UUID);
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
            float nx, float ny, float nz, int r, int g, int b, int a, int light
    ) {
        vc.addVertex(mat, x0, y0, z0).setColor(r, g, b, a).setUv(0f, 1f).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, nx, ny, nz);
        vc.addVertex(mat, x1, y1, z1).setColor(r, g, b, a).setUv(1f, 1f).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, nx, ny, nz);
        vc.addVertex(mat, x2, y2, z2).setColor(r, g, b, a).setUv(1f, 0f).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, nx, ny, nz);
        vc.addVertex(mat, x3, y3, z3).setColor(r, g, b, a).setUv(0f, 0f).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, nx, ny, nz);
    }
}
