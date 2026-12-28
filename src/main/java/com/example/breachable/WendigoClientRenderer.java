package com.example.breachable;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;

/**
 * Renders rising 3D crimson blood-vapor ribbons ONLY for active Wendigo hunters (100% Iris/Sodium shader-safe!)
 * plus the Wendigo Blood Scent HUD bar!
 */
@EventBusSubscriber(modid = Breachable.MOD_ID, value = Dist.CLIENT)
public final class WendigoClientRenderer {
    private WendigoClientRenderer() {}

    @SubscribeEvent
    public static void onClientLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        WendigoClientState.clear();
    }

    @SubscribeEvent
    public static void onRenderLevel(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) return;
        WendigoSyncPayload p = WendigoClientState.getLatest();
        if (!p.active() || p.jammed() || p.segments().isEmpty()) return;

        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) return;

        Vec3 camPos = event.getCamera().getPosition();
        float time = (System.currentTimeMillis() % 100000L) * 0.008F;

        PoseStack ps = event.getPoseStack();
        MultiBufferSource.BufferSource buffer = mc.renderBuffers().bufferSource();

        ps.pushPose();
        ps.translate(-camPos.x, -camPos.y, -camPos.z);
        Matrix4f mat = ps.last().pose();

        VertexConsumer glowVc = buffer.getBuffer(RenderType.entityTranslucent(R6DeployAnimHelper.SOLID_TEX));

        for (WendigoSyncPayload.TrailSegment s : p.segments()) {
            float fresh = s.freshness();
            float drift = Mth.sin(time * 1.9F + (float) (s.x0() * 0.7 + s.z0() * 0.7)) * 0.06F;
            Vec3 a = new Vec3(s.x0(), s.y0() + (1.0F - fresh) * 0.22 + drift, s.z0());
            Vec3 b = new Vec3(s.x1(), s.y1() + (1.0F - fresh) * 0.22 - drift * 0.5, s.z1());

            Vec3 diff = b.subtract(a);
            double len = diff.length();
            if (len < 0.05) continue;
            Vec3 dir = diff.scale(1.0 / len);
            Vec3 perpA = dir.cross(new Vec3(0.0, 1.0, 0.0));
            if (perpA.lengthSqr() < 1e-4) perpA = dir.cross(new Vec3(1.0, 0.0, 0.0));
            perpA = perpA.normalize();
            Vec3 perpB = dir.cross(perpA).normalize();

            // Inner dense arterial scent ribbon + outer wispy crimson vapor!
            float alpha = 0.22F + 0.56F * fresh;
            float wCore = 0.022F + 0.022F * fresh;
            float wMist = 0.065F + 0.040F * fresh;
            emitQuadStrip(glowVc, mat, a, b, perpA.scale(wCore), 0.96F, 0.06F, 0.12F, alpha);
            emitQuadStrip(glowVc, mat, a, b, perpB.scale(wCore), 0.96F, 0.06F, 0.12F, alpha);
            emitQuadStrip(glowVc, mat, a, b, perpA.scale(wMist), 0.85F, 0.04F, 0.08F, alpha * 0.34F);
            emitQuadStrip(glowVc, mat, a, b, perpB.scale(wMist), 0.85F, 0.04F, 0.08F, alpha * 0.34F);
        }

        ps.popPose();
        buffer.endBatch(RenderType.entityTranslucent(R6DeployAnimHelper.SOLID_TEX));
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

    @SubscribeEvent
    public static void onRenderGui(RenderGuiEvent.Post event) {
        WendigoSyncPayload p = WendigoClientState.getLatest();
        if (!p.active()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.options.hideGui || mc.player.isSpectator()) return;

        GuiGraphics gg = event.getGuiGraphics();
        int sw = mc.getWindow().getGuiScaledWidth();
        int sh = mc.getWindow().getGuiScaledHeight();
        int cx = sw / 2;

        // Subtle crimson predator edge tint while bloodlust speed is engaged
        if (p.bloodlustSpeed() && !p.jammed()) {
            int col = 0x26880814;
            gg.fill(0, 0, sw, 10, col);
            gg.fill(0, sh - 10, sw, sh, col);
        }

        int bw = 152;
        int by = sh - 66;
        String txt = p.jammed()
                ? I18n.get("hud.breachable.wendigo.jammed")
                : I18n.get(p.bloodlustSpeed() ? "hud.breachable.wendigo.bloodlust" : "hud.breachable.wendigo.active", p.remainingSeconds(), p.trackedTargets());
        bw = Math.max(bw, mc.font.width(txt) + 14);
        int bx = cx - bw / 2;
        gg.fill(bx - 3, by - 13, bx + bw + 3, by + 9, 0xCC18060A);
        gg.renderOutline(bx - 3, by - 13, bw + 6, 22, p.jammed() ? 0xCC888888 : (p.bloodlustSpeed() ? 0xFFFF2233 : 0xCCBB3344));
        gg.drawCenteredString(mc.font, txt, cx, by - 10, p.jammed() ? 0xFFAAAAAA : (p.bloodlustSpeed() ? 0xFFFF5566 : 0xFFFF9999));
        gg.fill(bx, by, bx + bw, by + 4, 0xFF280B10);
        gg.fill(bx, by, bx + Math.round(bw * Mth.clamp(p.remainingFraction(), 0.0F, 1.0F)), by + 4, p.jammed() ? 0xFF777777 : 0xFFDD2238);
    }
}
