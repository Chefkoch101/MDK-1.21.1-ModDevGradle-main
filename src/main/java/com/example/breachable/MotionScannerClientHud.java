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
import net.neoforged.neoforge.client.event.ViewportEvent;
import org.joml.Matrix4f;
import org.joml.Vector4f;

/**
 * Renders the Seismic Motion Scanner HUD:
 * - Countdown / active scan banner for both teams (plus Jammer-Shielded indicator for defenders)
 * - Subtle seismic rumble during the active scan wave
 * - 3D projected pulsing motion-ping markers through walls for the scanning team
 */
@EventBusSubscriber(modid = Breachable.MOD_ID, bus = EventBusSubscriber.Bus.GAME, value = Dist.CLIENT)
public final class MotionScannerClientHud {
    private static final Matrix4f LAST_MODEL_VIEW = new Matrix4f();
    private static final Matrix4f LAST_PROJECTION = new Matrix4f();
    private static Vec3 lastCamPos = Vec3.ZERO;
    private static boolean hasMatrix = false;

    private MotionScannerClientHud() {}

    @SubscribeEvent
    public static void onClientLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        MotionScannerClientState.clear();
        hasMatrix = false;
    }

    @SubscribeEvent
    public static void onRenderLevel(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) return;
        MotionScannerSyncPayload p = MotionScannerClientState.getFresh();
        if (p == null || p.pings().isEmpty()) return;

        LAST_MODEL_VIEW.set(event.getModelViewMatrix());
        LAST_PROJECTION.set(event.getProjectionMatrix());
        lastCamPos = event.getCamera().getPosition();
        hasMatrix = true;
    }

    @SubscribeEvent
    public static void onCameraAngles(ViewportEvent.ComputeCameraAngles event) {
        MotionScannerSyncPayload p = MotionScannerClientState.getFresh();
        if (p == null || p.phase() != 2 || p.shieldedByJammer()) return;
        // Very subtle low-frequency seismic rumble during the active scan wave
        double t = System.currentTimeMillis() * 0.045;
        float amp = p.isEnemyTarget() ? 0.42f : 0.20f;
        event.setRoll(event.getRoll() + (float) Math.sin(t) * amp);
        event.setPitch(event.getPitch() + (float) Math.cos(t * 1.3) * (amp * 0.45f));
    }

    @SubscribeEvent
    public static void onRenderGui(RenderGuiEvent.Post event) {
        MotionScannerSyncPayload p = MotionScannerClientState.getFresh();
        if (p == null) return;

        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.options.hideGui) return;

        GuiGraphics gg = event.getGuiGraphics();
        int w = gg.guiWidth();
        int h = gg.guiHeight();
        long now = System.currentTimeMillis();
        float pulse = 0.65f + 0.35f * Mth.sin(now * 0.014f);

        // 1. Subtle screen border pulse during active seismic wave
        if (p.phase() == 2 && !p.shieldedByJammer()) {
            int edgeAlpha = Math.round((p.isEnemyTarget() ? 44 : 24) * pulse) << 24;
            int edgeCol = edgeAlpha | (p.isEnemyTarget() ? 0xFF3322 : 0xFFBB22);
            gg.fill(0, 0, w, 4, edgeCol);
            gg.fill(0, h - 4, w, h, edgeCol);
            gg.fill(0, 4, 4, h - 4, edgeCol);
            gg.fill(w - 4, 4, w, h - 4, edgeCol);
        }

        // 2. Top-center countdown / active scan banner
        if (p.phase() == 1 || p.phase() == 2) {
            float secs = p.ticksRemaining() / 20.0f;
            float frac = Mth.clamp(p.ticksRemaining() / (float) Math.max(1, p.totalTicks()), 0.0f, 1.0f);
            String txt;
            int bgCol;
            int borderCol;
            int txtCol;

            if (p.isEnemyTarget()) {
                if (p.shieldedByJammer()) {
                    txt = I18n.get("hud.breachable.motion_scan.enemy_jammed", String.format("%.1f", secs));
                    bgCol = 0xCC0A1C26;
                    borderCol = 0xEE44DDFF;
                    txtCol = 0x77EEFF;
                } else if (p.phase() == 1) {
                    txt = I18n.get("hud.breachable.motion_scan.enemy_warn", String.format("%.1f", secs));
                    bgCol = 0xCC261806;
                    borderCol = 0xEEFFAA22;
                    txtCol = 0xFFDD66;
                } else {
                    txt = I18n.get("hud.breachable.motion_scan.enemy_active", String.format("%.1f", secs));
                    bgCol = 0xDD30080A;
                    borderCol = 0xEEFF3333;
                    txtCol = 0xFF6666;
                }
            } else {
                if (p.phase() == 1) {
                    txt = I18n.get("hud.breachable.motion_scan.team_warn", String.format("%.1f", secs));
                    bgCol = 0xCC1E1808;
                    borderCol = 0xDDFFBB33;
                    txtCol = 0xFFDD77;
                } else {
                    txt = I18n.get("hud.breachable.motion_scan.team_active", String.format("%.1f", secs));
                    bgCol = 0xCC122018;
                    borderCol = 0xEE44FFAA;
                    txtCol = 0x77FFCC;
                }
            }

            int tw = mc.font.width(txt);
            int bx = (w - tw) / 2 - 10;
            int by = 64;
            int bw = tw + 20;
            gg.fill(bx, by, bx + bw, by + 16, bgCol);
            gg.renderOutline(bx, by, bw, 16, borderCol);
            gg.fill(bx + 1, by + 14, bx + 1 + Math.round((bw - 2) * frac), by + 15, borderCol);
            gg.drawCenteredString(mc.font, txt, w / 2, by + 4, txtCol);
        }

        // 3. Project 3D pulsing motion markers through walls for the scanning team
        if (p.pings().isEmpty() || !hasMatrix) return;

        for (MotionScannerSyncPayload.Ping pg : p.pings()) {
            Vec3 pos = new Vec3(pg.x(), pg.y(), pg.z());
            float dist = (float) player.getEyePosition().distanceTo(pos);
            float remFrac = Mth.clamp(pg.remainingTicks() / (float) Math.max(1, pg.maxTicks()), 0.0f, 1.0f);

            Vector4f clip = new Vector4f(
                    (float) (pos.x - lastCamPos.x),
                    (float) (pos.y - lastCamPos.y),
                    (float) (pos.z - lastCamPos.z),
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
            int col = (Math.round(pulse * 235) << 24) | 0xFF4422;

            if (onScreen) {
                int r = 10;
                gg.fill(sx - r, sy - r, sx + r + 1, sy - r + 1, col);
                gg.fill(sx - r, sy + r, sx + r + 1, sy + r + 1, col);
                gg.fill(sx - r, sy - r, sx - r + 1, sy + r + 1, col);
                gg.fill(sx + r, sy - r, sx + r + 1, sy + r + 1, col);
                gg.fill(sx - 2, sy - 2, sx + 3, sy + 3, 0xEEFF5522);
                gg.fill(sx - 1, sy - 1, sx + 2, sy + 2, 0xFFFFFFFF);

                String line1 = "§c◉ §6" + pg.kitName().toUpperCase();
                String line2 = "§f" + pg.targetName() + " §7" + String.format("%.1fm", dist);
                int cw = Math.max(mc.font.width(line1), mc.font.width(line2)) + 10;
                int tx = sx - cw / 2;
                int ty = sy - r - 25;
                gg.fill(tx, ty, tx + cw, ty + 22, 0xCC1C0D08);
                gg.renderOutline(tx, ty, cw, 22, 0xEEFF6622);
                gg.drawCenteredString(mc.font, line1, sx, ty + 2, 0xFFFFFF);
                gg.drawCenteredString(mc.font, line2, sx, ty + 12, 0xDDDDDD);
                gg.fill(tx + 1, ty + 20, tx + 1 + Math.round((cw - 2) * remFrac), ty + 21, 0xFFFFAA22);
            } else {
                int cx = Mth.clamp(sx, 26, w - 26);
                int cy = Mth.clamp(sy, 32, h - 26);
                gg.fill(cx - 4, cy - 4, cx + 5, cy + 5, 0xEEFF4422);
                gg.fill(cx - 1, cy - 1, cx + 2, cy + 2, 0xFFFFFFFF);
                gg.drawCenteredString(mc.font, "§6" + pg.kitName(), cx, cy + 7, 0xFFBB55);
            }
        }
    }
}
