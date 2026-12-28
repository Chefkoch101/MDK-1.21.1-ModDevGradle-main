package com.example.breachable;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.MovementInputUpdateEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.RenderHighlightEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;

/**
 * Client renderer & psychological compulsion controller for SCP-012 ("The Unfinished Score" — Wave 29):
 * - Renders the bloody 3D parchment score ONLY for enemies & spectators (100% invisible to allied teammates!).
 * - Suppresses Vanilla's block highlight outline for teammates so not even a black wireframe leaks its location!
 * - Gently pulls camera + movement toward the score while exposed (fightable!) -> unbreakable lock at 100%!
 * - 100% Iris/Sodium shader-safe (AFTER_TRANSLUCENT_BLOCKS + MultiBufferSource).
 */
@EventBusSubscriber(modid = Breachable.MOD_ID, value = Dist.CLIENT)
public final class BadCompositionClientRenderer {
    public static final ResourceLocation SCORE_TEX =
            ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "textures/entity/bad_composition_3d.png");
    public static final ResourceLocation PHONE_TEX =
            ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "textures/entity/cortexlink_phone_3d.png");

    private BadCompositionClientRenderer() {}

    @SubscribeEvent
    public static void onClientLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        BadCompositionClientState.clear();
    }

    /** Hides Vanilla's black selection box when an allied teammate looks at the floor over the filtered score! */
    @SubscribeEvent
    public static void onBlockHighlight(RenderHighlightEvent.Block event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        var pos = event.getTarget().getBlockPos();
        if (mc.level.getBlockState(pos).getBlock() instanceof BadCompositionBlock) {
            if (!BadCompositionClientState.isBlockVisibleToLocal(pos)) {
                event.setCanceled(true);
            }
        }
    }

    /** Camera pull: gentle & fightable up to 99% exposure -> full unbreakable lock at 100% compelled! */
    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        BadCompositionSyncPayload p = BadCompositionClientState.getLatest();
        if (!p.beingPulled()) return;

        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null || mc.screen != null || !player.isAlive() || player.isSpectator()) return;

        Vec3 eye = player.getEyePosition();
        double dx = p.targetX() - eye.x;
        double dy = p.targetY() - eye.y;
        double dz = p.targetZ() - eye.z;
        double horiz = Math.sqrt(dx * dx + dz * dz);
        if (horiz < 0.08) return;

        float desiredYaw = (float) (Mth.atan2(dz, dx) * (180.0 / Math.PI)) - 90.0F;
        float desiredPitch = (float) (-(Mth.atan2(dy, horiz) * (180.0 / Math.PI)));

        float yawDiff = Mth.wrapDegrees(desiredYaw - player.getYRot());
        float pitchDiff = Mth.clamp(desiredPitch, -85.0F, 85.0F) - player.getXRot();

        float baseStr = Wave8Config.BAD_COMPOSITION_CAMERA_PULL.get().floatValue();
        float strength = p.compelled() ? 0.55F : Mth.lerp(p.exposureFraction(), baseStr * 0.55F, baseStr * 1.45F);
        float maxStep = p.compelled() ? 18.0F : Mth.lerp(p.exposureFraction(), 2.2F, 5.2F);

        player.setYRot(player.getYRot() + Mth.clamp(yawDiff * strength, -maxStep, maxStep));
        player.setXRot(Mth.clamp(player.getXRot() + Mth.clamp(pitchDiff * strength, -maxStep, maxStep), -85.0F, 85.0F));
    }

    /** Movement pull: subtle nudge toward the score (fightable with WASD!) -> forced compulsive walk at 100%! */
    @SubscribeEvent
    public static void onMovementInput(MovementInputUpdateEvent event) {
        BadCompositionSyncPayload p = BadCompositionClientState.getLatest();
        if (!p.beingPulled()) return;

        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || !player.isAlive() || player.isSpectator()) return;

        double dx = p.targetX() - player.getX();
        double dz = p.targetZ() - player.getZ();
        double dist = Math.hypot(dx, dz);
        if (dist < 0.75) {
            if (p.compelled()) {
                // Trapped right on top of the score, unable to walk away!
                event.getInput().forwardImpulse = 0.0F;
                event.getInput().leftImpulse = 0.0F;
                event.getInput().jumping = false;
            }
            return;
        }

        // Project world vector toward score onto player's local forward/left movement axes
        double dirX = dx / dist;
        double dirZ = dz / dist;
        float yawRad = player.getYRot() * Mth.DEG_TO_RAD;
        double fwdX = -Mth.sin(yawRad);
        double fwdZ = Mth.cos(yawRad);
        double leftX = Mth.cos(yawRad);
        double leftZ = Mth.sin(yawRad);

        float wishFwd = (float) (dirX * fwdX + dirZ * fwdZ);
        float wishLeft = (float) (dirX * leftX + dirZ * leftZ);

        if (p.compelled()) {
            // Unstoppable compulsion: overwrites player WASD completely!
            event.getInput().forwardImpulse = Mth.clamp(wishFwd * 0.95F, -1.0F, 1.0F);
            event.getInput().leftImpulse = Mth.clamp(wishLeft * 0.95F, -1.0F, 1.0F);
            event.getInput().jumping = false;
            event.getInput().shiftKeyDown = false;
        } else {
            // Fightable pull: gently drags toward the note, grows slightly stronger as exposure climbs
            float pullW = Mth.lerp(p.exposureFraction(), 0.28F, 0.56F);
            event.getInput().forwardImpulse = Mth.clamp(event.getInput().forwardImpulse + wishFwd * pullW, -1.0F, 1.0F);
            event.getInput().leftImpulse = Mth.clamp(event.getInput().leftImpulse + wishLeft * pullW, -1.0F, 1.0F);
        }
    }

    /** Renders the 3D parchment score on the floor ONLY for clients allowed to see it! */
    @SubscribeEvent
    public static void onRenderLevel(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) return;
        BadCompositionSyncPayload p = BadCompositionClientState.getLatest();
        if (p.visibleScores().isEmpty()) return;

        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) return;

        Vec3 camPos = event.getCamera().getPosition();
        float time = (System.currentTimeMillis() % 100000L) * 0.006F;

        PoseStack ps = event.getPoseStack();
        MultiBufferSource.BufferSource buffer = mc.renderBuffers().bufferSource();

        ps.pushPose();
        ps.translate(-camPos.x, -camPos.y, -camPos.z);

        // PASS 1: Render blood-stained parchment sheets for enemies & spectators (separate batch so shared buffer never clobbers!)
        RenderType sheetType = RenderType.entityCutoutNoCull(SCORE_TEX);
        VertexConsumer sheetVc = buffer.getBuffer(sheetType);
        boolean anySheet = false;
        for (BadCompositionSyncPayload.VisibleScore s : p.visibleScores()) {
            if (s.hintOnly()) continue;
            anySheet = true;
            double cx = s.x() + 0.5;
            double cy = s.y() + 0.028;
            double cz = s.z() + 0.5;

            ps.pushPose();
            ps.translate(cx, cy, cz);
            ps.mulPose(Axis.YP.rotationDegrees(s.facing2d() * 90.0F));
            Matrix4f m = ps.last().pose();

            float u0 = s.completed() ? 0.5F : 0.0F;
            float u1 = s.completed() ? 1.0F : 0.5F;
            float hw = 0.42F;
            float hh = 0.44F;
            int light = s.completed() ? LightTexture.pack(10, 10) : LightTexture.FULL_BRIGHT;

            sheetVc.addVertex(m, -hw, 0.0F, -hh).setColor(1.0F, 1.0F, 1.0F, 1.0F).setUv(u0, 0.0F).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(0, 1, 0);
            sheetVc.addVertex(m, -hw, 0.0F,  hh).setColor(1.0F, 1.0F, 1.0F, 1.0F).setUv(u0, 1.0F).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(0, 1, 0);
            sheetVc.addVertex(m,  hw, 0.0F,  hh).setColor(1.0F, 1.0F, 1.0F, 1.0F).setUv(u1, 1.0F).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(0, 1, 0);
            sheetVc.addVertex(m,  hw, 0.0F, -hh).setColor(1.0F, 1.0F, 1.0F, 1.0F).setUv(u1, 0.0F).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(0, 1, 0);
            ps.popPose();
        }
        if (anySheet) {
            buffer.endBatch(sheetType);
        }

        // PASS 2: Render owner CortexLink cyan optical-filter brackets & enemy crimson aura/wisps
        RenderType glowType = RenderType.entityTranslucent(R6DeployAnimHelper.SOLID_TEX);
        VertexConsumer glowVc = buffer.getBuffer(glowType);
        Matrix4f wmat = ps.last().pose();
        boolean sneaky = mc.player.isShiftKeyDown();

        for (BadCompositionSyncPayload.VisibleScore s : p.visibleScores()) {
            double cx = s.x() + 0.5;
            double cy = s.y() + 0.036;
            double cz = s.z() + 0.5;

            if (s.hintOnly()) {
                // Owner-only subtle cyan CortexLink optical-filter marker (brighter when sneaking for Shift+RMB pickup!)
                float pulse = 0.5F + 0.5F * Mth.sin(time * 2.0F + s.x() * 0.9F);
                float alpha = sneaky ? 0.72F : (0.28F + 0.14F * pulse);
                float ringR = sneaky ? 0.44F : 0.40F;
                float cr = s.completed() ? 0.35F : 0.14F;
                float cg = s.completed() ? 0.90F : 0.88F;
                float cb = s.completed() ? 0.45F : 1.00F;
                emitFloorRing(glowVc, wmat, cx, cy, cz, ringR, 0.018F, cr, cg, cb, alpha);
                // Small cyan cross inside ring indicating CortexLink optical suppression active
                emitVerticalSpark(glowVc, wmat, cx, cy + 0.10, cz, 0.020F, 0.08F, cr, cg, cb, alpha * 0.85F);
                continue;
            }

            // Enemy/Spectator: active eerie crimson aura & slowly rising phantom blood-ink wisps!
            if (!s.completed() && !s.empOff()) {
                float pulse = 0.5F + 0.5F * Mth.sin(time * 2.2F + s.x() * 1.3F);
                emitFloorRing(glowVc, wmat, cx, cy, cz, 0.48F + 0.06F * pulse, 0.022F, 0.85F, 0.04F, 0.08F, 0.32F + 0.22F * pulse);

                for (int i = 0; i < 3; i++) {
                    double ang = time * 1.15 + (i * Math.PI * 2.0 / 3.0);
                    float bob = ((time * 0.35F + i * 0.33F) % 1.0F);
                    double rx = cx + Math.cos(ang) * (0.24 + 0.08 * bob);
                    double ry = cy + 0.08 + bob * 0.58;
                    double rz = cz + Math.sin(ang) * (0.24 + 0.08 * bob);
                    float a = Mth.sin(bob * Mth.PI) * 0.72F;
                    emitVerticalSpark(glowVc, wmat, rx, ry, rz, 0.024F, 0.065F, 0.92F, 0.05F, 0.10F, a);
                }
            }
        }

        ps.popPose();
        buffer.endBatch(glowType);
    }

    private static void emitFloorRing(
            VertexConsumer vc, Matrix4f mat,
            double cx, double cy, double cz, float r, float w,
            float cr, float cg, float cb, float ca
    ) {
        int segs = 16;
        for (int i = 0; i < segs; i++) {
            double a0 = (Math.PI * 2.0 * i) / segs;
            double a1 = (Math.PI * 2.0 * (i + 1)) / segs;
            float x0i = (float) (cx + Math.cos(a0) * (r - w)), z0i = (float) (cz + Math.sin(a0) * (r - w));
            float x0o = (float) (cx + Math.cos(a0) * (r + w)), z0o = (float) (cz + Math.sin(a0) * (r + w));
            float x1i = (float) (cx + Math.cos(a1) * (r - w)), z1i = (float) (cz + Math.sin(a1) * (r - w));
            float x1o = (float) (cx + Math.cos(a1) * (r + w)), z1o = (float) (cz + Math.sin(a1) * (r + w));
            float y = (float) cy;
            vc.addVertex(mat, x0i, y, z0i).setColor(cr, cg, cb, ca).setUv(0, 0).setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(0, 1, 0);
            vc.addVertex(mat, x0o, y, z0o).setColor(cr, cg, cb, ca).setUv(1, 0).setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(0, 1, 0);
            vc.addVertex(mat, x1o, y, z1o).setColor(cr, cg, cb, ca).setUv(1, 1).setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(0, 1, 0);
            vc.addVertex(mat, x1i, y, z1i).setColor(cr, cg, cb, ca).setUv(0, 1).setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(0, 1, 0);
        }
    }

    private static void emitVerticalSpark(
            VertexConsumer vc, Matrix4f mat,
            double x, double y, double z, float hw, float hh,
            float cr, float cg, float cb, float ca
    ) {
        float fx = (float) x, fy = (float) y, fz = (float) z;
        // Crossed vertical quads
        vc.addVertex(mat, fx - hw, fy - hh, fz).setColor(cr, cg, cb, ca).setUv(0, 1).setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(0, 0, 1);
        vc.addVertex(mat, fx + hw, fy - hh, fz).setColor(cr, cg, cb, ca).setUv(1, 1).setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(0, 0, 1);
        vc.addVertex(mat, fx + hw, fy + hh, fz).setColor(cr, cg, cb, ca).setUv(1, 0).setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(0, 0, 1);
        vc.addVertex(mat, fx - hw, fy + hh, fz).setColor(cr, cg, cb, ca).setUv(0, 0).setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(0, 0, 1);

        vc.addVertex(mat, fx, fy - hh, fz - hw).setColor(cr, cg, cb, ca).setUv(0, 1).setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(1, 0, 0);
        vc.addVertex(mat, fx, fy - hh, fz + hw).setColor(cr, cg, cb, ca).setUv(1, 1).setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(1, 0, 0);
        vc.addVertex(mat, fx, fy + hh, fz + hw).setColor(cr, cg, cb, ca).setUv(1, 0).setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(1, 0, 0);
        vc.addVertex(mat, fx, fy + hh, fz - hw).setColor(cr, cg, cb, ca).setUv(0, 0).setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(1, 0, 0);
    }

    @SubscribeEvent
    public static void onRenderGui(RenderGuiEvent.Post event) {
        BadCompositionSyncPayload p = BadCompositionClientState.getLatest();
        if (!p.beingPulled() && p.completingFraction() <= 0.01F && p.exposureFraction() <= 0.02F) return;

        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.options.hideGui || mc.player.isSpectator()) return;

        GuiGraphics gg = event.getGuiGraphics();
        int sw = mc.getWindow().getGuiScaledWidth();
        int sh = mc.getWindow().getGuiScaledHeight();
        int cx = sw / 2;

        // 1. Subtle crimson compulsion edge vignette when exposed / compelled
        if (p.beingPulled()) {
            float pulse = 0.5F + 0.5F * Mth.sin(System.currentTimeMillis() * (p.compelled() ? 0.018F : 0.008F));
            int alpha = p.compelled()
                    ? Math.round((0.28F + 0.16F * pulse) * 255.0F)
                    : Math.round((0.06F + 0.14F * p.exposureFraction()) * 255.0F);
            int col = (alpha << 24) | 0x8A0612;
            int edge = p.compelled() ? 22 : 12;
            gg.fill(0, 0, sw, edge, col);
            gg.fill(0, sh - edge, sw, sh, col);
            gg.fill(0, edge, edge, sh - edge, col);
            gg.fill(sw - edge, edge, sw, sh - edge, col);
        }

        // 2. Rescuer 50%-HP Blood Sacrifice completion progress bar
        if (p.completingFraction() > 0.01F) {
            int bw = 170;
            int bx = cx - bw / 2;
            int by = sh / 2 + 28;
            int pct = Math.round(Mth.clamp(p.completingFraction(), 0.0F, 1.0F) * 100.0F);
            String txt = I18n.get("hud.breachable.bad_composition.completing", pct);
            bw = Math.max(bw, mc.font.width(txt) + 14);
            bx = cx - bw / 2;
            gg.fill(bx - 3, by - 14, bx + bw + 3, by + 10, 0xCC1E060A);
            gg.renderOutline(bx - 3, by - 14, bw + 6, 24, 0xFFFF2233);
            gg.drawCenteredString(mc.font, txt, cx, by - 11, 0xFFFF6677);
            gg.fill(bx, by, bx + bw, by + 5, 0xFF2E0A10);
            gg.fill(bx, by, bx + Math.round(bw * Mth.clamp(p.completingFraction(), 0.0F, 1.0F)), by + 5, 0xFFFF2233);
            return;
        }

        // 3. Exposure / Compelled warning HUD
        if (p.beingPulled() || p.exposureFraction() > 0.02F) {
            int bw = 156;
            int by = 48;
            int pct = Math.round(Mth.clamp(p.exposureFraction(), 0.0F, 1.0F) * 100.0F);
            String txt = p.compelled()
                    ? I18n.get("hud.breachable.bad_composition.compelled")
                    : I18n.get("hud.breachable.bad_composition.exposure", pct);
            bw = Math.max(bw, mc.font.width(txt) + 16);
            int bx = cx - bw / 2;
            int border = p.compelled() ? 0xFFFF1A2A : 0xCCDD4455;
            gg.fill(bx - 3, by - 13, bx + bw + 3, by + 10, p.compelled() ? 0xDD42040A : 0xAA1C060A);
            gg.renderOutline(bx - 3, by - 13, bw + 6, 23, border);
            gg.drawCenteredString(mc.font, txt, cx, by - 10, p.compelled() ? 0xFFFF4455 : 0xFFFFAA99);
            gg.fill(bx, by, bx + bw, by + 4, 0xFF26090D);
            gg.fill(bx, by, bx + Math.round(bw * Mth.clamp(p.exposureFraction(), 0.0F, 1.0F)), by + 4, p.compelled() ? 0xFFFF1122 : 0xFFEE4444);
        }
    }
}
