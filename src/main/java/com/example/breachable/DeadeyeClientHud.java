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
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;

/**
 * Client renderer & Soft Head Aim-Lock controller for the Deadeye Visor (Wave 28b):
 * - Renders the almost-transparent crimson targeting laser in 3D world space using
 *   AFTER_TRANSLUCENT_BLOCKS + MultiBufferSource crossed 3D quads (100% Iris/Sodium shader-safe!).
 * - Renders the lock-on reticle & progress bar for the Deadeye caster AND urgent warning HUD for the victim.
 * - Applies smooth, gentle Head Aim-Lock while locked on with a pistol!
 */
@EventBusSubscriber(modid = Breachable.MOD_ID, value = Dist.CLIENT)
public final class DeadeyeClientHud {
    private DeadeyeClientHud() {}

    @SubscribeEvent
    public static void onClientLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        DeadeyeClientState.clear();
    }

    /** Soft Head Aim-Lock: smoothly nudges pitch & yaw toward the locked enemy's head while holding a pistol. */
    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        DeadeyeSyncPayload p = DeadeyeClientState.getLatest();
        if (!p.activePistolVisor() || !p.casterLocked() || !p.hasTarget()) return;

        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null || mc.screen != null) return;
        if (!player.isAlive() || player.isSpectator()) return;
        if (!SilentStepManager.isAllowedPistol(player.getMainHandItem())) return;

        Vec3 targetHead = new Vec3(p.headX(), p.headY(), p.headZ());
        for (Entity e : mc.level.entitiesForRendering()) {
            if (e.getUUID().equals(p.targetUuid()) && e.isAlive()) {
                targetHead = e.getEyePosition();
                break;
            }
        }

        Vec3 eye = player.getEyePosition();
        double dx = targetHead.x - eye.x;
        double dy = targetHead.y - eye.y;
        double dz = targetHead.z - eye.z;
        double horiz = Math.sqrt(dx * dx + dz * dz);
        if (horiz < 0.05) return;

        float desiredYaw = (float) (Mth.atan2(dz, dx) * (180.0 / Math.PI)) - 90.0F;
        float desiredPitch = (float) (-(Mth.atan2(dy, horiz) * (180.0 / Math.PI)));

        float yawDiff = Mth.wrapDegrees(desiredYaw - player.getYRot());
        float pitchDiff = Mth.clamp(desiredPitch, -89.0F, 89.0F) - player.getXRot();

        // Only engage soft assist within reasonable tracking cone (~28 degrees)
        if (Math.abs(yawDiff) > 28.0F || Math.abs(pitchDiff) > 28.0F) return;

        float strength = Mth.clamp(Wave8Config.DEADEYE_AIM_ASSIST_STRENGTH.get().floatValue(), 0.04F, 0.75F);
        float maxStep = Mth.clamp(Wave8Config.DEADEYE_MAX_TURN_DEG_PER_TICK.get().floatValue(), 0.5F, 16.0F);

        float dyaw = Mth.clamp(yawDiff * strength, -maxStep, maxStep);
        float dpitch = Mth.clamp(pitchDiff * strength, -maxStep, maxStep);

        player.setYRot(player.getYRot() + dyaw);
        player.setXRot(Mth.clamp(player.getXRot() + dpitch, -89.0F, 89.0F));
    }

    /** Renders the subtle, almost-transparent crimson targeting laser in 3D world space (100% Iris-shader-safe!). */
    @SubscribeEvent
    public static void onRenderLevel(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) return;
        DeadeyeSyncPayload p = DeadeyeClientState.getLatest();
        if (p.lasers().isEmpty()) return;

        Minecraft mc = Minecraft.getInstance();
        LocalPlayer local = mc.player;
        if (local == null || mc.level == null) return;

        Vec3 camPos = event.getCamera().getPosition();
        float pt = event.getPartialTick().getGameTimeDeltaPartialTick(true);
        boolean firstPerson = mc.options.getCameraType().isFirstPerson();
        float baseAlpha = Mth.clamp(Wave8Config.DEADEYE_LASER_ALPHA.get().floatValue(), 0.06F, 0.85F);

        PoseStack ps = event.getPoseStack();
        MultiBufferSource.BufferSource buffer = mc.renderBuffers().bufferSource();

        ps.pushPose();
        ps.translate(-camPos.x, -camPos.y, -camPos.z);
        Matrix4f mat = ps.last().pose();

        VertexConsumer vc = buffer.getBuffer(RenderType.entityTranslucent(R6DeployAnimHelper.SOLID_TEX));

        for (DeadeyeSyncPayload.LaserBeam beam : p.lasers()) {
            Vec3 start = new Vec3(beam.sx(), beam.sy(), beam.sz());
            Vec3 end = new Vec3(beam.ex(), beam.ey(), beam.ez());

            if (firstPerson && beam.casterUuid().equals(local.getUUID())) {
                Vec3 look = local.getViewVector(pt).normalize();
                Vec3 right = look.cross(new Vec3(0.0, 1.0, 0.0));
                if (right.lengthSqr() > 1e-4) right = right.normalize();
                start = camPos.add(look.scale(0.52)).add(right.scale(0.14)).add(0.0, -0.09, 0.0);
            } else {
                for (Entity e : mc.level.entitiesForRendering()) {
                    if (e.getUUID().equals(beam.casterUuid())) {
                        start = e.getEyePosition(pt).add(0.0, -0.05, 0.0);
                        break;
                    }
                }
            }
            for (Entity e : mc.level.entitiesForRendering()) {
                if (e.getUUID().equals(beam.targetUuid())) {
                    end = e.getEyePosition(pt);
                    break;
                }
            }

            Vec3 diff = end.subtract(start);
            double dist = diff.length();
            if (dist < 0.15) continue;
            Vec3 dir = diff.scale(1.0 / dist);
            Vec3 perpA = dir.cross(new Vec3(0.0, 1.0, 0.0));
            if (perpA.lengthSqr() < 1e-4) perpA = dir.cross(new Vec3(1.0, 0.0, 0.0));
            perpA = perpA.normalize();
            Vec3 perpB = dir.cross(perpA).normalize();

            float alpha = beam.locked() ? Math.min(0.45F, baseAlpha * 1.45F) : baseAlpha;
            float halfW = beam.locked() ? 0.0085F : 0.0060F;
            emitQuadStrip(vc, mat, start, end, perpA.scale(halfW), 1.00F, 0.12F, 0.14F, alpha);
            emitQuadStrip(vc, mat, start, end, perpB.scale(halfW), 1.00F, 0.12F, 0.14F, alpha);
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
        DeadeyeSyncPayload p = DeadeyeClientState.getLatest();
        if (!p.activePistolVisor() && !p.isVictim()) return;

        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.options.hideGui || mc.player.isSpectator()) return;

        GuiGraphics gg = event.getGuiGraphics();
        int sw = mc.getWindow().getGuiScaledWidth();
        int sh = mc.getWindow().getGuiScaledHeight();
        int cx = sw / 2;
        int cy = sh / 2;

        // 1. Caster Deadeye Optic HUD
        if (p.activePistolVisor()) {
            if (p.hasTarget() && p.casterProgress() > 0.02F) {
                float prog = Mth.clamp(p.casterProgress(), 0.0F, 1.0F);
                int r = Math.round(Mth.lerp(prog, 22.0F, 9.0F));
                int col = p.casterLocked() ? 0xEEFF2233 : 0xAAFF7744;
                // Converging tactical corner brackets around crosshair
                gg.fill(cx - r, cy - r, cx - r + 5, cy - r + 1, col);
                gg.fill(cx - r, cy - r, cx - r + 1, cy - r + 5, col);
                gg.fill(cx + r - 5, cy - r, cx + r, cy - r + 1, col);
                gg.fill(cx + r - 1, cy - r, cx + r, cy - r + 5, col);
                gg.fill(cx - r, cy + r - 1, cx - r + 5, cy + r, col);
                gg.fill(cx - r, cy + r - 5, cx - r + 1, cy + r, col);
                gg.fill(cx + r - 5, cy + r - 1, cx + r, cy + r, col);
                gg.fill(cx + r - 1, cy + r - 5, cx + r, cy + r, col);

                int bw = 112;
                int bx = cx - bw / 2;
                int by = cy + 22;
                String lbl = p.casterLocked()
                        ? I18n.get("hud.breachable.deadeye.locked", p.targetName())
                        : I18n.get("hud.breachable.deadeye.locking", Math.round(prog * 100.0F));
                gg.drawCenteredString(mc.font, lbl, cx, by - 11, p.casterLocked() ? 0xFFFF3344 : 0xFFFFAA55);
                gg.fill(bx, by, bx + bw, by + 4, 0xAA1A0A0D);
                gg.fill(bx, by, bx + Math.round(bw * prog), by + 4, p.casterLocked() ? 0xFFFF2233 : 0xFFFF8833);
            } else {
                gg.drawCenteredString(mc.font, I18n.get("hud.breachable.deadeye.ready"), cx, sh - 54, 0xAAFF6666);
            }
        }

        // 2. Victim Urgent Deadeye Lock Warning Banner!
        if (p.isVictim()) {
            boolean flash = ((System.currentTimeMillis() / (p.victimLocked() ? 130L : 240L)) & 1L) == 0L;
            int by = 32;
            String warn = p.victimLocked()
                    ? I18n.get("hud.breachable.deadeye.victim_locked")
                    : I18n.get("hud.breachable.deadeye.victim_locking", Math.round(p.victimProgress() * 100.0F));
            int tw = mc.font.width(warn);
            int bg = p.victimLocked()
                    ? (flash ? 0xDD6A0812 : 0xBB34040A)
                    : (flash ? 0xBB4A180A : 0x99260C06);
            int border = p.victimLocked() ? 0xFFFF2233 : 0xFFFF8833;
            gg.fill(cx - tw / 2 - 10, by - 4, cx + tw / 2 + 10, by + 13, bg);
            gg.renderOutline(cx - tw / 2 - 10, by - 4, tw + 20, 17, border);
            gg.drawCenteredString(mc.font, warn, cx, by, p.victimLocked() ? 0xFFFF5555 : 0xFFFFCC66);
        }
    }
}
