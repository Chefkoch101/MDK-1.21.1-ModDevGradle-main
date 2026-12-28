package com.example.breachable;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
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
import org.joml.Vector4f;

/**
 * Renders Deimos's live 3D DeathMARK crimson tracking crosshair through walls (for Deimos)
 * and the periodic counter-ping + hunted banner (for the targeted Defender).
 */
@EventBusSubscriber(modid = Breachable.MOD_ID, bus = EventBusSubscriber.Bus.GAME, value = Dist.CLIENT)
public final class DeimosClientHud {
    private static final Matrix4f LAST_MODEL_VIEW = new Matrix4f();
    private static final Matrix4f LAST_PROJECTION = new Matrix4f();
    private static Vec3 lastCamPos = Vec3.ZERO;
    private static boolean hasMatrix = false;

    private DeimosClientHud() {}

    @SubscribeEvent
    public static void onClientLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        DeimosClientState.clear();
        hasMatrix = false;
    }

    @SubscribeEvent
    public static void onRenderLevel(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) return;
        if (DeimosClientState.getActiveSync() == null) return;
        LAST_MODEL_VIEW.set(event.getModelViewMatrix());
        LAST_PROJECTION.set(event.getProjectionMatrix());
        lastCamPos = event.getCamera().getPosition();
        hasMatrix = true;
    }

    @SubscribeEvent
    public static void onRenderGui(RenderGuiEvent.Post event) {
        DeimosSyncPayload s = DeimosClientState.getActiveSync();
        if (s == null || !s.active()) return;

        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.options.hideGui) return;

        GuiGraphics gg = event.getGuiGraphics();
        int w = gg.guiWidth();
        int h = gg.guiHeight();
        long now = System.currentTimeMillis();
        float pulse = 0.65f + 0.35f * Mth.sin(now * 0.012f);

        // 1. Subtle crimson status banner at top-right/top-center below roster
        float secs = s.ticksRemaining() / 20.0f;
        float frac = Mth.clamp(s.ticksRemaining() / (float) Math.max(1, s.totalTicks()), 0.0f, 1.0f);
        String status;
        if (s.jammed()) {
            status = I18n.get("hud.breachable.deimos.jammed");
        } else if (s.deploying()) {
            status = s.isHunter()
                    ? I18n.get("hud.breachable.deimos.deploying_hunter", s.labelKit(), String.format("%.1f", secs))
                    : I18n.get("hud.breachable.deimos.deploying_victim", String.format("%.1f", secs));
        } else {
            status = s.isHunter()
                    ? I18n.get("hud.breachable.deimos.active_hunter", s.labelKit(), String.format("%.1f", secs))
                    : I18n.get("hud.breachable.deimos.active_victim", String.format("%.1f", secs));
        }

        int sw = mc.font.width(status);
        int bx = (w - sw) / 2 - 10;
        int by = 46;
        int bw = sw + 20;
        int borderCol = s.jammed() ? 0xCC9966FF : (s.isHunter() ? 0xDDE62E3D : 0xEEFF2233);
        gg.fill(bx, by, bx + bw, by + 16, 0xCC18080D);
        gg.renderOutline(bx, by, bw, 16, borderCol);
        gg.fill(bx + 1, by + 14, bx + 1 + Math.round((bw - 2) * frac), by + 15, borderCol);
        gg.drawCenteredString(mc.font, status, w / 2, by + 4, s.jammed() ? 0xCCAAFF : 0xFF6677);

        // 2. Project 3D live DeathMARK tracker (or counter-ping) through walls
        if (!s.hasMarker() || !hasMatrix) return;

        Vec3 targetPos = new Vec3(s.markerX(), s.markerY(), s.markerZ());
        float dist = (float) player.getEyePosition().distanceTo(targetPos);

        Vector4f clip = new Vector4f(
                (float) (targetPos.x - lastCamPos.x),
                (float) (targetPos.y - lastCamPos.y),
                (float) (targetPos.z - lastCamPos.z),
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

        boolean onScreen = !behind && Math.abs(ndcX) <= 1.02f && Math.abs(ndcY) <= 1.02f;
        int sx = Math.round((ndcX * 0.5f + 0.5f) * w);
        int sy = Math.round((0.5f - ndcY * 0.5f) * h);
        int core = (Math.round(pulse * 235) << 24) | 0xFF2233;

        if (onScreen) {
            int r = s.isHunter() ? 11 : 9;
            // Iconic crimson DeathMARK crosshair reticle around live target
            gg.fill(sx - r, sy - r, sx + r + 1, sy - r + 1, core);
            gg.fill(sx - r, sy + r, sx + r + 1, sy + r + 1, core);
            gg.fill(sx - r, sy - r, sx - r + 1, sy + r + 1, core);
            gg.fill(sx + r, sy - r, sx + r + 1, sy + r + 1, core);
            // Crosshair ticks
            gg.fill(sx - r - 4, sy, sx - r + 2, sy + 1, core);
            gg.fill(sx + r - 1, sy, sx + r + 5, sy + 1, core);
            gg.fill(sx, sy - r - 4, sx + 1, sy - r + 2, core);
            gg.fill(sx, sy + r - 1, sx + 1, sy + r + 5, core);
            gg.fill(sx - 1, sy - 1, sx + 2, sy + 2, 0xFFFFFFFF);

            String tag = s.isHunter()
                    ? ("§c✦ §f" + s.labelKit().toUpperCase() + " §7" + String.format("%.1fm", dist))
                    : ("§c⚠ DEIMOS §7" + String.format("%.1fm", dist));
            int tw = mc.font.width(tag) + 8;
            int tx = sx - tw / 2;
            int ty = sy - r - 15;
            gg.fill(tx, ty, tx + tw, ty + 11, 0xCC1A070C);
            gg.renderOutline(tx, ty, tw, 11, 0xDDE62E3D);
            gg.drawCenteredString(mc.font, tag, sx, ty + 2, 0xFFFFFF);
        } else {
            int cx = Mth.clamp(sx, 26, w - 26);
            int cy = Mth.clamp(sy, 32, h - 26);
            gg.fill(cx - 4, cy - 4, cx + 5, cy + 5, 0xEEFF2233);
            gg.fill(cx - 1, cy - 1, cx + 2, cy + 2, 0xFFFFFFFF);
            String shortTag = s.isHunter() ? s.labelKit() : "DEIMOS";
            gg.drawCenteredString(mc.font, "§c" + shortTag, cx, cy + 7, 0xFF6677);
        }
    }
}
