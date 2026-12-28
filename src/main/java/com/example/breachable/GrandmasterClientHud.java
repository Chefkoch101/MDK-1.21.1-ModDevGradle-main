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
 * Renders the King's Grandmaster Command HUD:
 * - Compact royal gold/crimson status banner during active Gambit Tempo or Tactical Pin
 * - 3D projected pulsing Chess-Pin markers through walls for pinned enemies who move!
 */
@EventBusSubscriber(modid = Breachable.MOD_ID, bus = EventBusSubscriber.Bus.GAME, value = Dist.CLIENT)
public final class GrandmasterClientHud {
    private static final Matrix4f LAST_MODEL_VIEW = new Matrix4f();
    private static final Matrix4f LAST_PROJECTION = new Matrix4f();
    private static Vec3 lastCamPos = Vec3.ZERO;
    private static boolean hasMatrix = false;

    private GrandmasterClientHud() {}

    @SubscribeEvent
    public static void onClientLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        GrandmasterClientState.clear();
        hasMatrix = false;
    }

    @SubscribeEvent
    public static void onRenderLevel(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) return;
        GrandmasterSyncPayload p = GrandmasterClientState.getFresh();
        if (p == null || p.pins().isEmpty()) return;

        LAST_MODEL_VIEW.set(event.getModelViewMatrix());
        LAST_PROJECTION.set(event.getProjectionMatrix());
        lastCamPos = event.getCamera().getPosition();
        hasMatrix = true;
    }

    @SubscribeEvent
    public static void onRenderGui(RenderGuiEvent.Post event) {
        GrandmasterSyncPayload p = GrandmasterClientState.getFresh();
        if (p == null) return;

        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.options.hideGui) return;

        GuiGraphics gg = event.getGuiGraphics();
        int sw = mc.getWindow().getGuiScaledWidth();
        int sh = mc.getWindow().getGuiScaledHeight();

        // 1. Render 3D projected Chess-Pin markers through walls
        if (hasMatrix && !p.pins().isEmpty()) {
            for (GrandmasterSyncPayload.PinMarker pin : p.pins()) {
                renderPinMarker(gg, mc, sw, sh, pin);
            }
        }

        // 2. Render compact top-center Royal Command banner
        if (p.bannerMode() != 0 && p.ticksRemaining() > 0) {
            float frac = Mth.clamp(p.ticksRemaining() / (float) Math.max(1, p.totalTicks()), 0.0F, 1.0F);
            String title;
            int accentColor;
            int bgColor;
            switch (p.bannerMode()) {
                case 1 -> {
                    title = I18n.get("hud.breachable.grandmaster_tempo", p.kingName());
                    accentColor = 0xFFFFD147; // Royal Gold
                    bgColor = 0xB8261C06;
                }
                case 2 -> {
                    title = I18n.get("hud.breachable.grandmaster_pin_active");
                    accentColor = 0xFFFF8C2E; // Amber-Orange
                    bgColor = 0xB82B1306;
                }
                default -> {
                    title = I18n.get("hud.breachable.grandmaster_pinned_warning");
                    accentColor = 0xFFFF384B; // Crimson
                    bgColor = 0xC833080E;
                }
            }

            int bw = Math.max(176, mc.font.width(title) + 28);
            int bh = 22;
            int bx = (sw - bw) / 2;
            int by = 46;

            gg.fill(bx, by, bx + bw, by + bh, bgColor);
            gg.fill(bx, by, bx + bw, by + 1, accentColor);
            gg.fill(bx, by + bh - 3, bx + (int) (bw * frac), by + bh, accentColor);
            gg.drawCenteredString(mc.font, title, bx + bw / 2, by + 5, accentColor);
        }
    }

    private static void renderPinMarker(
            GuiGraphics gg, Minecraft mc, int sw, int sh, GrandmasterSyncPayload.PinMarker pin
    ) {
        double dx = pin.x() - lastCamPos.x;
        double dy = pin.y() - lastCamPos.y;
        double dz = pin.z() - lastCamPos.z;

        Vector4f clip = new Vector4f((float) dx, (float) dy, (float) dz, 1.0F);
        LAST_MODEL_VIEW.transform(clip);
        LAST_PROJECTION.transform(clip);
        if (clip.w <= 0.05F) return;

        float ndcX = clip.x / clip.w;
        float ndcY = clip.y / clip.w;
        if (ndcX < -1.08F || ndcX > 1.08F || ndcY < -1.08F || ndcY > 1.08F) return;

        int sx = (int) ((ndcX * 0.5F + 0.5F) * sw);
        int sy = (int) ((1.0F - (ndcY * 0.5F + 0.5F)) * sh);

        float life = Mth.clamp(pin.remainingTicks() / (float) Math.max(1, pin.maxTicks()), 0.15F, 1.0F);
        float pulse = 0.72F + 0.28F * Mth.sin(System.currentTimeMillis() * 0.014F);
        int alpha = Mth.clamp((int) (255 * life * pulse), 48, 255);
        int gold = (alpha << 24) | 0xFFCC33;
        int crimson = (alpha << 24) | 0xFF3344;

        // Crisp royal diamond crosshair + crown pips
        int r = 7;
        gg.fill(sx - r, sy - 1, sx + r + 1, sy + 1, crimson);
        gg.fill(sx - 1, sy - r, sx + 1, sy + r + 1, crimson);
        gg.fill(sx - 4, sy - 4, sx + 5, sy - 3, gold);
        gg.fill(sx - 4, sy + 4, sx + 5, sy + 5, gold);
        gg.fill(sx - 4, sy - 4, sx - 3, sy + 5, gold);
        gg.fill(sx + 4, sy - 4, sx + 5, sy + 5, gold);
        gg.fill(sx - 1, sy - 1, sx + 2, sy + 2, gold);

        double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
        String label = pin.targetName() + " [" + (int) Math.round(dist) + "m]";
        gg.drawCenteredString(mc.font, label, sx, sy - 17, gold);
    }
}
