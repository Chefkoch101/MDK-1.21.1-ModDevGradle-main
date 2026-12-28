package com.example.breachable;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;

/**
 * Renders:
 * 1) Thick, glowing BLOOD-RED 3D tether line from caster's whip handle directly to the locked victim
 *    (ONLY while locked onto a target — no detached floating ribbon during dry swings!).
 * 2) Caster ramp-up & victim drained warning HUD!
 */
@EventBusSubscriber(modid = Breachable.MOD_ID, value = Dist.CLIENT)
public final class SiphonWhipClientRenderer {
    private static final long CRACK_ANIM_MS = 440L;
    private static volatile long lastCrackMs = 0L;

    private SiphonWhipClientRenderer() {}

    public static void triggerLocalWhipCrack() {
        lastCrackMs = System.currentTimeMillis();
    }

    public static float getLocalCrackProgress() {
        long elapsed = System.currentTimeMillis() - lastCrackMs;
        if (elapsed < 0L || elapsed >= CRACK_ANIM_MS) return -1.0F;
        return elapsed / (float) CRACK_ANIM_MS;
    }

    @SubscribeEvent
    public static void onClientLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        SiphonWhipClientState.clear();
        lastCrackMs = 0L;
    }

    /**
     * Renders the thick BLOOD-RED locked tether line directly from the whip nozzle to the victim
     * using standard Minecraft MultiBufferSource crossed 3D quads (100% Iris/Sodium shader-safe!).
     */
    @SubscribeEvent
    public static void onRenderLevel(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) return;

        SiphonWhipSyncPayload p = SiphonWhipClientState.getLatest();
        if (p.tethers().isEmpty()) return;

        Minecraft mc = Minecraft.getInstance();
        LocalPlayer local = mc.player;
        if (local == null || mc.level == null) return;

        Vec3 camPos = event.getCamera().getPosition();
        float pt = event.getPartialTick().getGameTimeDeltaPartialTick(true);
        boolean firstPerson = mc.options.getCameraType().isFirstPerson();
        float time = (System.currentTimeMillis() % 100000L) * 0.014F;

        PoseStack ps = event.getPoseStack();
        MultiBufferSource.BufferSource buffer = mc.renderBuffers().bufferSource();

        ps.pushPose();
        ps.translate(-camPos.x, -camPos.y, -camPos.z);
        Matrix4f mat = ps.last().pose();

        VertexConsumer solidVc = buffer.getBuffer(RenderType.entityCutoutNoCull(R6DeployAnimHelper.SOLID_TEX));
        VertexConsumer glowVc = buffer.getBuffer(RenderType.entityTranslucent(R6DeployAnimHelper.SOLID_TEX));

        for (SiphonWhipSyncPayload.TetherArc arc : p.tethers()) {
            Vec3 start = resolveCasterHandStart(mc, local, camPos, pt, firstPerson, arc);
            Vec3 end = new Vec3(arc.ex(), arc.ey(), arc.ez());
            Entity targetEnt = findEntityByUuid(mc, arc.targetUuid());
            if (targetEnt != null) {
                end = targetEnt.getPosition(pt).add(0.0, targetEnt.getBbHeight() * 0.56, 0.0);
            }
            emitBloodRedTether(solidVc, glowVc, mat, start, end, arc.rampFraction(), time);
        }

        ps.popPose();
        buffer.endBatch(RenderType.entityCutoutNoCull(R6DeployAnimHelper.SOLID_TEX));
        buffer.endBatch(RenderType.entityTranslucent(R6DeployAnimHelper.SOLID_TEX));
    }

    private static Vec3 resolveCasterHandStart(
            Minecraft mc, LocalPlayer local, Vec3 camPos, float pt, boolean firstPerson,
            SiphonWhipSyncPayload.TetherArc arc
    ) {
        if (firstPerson && arc.casterUuid().equals(local.getUUID())) {
            Vec3 look = local.getViewVector(pt).normalize();
            Vec3 right = look.cross(new Vec3(0.0, 1.0, 0.0));
            if (right.lengthSqr() < 1e-4) right = new Vec3(1.0, 0.0, 0.0);
            else right = right.normalize();
            Vec3 camUp = right.cross(look).normalize();
            // Aligned right at the 1st-person whip emitter nozzle
            return camPos.add(look.scale(0.86)).add(right.scale(0.26)).add(camUp.scale(-0.20));
        }
        Entity casterEnt = findEntityByUuid(mc, arc.casterUuid());
        if (casterEnt != null) {
            Vec3 cEye = casterEnt.getEyePosition(pt);
            Vec3 cLook = casterEnt.getViewVector(pt).normalize();
            Vec3 cRight = cLook.cross(new Vec3(0.0, 1.0, 0.0));
            if (cRight.lengthSqr() > 1e-4) cRight = cRight.normalize();
            return cEye.add(cRight.scale(0.36)).add(0.0, -0.30, 0.0).add(cLook.scale(0.60));
        }
        return new Vec3(arc.sx(), arc.sy(), arc.sz());
    }

    /**
     * Emits a thick, vivid BLOOD-RED 3D tether line (crossed core quads + glowing crimson aura + siphon pulses)
     * directly from caster's whip handle to the locked victim!
     */
    private static void emitBloodRedTether(
            VertexConsumer solidVc, VertexConsumer glowVc, Matrix4f mat,
            Vec3 start, Vec3 end, float ramp, float time
    ) {
        Vec3 diff = end.subtract(start);
        double dist = diff.length();
        if (dist < 0.15) return;

        Vec3 dir = diff.scale(1.0 / dist);
        Vec3 perpA = dir.cross(new Vec3(0.0, 1.0, 0.0));
        if (perpA.lengthSqr() < 1e-4) perpA = dir.cross(new Vec3(1.0, 0.0, 0.0));
        perpA = perpA.normalize();
        Vec3 perpB = dir.cross(perpA).normalize();

        int segs = 24;
        float rCore = Mth.lerp(ramp, 0.78F, 0.98F);
        float gCore = Mth.lerp(ramp, 0.02F, 0.07F);
        float bCore = Mth.lerp(ramp, 0.04F, 0.08F);

        float rGlow = 1.00F;
        float gGlow = Mth.lerp(ramp, 0.06F, 0.18F);
        float bGlow = 0.10F;

        Vec3 prevMain = start;
        Vec3 prevHelix = start;

        for (int i = 1; i <= segs; i++) {
            float u = i / (float) segs;
            float arch = Mth.sin(u * Mth.PI);
            double sag = -0.09 * arch * Math.min(1.2, dist * 0.07);
            double wave = Math.sin(u * 9.0 - time * 2.2) * (0.028 + ramp * 0.020) * arch;

            Vec3 ptMain = start.lerp(end, u)
                    .add(0.0, sag, 0.0)
                    .add(perpA.scale(wave));

            // 1) Solid deep blood-red crossed 3D core line (~6-8cm diameter)
            float coreHalfW = 0.030F + ramp * 0.012F;
            emitCrossedRibbon(solidVc, mat, prevMain, ptMain, perpA, perpB, coreHalfW, rCore, gCore, bCore, 1.0F);

            // 2) Glowing translucent blood-red outer sheath with energy pulses flowing victim -> caster
            float pulse = 0.55F + 0.45F * Mth.sin(u * 14.0F + time * 3.8F);
            float glowHalfW = (0.056F + ramp * 0.020F) * (0.85F + 0.30F * pulse);
            emitCrossedRibbon(glowVc, mat, prevMain, ptMain, perpA, perpB, glowHalfW, rGlow, gGlow, bGlow, 0.34F + 0.24F * pulse);

            // 3) Subtle spiraling crimson siphon strand
            double ang = u * 18.0 + time * 3.0;
            double hRad = (0.065 + ramp * 0.030) * arch;
            Vec3 ptHelix = ptMain.add(perpA.scale(Math.cos(ang) * hRad)).add(perpB.scale(Math.sin(ang) * hRad));
            emitCrossedRibbon(glowVc, mat, prevHelix, ptHelix, perpA, perpB, 0.015F, 1.0F, 0.18F, 0.20F, 0.65F);

            prevMain = ptMain;
            prevHelix = ptHelix;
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

    private static Entity findEntityByUuid(Minecraft mc, java.util.UUID uuid) {
        if (mc.level == null) return null;
        for (Entity e : mc.level.entitiesForRendering()) {
            if (e.getUUID().equals(uuid)) return e;
        }
        return null;
    }

    @SubscribeEvent
    public static void onRenderGui(RenderGuiEvent.Post event) {
        SiphonWhipSyncPayload p = SiphonWhipClientState.getLatest();
        if (!p.isCaster() && !p.isVictim()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.options.hideGui) return;

        GuiGraphics gg = event.getGuiGraphics();
        int sw = mc.getWindow().getGuiScaledWidth();
        int sh = mc.getWindow().getGuiScaledHeight();
        int cx = sw / 2;

        if (p.isCaster()) {
            int bw = 148;
            int by = sh / 2 + 24;
            int pct = Math.round(Mth.clamp(p.rampFraction(), 0.0F, 1.0F) * 100.0F);
            String txt = I18n.get("hud.breachable.siphon_whip.draining", p.otherName(), pct);
            bw = Math.max(bw, mc.font.width(txt) + 12);
            int bx = cx - bw / 2;
            gg.fill(bx - 3, by - 14, bx + bw + 3, by + 10, 0xCC18060A);
            gg.renderOutline(bx - 3, by - 14, bw + 6, 24, 0xCCEE2238);
            gg.drawCenteredString(mc.font, txt, cx, by - 11, 0xFF6677);
            gg.fill(bx, by, bx + bw, by + 5, 0xFF280B10);
            gg.fill(bx, by, bx + Math.round(bw * Mth.clamp(p.rampFraction(), 0.0F, 1.0F)), by + 5, 0xFFFF2244);
        } else if (p.isVictim()) {
            boolean flash = ((System.currentTimeMillis() / 180L) & 1L) == 0L;
            int by = 44;
            String warn = I18n.get("hud.breachable.siphon_whip.drained_by", p.otherName());
            int tw = mc.font.width(warn);
            gg.fill(cx - tw / 2 - 8, by - 4, cx + tw / 2 + 8, by + 13, flash ? 0xCC480812 : 0xAA240409);
            gg.renderOutline(cx - tw / 2 - 8, by - 4, tw + 16, 17, 0xFFFF3344);
            gg.drawCenteredString(mc.font, warn, cx, by, 0xFFFF6666);
        }
    }
}
