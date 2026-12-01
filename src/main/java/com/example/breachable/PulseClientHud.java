package com.example.breachable;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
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

import java.util.List;

/** Renders the biometric scanner HUD and projects 3D heartbeat pings through walls. */
@EventBusSubscriber(modid = Breachable.MOD_ID, bus = EventBusSubscriber.Bus.GAME, value = Dist.CLIENT)
public final class PulseClientHud {
    private static final Matrix4f LAST_MODEL_VIEW = new Matrix4f();
    private static final Matrix4f LAST_PROJECTION = new Matrix4f();
    private static Vec3 lastCamPos = Vec3.ZERO;
    private static boolean hasMatrix = false;

    private PulseClientHud() {}

    @SubscribeEvent
    public static void onClientLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        PulseClientState.clear();
        hasMatrix = false;
    }

    @SubscribeEvent
    public static void onRenderLevel(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) return;
        if (!PulseClientState.isFresh()) return;

        LAST_MODEL_VIEW.set(event.getModelViewMatrix());
        LAST_PROJECTION.set(event.getProjectionMatrix());
        lastCamPos = event.getCamera().getPosition();
        hasMatrix = true;
    }

    @SubscribeEvent
    public static void onRenderGui(RenderGuiEvent.Post event) {
        if (!PulseClientState.isFresh()) return;

        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.options.hideGui) return;

        GuiGraphics gg = event.getGuiGraphics();
        int w = gg.guiWidth();
        int h = gg.guiHeight();
        boolean shared = PulseClientState.isSharedFromTeammate();
        boolean jammed = PulseClientState.isJammed();
        boolean emp = PulseClientState.isEmpDisabled();

        // Full scanner frame for the active user, subtler tint for teammates receiving shared pings
        if (!shared) {
            int tint = jammed ? 0x26FF1A1A : (emp ? 0x261AA3FF : 0x1E0A3B66);
            gg.fill(0, 0, w, h, tint);

            int border = jammed ? 0xAAFF3333 : (emp ? 0xAA33CCFF : 0x8833B5FF);
            int pad = 12;
            int corner = 18;
            // Four corner brackets
            gg.fill(pad, pad, pad + corner, pad + 2, border);
            gg.fill(pad, pad, pad + 2, pad + corner, border);
            gg.fill(w - pad - corner, pad, w - pad, pad + 2, border);
            gg.fill(w - pad - 2, pad, w - pad, pad + corner, border);
            gg.fill(pad, h - pad - 2, pad + corner, h - pad, border);
            gg.fill(pad, h - pad - corner, pad + 2, h - pad, border);
            gg.fill(w - pad - corner, h - pad - 2, w - pad, h - pad, border);
            gg.fill(w - pad - 2, h - pad - corner, w - pad, h - pad, border);
        }

        // Top-center status header
        String statusText;
        int statusColor;
        if (emp) {
            statusText = I18n.get("hud.breachable.pulse.emp");
            statusColor = 0x55D8FF;
        } else if (jammed) {
            statusText = I18n.get("hud.breachable.pulse.jammed");
            statusColor = 0xFF4444;
        } else if (shared) {
            statusText = I18n.get("hud.breachable.pulse.team_feed");
            statusColor = 0x66D9FF;
        } else {
            int count = PulseClientState.getPings().size();
            statusText = count > 0
                    ? I18n.get("hud.breachable.pulse.signals", count)
                    : I18n.get("hud.breachable.pulse.active");
            statusColor = count > 0 ? 0xFF5555 : 0x66D9FF;
        }
        gg.drawCenteredString(mc.font, statusText, w / 2, 16, statusColor);

        if (jammed || emp || !hasMatrix) return;

        // Project 3D heartbeat pings to 2D screen space
        List<PulsePingPayload.Ping> pings = PulseClientState.getPings();
        if (pings.isEmpty()) return;

        float pulsePhase = (PulseClientState.getAgeMs() % 700L) / 700.0f;

        for (PulsePingPayload.Ping ping : pings) {
            float rx = (float) (ping.x() - lastCamPos.x);
            float ry = (float) (ping.y() - lastCamPos.y);
            float rz = (float) (ping.z() - lastCamPos.z);

            Vector4f clip = new Vector4f(rx, ry, rz, 1.0f);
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

            boolean onScreen = !behind && Math.abs(ndcX) <= 1.05f && Math.abs(ndcY) <= 1.05f;
            int sx = Math.round((ndcX * 0.5f + 0.5f) * w);
            int sy = Math.round((0.5f - ndcY * 0.5f) * h);

            if (onScreen) {
                drawHeartbeatBlip(gg, mc, sx, sy, ping.distance(), ping.isPlayer(), pulsePhase);
            } else {
                // Screen-edge directional arrow for off-screen pings
                int cx = Mth.clamp(sx, 20, w - 20);
                int cy = Mth.clamp(sy, 26, h - 20);
                gg.fill(cx - 3, cy - 3, cx + 4, cy + 4, 0xCCFF2A2A);
                gg.fill(cx - 1, cy - 1, cx + 2, cy + 2, 0xFFFFFFFF);
            }
        }
    }

    private static void drawHeartbeatBlip(
            GuiGraphics gg,
            Minecraft mc,
            int sx,
            int sy,
            float distance,
            boolean isPlayer,
            float pulsePhase
    ) {
        int baseRadius = Mth.clamp((int) (18.0f - distance * 0.85f), 6, 16);
        int waveRadius = baseRadius + (int) (pulsePhase * 12.0f);
        int waveAlpha = (int) ((1.0f - pulsePhase) * 200.0f);

        int coreColor = isPlayer ? 0xEEFF2626 : 0xEEFF8826;
        int waveColor = (waveAlpha << 24) | (isPlayer ? 0xFF3333 : 0xFF9933);

        // Pulsing outer radar ring
        drawOutlineBox(gg, sx, sy, waveRadius, waveColor);
        // Inner target bracket
        drawOutlineBox(gg, sx, sy, baseRadius, coreColor);

        // Bright center pulse core
        gg.fill(sx - 2, sy - 2, sx + 3, sy + 3, coreColor);
        gg.fill(sx - 1, sy - 1, sx + 2, sy + 2, 0xFFFFFFFF);

        // Distance readout below
        String distText = String.format("%.1fm", distance);
        gg.drawCenteredString(mc.font, distText, sx, sy + baseRadius + 4, isPlayer ? 0xFF6666 : 0xFFBB66);
    }

    private static void drawOutlineBox(GuiGraphics gg, int cx, int cy, int r, int color) {
        gg.fill(cx - r, cy - r, cx + r + 1, cy - r + 1, color);
        gg.fill(cx - r, cy + r, cx + r + 1, cy + r + 1, color);
        gg.fill(cx - r, cy - r, cx - r + 1, cy + r + 1, color);
        gg.fill(cx + r, cy - r, cx + r + 1, cy + r + 1, color);
    }
}