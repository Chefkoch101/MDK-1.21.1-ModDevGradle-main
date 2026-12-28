package com.example.breachable;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;

import java.util.List;

/**
 * Renders glowing team-exclusive Overclock Relay LoS energy conduits + rotating 3D gadget halo rings
 * in AFTER_TRANSLUCENT_BLOCKS using MultiBufferSource crossed 3D quads (100% Iris/Sodium shader-safe,
 * never flickers or disappears at any camera angle, and properly occludes behind walls!).
 */
@EventBusSubscriber(modid = Breachable.MOD_ID, value = Dist.CLIENT)
public final class OverclockRelayClientRenderer {
    private OverclockRelayClientRenderer() {}

    @SubscribeEvent
    public static void onClientLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        OverclockRelayClientState.clear();
    }

    @SubscribeEvent
    public static void onRenderLevel(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) return;
        List<OverclockRelaySyncPayload.EnergyBeam> beams = OverclockRelayClientState.getBeams();
        if (beams.isEmpty()) return;

        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) return;

        Vec3 camPos = event.getCamera().getPosition();
        float time = (System.currentTimeMillis() % 100000L) * 0.008F;

        PoseStack ps = event.getPoseStack();
        MultiBufferSource.BufferSource buffer = mc.renderBuffers().bufferSource();

        ps.pushPose();
        ps.translate(-camPos.x, -camPos.y, -camPos.z);
        Matrix4f mat = ps.last().pose();

        VertexConsumer solidVc = buffer.getBuffer(RenderType.entityCutoutNoCull(R6DeployAnimHelper.SOLID_TEX));
        VertexConsumer glowVc = buffer.getBuffer(RenderType.entityTranslucent(R6DeployAnimHelper.SOLID_TEX));

        for (OverclockRelaySyncPayload.EnergyBeam b : beams) {
            Vec3 s = new Vec3(b.sx(), b.sy(), b.sz());
            Vec3 e = new Vec3(b.ex(), b.ey(), b.ez());
            emitOverclockBeam(solidVc, glowVc, mat, s, e, time);
            emitOverclockHalo(solidVc, glowVc, mat, e, time);
        }

        ps.popPose();
        buffer.endBatch(RenderType.entityCutoutNoCull(R6DeployAnimHelper.SOLID_TEX));
        buffer.endBatch(RenderType.entityTranslucent(R6DeployAnimHelper.SOLID_TEX));
    }

    private static void emitOverclockBeam(
            VertexConsumer solidVc, VertexConsumer glowVc, Matrix4f mat,
            Vec3 s, Vec3 e, float time
    ) {
        Vec3 diff = e.subtract(s);
        double dist = diff.length();
        if (dist < 0.1) return;

        Vec3 dir = diff.scale(1.0 / dist);
        Vec3 perpA = dir.cross(new Vec3(0.0, 1.0, 0.0));
        if (perpA.lengthSqr() < 1e-4) perpA = dir.cross(new Vec3(1.0, 0.0, 0.0));
        perpA = perpA.normalize();
        Vec3 perpB = dir.cross(perpA).normalize();

        int segs = 16;
        Vec3 prev = s;
        for (int i = 1; i <= segs; i++) {
            float u = i / (float) segs;
            float arch = Mth.sin(u * Mth.PI);
            float wave = Mth.sin(u * 9.0F - time * 2.4F);
            Vec3 cur = s.lerp(e, u).add(0.0, arch * 0.08 + wave * 0.014 * arch, 0.0);

            // Traveling cyan -> electric-gold energy pulse flowing from relay to gadget!
            float pulse = 0.5F + 0.5F * Mth.sin(u * 12.0F - time * 3.6F);
            float r = Mth.lerp(pulse, 0.14F, 1.00F);
            float g = Mth.lerp(pulse, 0.92F, 0.88F);
            float bl = Mth.lerp(pulse, 1.00F, 0.30F);

            // Solid 3D electric core (~2.4cm wide, crisp from every angle)
            emitCrossedRibbon(solidVc, mat, prev, cur, perpA, perpB, 0.012F, r, g, bl, 1.0F);
            // Soft glowing outer energy aura (~5.0cm wide)
            emitCrossedRibbon(glowVc, mat, prev, cur, perpA, perpB, 0.026F + 0.008F * pulse, r, g, bl, 0.32F + 0.24F * pulse);

            prev = cur;
        }
    }

    private static void emitOverclockHalo(
            VertexConsumer solidVc, VertexConsumer glowVc, Matrix4f mat,
            Vec3 center, float time
    ) {
        float ringR = 0.28F + 0.03F * Mth.sin(time * 2.6F);
        int rSegs = 12;
        Vec3 up = new Vec3(0.0, 1.0, 0.0);
        for (int i = 0; i < rSegs; i++) {
            double a0 = (Math.PI * 2.0 * i) / rSegs + time * 0.55;
            double a1 = (Math.PI * 2.0 * (i + 1)) / rSegs + time * 0.55;
            Vec3 p0 = new Vec3(center.x + Math.cos(a0) * ringR, center.y + 0.06, center.z + Math.sin(a0) * ringR);
            Vec3 p1 = new Vec3(center.x + Math.cos(a1) * ringR, center.y + 0.06, center.z + Math.sin(a1) * ringR);
            Vec3 rad = new Vec3(Math.cos((a0 + a1) * 0.5), 0.0, Math.sin((a0 + a1) * 0.5));
            emitCrossedRibbon(solidVc, mat, p0, p1, up, rad, 0.009F, 0.22F, 0.96F, 1.00F, 1.0F);
            emitCrossedRibbon(glowVc, mat, p0, p1, up, rad, 0.020F, 0.30F, 0.96F, 1.00F, 0.36F);
        }
    }

    private static void emitCrossedRibbon(
            VertexConsumer vc, Matrix4f mat,
            Vec3 a, Vec3 b, Vec3 perpA, Vec3 perpB,
            float halfW, float r, float g, float bl, float al
    ) {
        emitQuadStrip(vc, mat, a, b, perpA.scale(halfW), r, g, bl, al);
        emitQuadStrip(vc, mat, a, b, perpB.scale(halfW), r, g, bl, al);
    }

    private static void emitQuadStrip(
            VertexConsumer vc, Matrix4f mat,
            Vec3 a, Vec3 b, Vec3 off,
            float r, float g, float bl, float al
    ) {
        float ax0 = (float) (a.x - off.x), ay0 = (float) (a.y - off.y), az0 = (float) (a.z - off.z);
        float ax1 = (float) (a.x + off.x), ay1 = (float) (a.y + off.y), az1 = (float) (a.z + off.z);
        float bx0 = (float) (b.x - off.x), by0 = (float) (b.y - off.y), bz0 = (float) (b.z - off.z);
        float bx1 = (float) (b.x + off.x), by1 = (float) (b.y + off.y), bz1 = (float) (b.z + off.z);

        vc.addVertex(mat, ax0, ay0, az0).setColor(r, g, bl, al).setUv(0, 0).setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(0, 1, 0);
        vc.addVertex(mat, ax1, ay1, az1).setColor(r, g, bl, al).setUv(1, 0).setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(0, 1, 0);
        vc.addVertex(mat, bx1, by1, bz1).setColor(r, g, bl, al).setUv(1, 1).setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(0, 1, 0);
        vc.addVertex(mat, bx0, by0, bz0).setColor(r, g, bl, al).setUv(0, 1).setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(0, 1, 0);
    }
}
