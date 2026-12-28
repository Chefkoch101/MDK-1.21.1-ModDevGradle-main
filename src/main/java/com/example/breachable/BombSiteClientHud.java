package com.example.breachable;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.joml.Vector4f;

/**
 * Renders sleek, micro R6-style 3D objective markers (A / B) in the center of active Bomb Sites
 * visible through walls (immediately for Defenders, and for Attackers as soon as they locate the bombs!).
 */
@EventBusSubscriber(modid = Breachable.MOD_ID, bus = EventBusSubscriber.Bus.GAME, value = Dist.CLIENT)
public final class BombSiteClientHud {
    private static final Matrix4f LAST_MODEL_VIEW = new Matrix4f();
    private static final Matrix4f LAST_PROJECTION = new Matrix4f();
    private static Vec3 lastCamPos = Vec3.ZERO;
    private static boolean hasMatrix = false;

    private BombSiteClientHud() {}

    @SubscribeEvent
    public static void onClientLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        BombSiteClientState.clear();
        hasMatrix = false;
    }

    @SubscribeEvent
    public static void onRenderLevel(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) return;
        if (BombSiteClientState.getActive() == null) return;

        LAST_MODEL_VIEW.set(event.getModelViewMatrix());
        LAST_PROJECTION.set(event.getProjectionMatrix());
        lastCamPos = event.getCamera().getPosition();
        hasMatrix = true;
    }

    @SubscribeEvent
    public static void onRenderGui(RenderGuiEvent.Post event) {
        if (!Wave8Config.BOMB_DISCOVERY_SHOW_MARKERS.get()) return;
        BombSiteSyncPayload p = BombSiteClientState.getActive();
        if (p == null || !hasMatrix) return;

        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.options.hideGui) return;

        GuiGraphics gg = event.getGuiGraphics();
        int w = gg.guiWidth();
        int h = gg.guiHeight();
        long now = System.currentTimeMillis();
        float scale = Mth.clamp(Wave8Config.BOMB_DISCOVERY_MARKER_SCALE.get().floatValue(), 0.20f, 1.50f);

        // 1. Render A / B Site Center Pins
        for (BombSiteSyncPayload.SiteMarker site : p.sites()) {
            Vec3 worldPos = new Vec3(site.x(), site.y() + 1.15, site.z());
            float dist = (float) lastCamPos.distanceTo(worldPos);
            boolean isAtk = p.isAttacker();
            int fillCol = isAtk ? 0xD8D99B1E : 0xD02496C8;
            int borderCol = isAtk ? 0xFFFFDC55 : 0xFF66E2FF;
            drawCompactPin(gg, mc, w, h, worldPos, site.label(), dist, fillCol, borderCol, false, scale, now);
        }

        // 2. When Defuser is planted, render a crisp pulsing objective ping on the planted Defuser
        if (p.hasPlanted()) {
            Vec3 plantPos = new Vec3(p.plantX(), p.plantY() + 0.75, p.plantZ());
            float dist = (float) lastCamPos.distanceTo(plantPos);
            drawCompactPin(gg, mc, w, h, plantPos, "⚠", dist, 0xE6C4242E, 0xFFFF5555, true, scale, now);
        }
    }

    private static void drawCompactPin(
            GuiGraphics gg, Minecraft mc, int w, int h,
            Vec3 worldPos, String label, float dist,
            int fillCol, int borderCol, boolean pulse, float scale, long now
    ) {
        Vector4f clip = new Vector4f(
                (float) (worldPos.x - lastCamPos.x),
                (float) (worldPos.y - lastCamPos.y),
                (float) (worldPos.z - lastCamPos.z),
                1.0f
        );
        clip.mul(LAST_MODEL_VIEW);
        clip.mul(LAST_PROJECTION);

        boolean behind = clip.w <= 0.05f;
        float invW = 1.0f / Math.max(0.05f, Math.abs(clip.w));
        float ndcX = clip.x * invW;
        float ndcY = clip.y * invW;
        if (behind) {
            ndcX = -ndcX;
            ndcY = -ndcY;
        }

        boolean onScreen = !behind && Math.abs(ndcX) <= 0.96f && Math.abs(ndcY) <= 0.96f;
        float sx = (ndcX * 0.5f + 0.5f) * w;
        float sy = (0.5f - ndcY * 0.5f) * h;

        // Fade slightly when directly under crosshair so it never blocks gunfights
        double centerDist = Math.hypot(sx - (w * 0.5), sy - (h * 0.5));
        float alphaScale = (onScreen && centerDist < 20.0) ? 0.40f : 1.0f;
        if (pulse) {
            alphaScale *= (0.68f + 0.32f * Mth.sin(now * 0.015f));
        }

        int finalFill = applyAlpha(fillCol, alphaScale);
        int finalBorder = applyAlpha(borderCol, alphaScale);
        int txtCol = applyAlpha(0xFFFFFFFF, alphaScale);
        int distCol = applyAlpha(0xFFDDEEFF, alphaScale);

        if (onScreen) {
            int r = 7;
            gg.pose().pushPose();
            gg.pose().translate(sx, sy, 0.0f);
            gg.pose().scale(scale, scale, 1.0f);

            // Compact scaled tactical badge (at default scale 0.50 -> exactly 2/8 = 25% area!)
            gg.fill(-r, -r, r + 1, r + 1, finalFill);
            gg.renderOutline(-r, -r, r * 2 + 1, r * 2 + 1, finalBorder);
            // Tiny downward pointer chevron
            gg.fill(-2, r + 1, 3, r + 2, finalBorder);
            gg.fill(-1, r + 2, 2, r + 3, finalBorder);
            gg.fill(0, r + 3, 1, r + 4, finalBorder);

            gg.drawCenteredString(mc.font, label, 0, -3, txtCol);

            // Micro distance readout underneath
            String dStr = Math.round(dist) + "m";
            int dw = mc.font.width(dStr);
            gg.pose().pushPose();
            gg.pose().translate(-dw * 0.39f, r + 5.0f, 0.0f);
            gg.pose().scale(0.78f, 0.78f, 1.0f);
            gg.drawString(mc.font, dStr, 0, 0, distCol, true);
            gg.pose().popPose();

            gg.pose().popPose();
        } else {
            // Compact clamped screen-edge indicator
            float cx = Mth.clamp(sx, 10.0f, w - 10.0f);
            float cy = Mth.clamp(sy, 24.0f, h - 14.0f);
            int r = 6;
            gg.pose().pushPose();
            gg.pose().translate(cx, cy, 0.0f);
            gg.pose().scale(scale, scale, 1.0f);
            gg.fill(-r, -r, r + 1, r + 1, applyAlpha(fillCol, 0.78f));
            gg.renderOutline(-r, -r, r * 2 + 1, r * 2 + 1, applyAlpha(borderCol, 0.85f));
            gg.drawCenteredString(mc.font, label, 0, -3, 0xEEFFFFFF);
            gg.pose().popPose();
        }
    }

    private static int applyAlpha(int argb, float mult) {
        int a = (argb >>> 24) & 0xFF;
        int na = Mth.clamp(Math.round(a * mult), 18, 255);
        return (na << 24) | (argb & 0x00FFFFFF);
    }
}
