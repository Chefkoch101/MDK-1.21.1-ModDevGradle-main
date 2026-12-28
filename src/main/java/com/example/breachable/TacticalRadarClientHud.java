package com.example.breachable;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;
import org.jetbrains.annotations.Nullable;

/**
 * Renders the Tactical Floor Radar as a crisp rotating 2D top-down HUD widget:
 * - UP = Player's facing direction (live rotated local floorplan + doors + glass + sweep line)
 * - Green (Clear) / Yellow (Caution) / Red (Alert) threat framing
 * - Shows enemy cameras & vision cones passively, and exact enemy positions + live look cones in Precision Mode
 */
@EventBusSubscriber(modid = Breachable.MOD_ID, bus = EventBusSubscriber.Bus.GAME, value = Dist.CLIENT)
public final class TacticalRadarClientHud {
    private static final int TEX_SIZE = 96;
    @Nullable private static DynamicTexture radarTex = null;
    @Nullable private static ResourceLocation radarTexId = null;

    private TacticalRadarClientHud() {}

    @SubscribeEvent
    public static void onClientLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        TacticalRadarClientState.clear();
    }

    private static ResourceLocation ensureTexture() {
        if (radarTex == null || radarTexId == null) {
            radarTex = new DynamicTexture(TEX_SIZE, TEX_SIZE, false);
            radarTexId = Minecraft.getInstance().getTextureManager().register("breachable_tactical_radar", radarTex);
        }
        return radarTexId;
    }

    /** Hides the right-side Vanilla scoreboard sidebar while the Tactical Floor Radar HUD is active so they never overlap. */
    @SubscribeEvent
    public static void onRenderGuiLayerPre(RenderGuiLayerEvent.Pre event) {
        if (!Wave8Config.RADAR_HIDE_SCOREBOARD_SIDEBAR.get()) return;
        if (TacticalRadarClientState.getFresh() == null) return;
        if ("scoreboard_sidebar".equals(event.getName().getPath())) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onRenderGui(RenderGuiEvent.Post event) {
        TacticalRadarPayload p = TacticalRadarClientState.getFresh();
        if (p == null) return;

        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.options.hideGui || player.isSpectator()) return;

        int escalated = TacticalRadarClientState.consumeAlertTransition(p.alertLevel());
        if (escalated > 0 && mc.level != null && !p.jammed() && !p.empDisabled()) {
            float pitch = escalated == 2 ? 1.65f : 1.25f;
            mc.level.playLocalSound(player.getX(), player.getY(), player.getZ(),
                    SoundEvents.NOTE_BLOCK_BIT.value(), SoundSource.PLAYERS, 0.35f, pitch, false);
        }

        GuiGraphics gg = event.getGuiGraphics();
        int sw = gg.guiWidth();
        int sh = gg.guiHeight();
        long now = System.currentTimeMillis();

        float scale = Mth.clamp(Wave8Config.RADAR_HUD_SCALE.get().floatValue(), 0.65f, 1.45f);
        int panelW = 108;
        int panelH = 132;
        int drawX = Math.round(sw - panelW * scale - 10.0f);
        int drawY = Math.round(sh - panelH * scale - 18.0f);

        int alert = p.alertLevel();
        int borderCol;
        int headerTextCol;
        String statusKey;
        if (p.empDisabled()) {
            borderCol = 0xDD33CCFF;
            headerTextCol = 0x66DDFF;
            statusKey = "hud.breachable.radar.emp";
        } else if (p.jammed()) {
            borderCol = 0xDDFF4466;
            headerTextCol = 0xFF6688;
            statusKey = "hud.breachable.radar.jammed";
        } else if (p.precisionMode()) {
            borderCol = 0xEE33FFBB;
            headerTextCol = 0x55FFCC;
            statusKey = "hud.breachable.radar.precision";
        } else if (alert >= 2) {
            boolean blink = ((now / 260L) & 1L) == 0L;
            borderCol = blink ? 0xEEFF2B3A : 0xCCAA1824;
            headerTextCol = 0xFF5566;
            statusKey = "hud.breachable.radar.alert";
        } else if (alert == 1) {
            borderCol = 0xDDFFBB22;
            headerTextCol = 0xFFCC44;
            statusKey = "hud.breachable.radar.caution";
        } else {
            borderCol = 0xCC2BE08A;
            headerTextCol = 0x55EEAA;
            statusKey = "hud.breachable.radar.clear";
        }

        gg.pose().pushPose();
        gg.pose().translate(drawX, drawY, 0.0f);
        gg.pose().scale(scale, scale, 1.0f);

        // Dark tactical radar frame
        gg.fill(0, 0, panelW, panelH, 0xD8071014);
        gg.renderOutline(0, 0, panelW, panelH, borderCol);
        gg.fill(1, 1, panelW - 1, 14, 0xEE0A181F);
        gg.fill(1, 14, panelW - 1, 15, borderCol);

        gg.pose().pushPose();
        gg.pose().translate(4.0f, 4.0f, 0.0f);
        gg.pose().scale(0.64f, 0.64f, 1.0f);
        gg.drawString(mc.font, I18n.get("hud.breachable.radar.title"), 0, 0, 0xCCEEFF, false);
        gg.pose().popPose();

        String statusTxt = I18n.get(statusKey);
        int stW = Math.round(mc.font.width(statusTxt) * 0.62f);
        gg.pose().pushPose();
        gg.pose().translate(panelW - stW - 4.0f, 4.0f, 0.0f);
        gg.pose().scale(0.62f, 0.62f, 1.0f);
        gg.drawString(mc.font, statusTxt, 0, 0, headerTextCol, false);
        gg.pose().popPose();

        int mapX = 6;
        int mapY = 18;
        int mapSize = TEX_SIZE;

        if (p.jammed() || p.empDisabled()) {
            gg.fill(mapX, mapY, mapX + mapSize, mapY + mapSize, 0xFF0A0D12);
            int seed = (int) (now / 45L);
            for (int i = 0; i < 18; i++) {
                int h = (seed * 31 + i * 97) * 0x9E3779B1;
                int sy = mapY + (Math.abs(h) % Math.max(1, mapSize - 4));
                int shh = 1 + (Math.abs(h >> 8) % 4);
                int col = p.empDisabled() ? 0x6644CCFF : ((i % 2 == 0) ? 0x66FF4466 : 0x55DDEEFF);
                gg.fill(mapX, sy, mapX + mapSize, Math.min(mapY + mapSize, sy + shh), col);
            }
            gg.renderOutline(mapX - 1, mapY - 1, mapSize + 2, mapSize + 2, borderCol);
        } else {
            ResourceLocation texId = ensureTexture();
            renderRadarPixels(player, p, now);
            gg.blit(texId, mapX, mapY, 0, 0, mapSize, mapSize, mapSize, mapSize);
            gg.renderOutline(mapX - 1, mapY - 1, mapSize + 2, mapSize + 2, borderCol);

            double range = Math.max(6.0, Wave8Config.RADAR_RANGE.get());
            double yawRad = Math.toRadians(player.getYRot());
            double fwdX = -Math.sin(yawRad);
            double fwdZ =  Math.cos(yawRad);
            double rightX = -Math.cos(yawRad);
            double rightZ = -Math.sin(yawRad);
            double halfPx = mapSize * 0.5;
            double pxPerBlock = (halfPx - 4.0) / range;

            for (TacticalRadarPayload.Contact c : p.contacts()) {
                if (c.kind() != 1 && c.kind() != 2) continue;
                double dx = c.x() - player.getX();
                double dz = c.z() - player.getZ();
                double rx = dx * rightX + dz * rightZ;
                double rf = dx * fwdX + dz * fwdZ;
                int cx = mapX + Mth.clamp((int) Math.round(halfPx + rx * pxPerBlock), 5, mapSize - 5);
                int cy = mapY + Mth.clamp((int) Math.round(halfPx - rf * pxPerBlock), 5, mapSize - 5);
                String arrow = c.kind() == 1 ? "▲" : "▼";
                gg.drawCenteredString(mc.font, arrow, cx, cy - 4, 0xFFFF6644);
            }
        }

        // Bottom Precision Mode energy / cooldown bar
        int barX = 6;
        int barY = 119;
        int barW = panelW - 12;
        gg.fill(barX, barY, barX + barW, barY + 5, 0xFF101B22);
        gg.renderOutline(barX, barY, barW, 5, 0xAA294352);
        if (p.precisionMode()) {
            float frac = Mth.clamp(p.precisionRemTicks() / (float) Math.max(1, p.precisionMaxTicks()), 0.0f, 1.0f);
            gg.fill(barX + 1, barY + 1, barX + 1 + Math.round((barW - 2) * frac), barY + 4, 0xFF33FFBB);
        } else if (p.cooldownRemTicks() > 0) {
            float readyFrac = 1.0f - Mth.clamp(p.cooldownRemTicks() / (float) Math.max(1, p.cooldownMaxTicks()), 0.0f, 1.0f);
            gg.fill(barX + 1, barY + 1, barX + 1 + Math.round((barW - 2) * readyFrac), barY + 4, 0xFFCC8833);
        } else {
            gg.fill(barX + 1, barY + 1, barX + barW - 1, barY + 4, 0xFF2BE08A);
        }

        String footer = p.precisionMode()
                ? I18n.get("hud.breachable.radar.prec_time", String.format("%.1f", p.precisionRemTicks() / 20.0f))
                : (p.cooldownRemTicks() > 0
                ? I18n.get("hud.breachable.radar.cd_time", (int) Math.ceil(p.cooldownRemTicks() / 20.0))
                : I18n.get("hud.breachable.radar.ready_hint"));
        gg.pose().pushPose();
        gg.pose().translate(6.0f, 125.5f, 0.0f);
        gg.pose().scale(0.56f, 0.56f, 1.0f);
        gg.drawString(mc.font, footer, 0, 0, 0xAADDCC, false);
        gg.pose().popPose();

        gg.pose().popPose();
    }

    private static void renderRadarPixels(LocalPlayer player, TacticalRadarPayload p, long nowMs) {
        if (radarTex == null) return;
        NativeImage img = radarTex.getPixels();
        if (img == null) return;

        int gridSize = TacticalRadarClientState.getCachedGridSize();
        int gCx = TacticalRadarClientState.getCachedCenterX();
        int gCz = TacticalRadarClientState.getCachedCenterZ();
        byte[] grid = TacticalRadarClientState.getCachedGrid();
        int halfGrid = gridSize / 2;

        double range = Math.max(6.0, Wave8Config.RADAR_RANGE.get());
        double halfTex = TEX_SIZE * 0.5;
        double blocksPerPx = range / (halfTex - 2.0);
        double pxPerBlock = 1.0 / blocksPerPx;

        double yawRad = Math.toRadians(player.getYRot());
        double fwdX = -Math.sin(yawRad);
        double fwdZ =  Math.cos(yawRad);
        double rightX = -Math.cos(yawRad);
        double rightZ = -Math.sin(yawRad);

        int alert = p.alertLevel();
        int bgCol   = abgr(255, 5, 13, 15);
        int floorCol = p.precisionMode() ? abgr(255, 11, 34, 30)
                : (alert >= 2 ? abgr(255, 32, 12, 14) : (alert == 1 ? abgr(255, 30, 26, 11) : abgr(255, 10, 30, 22)));
        int wallCol  = p.precisionMode() ? abgr(255, 42, 145, 118)
                : (alert >= 2 ? abgr(255, 150, 48, 56) : (alert == 1 ? abgr(255, 148, 118, 38) : abgr(255, 38, 130, 88)));
        int doorCol  = abgr(255, 225, 165, 55);
        int glassCol = abgr(255, 72, 195, 235);
        int gridLine = abgr(255, 16, 48, 42);

        double sweepAngle = ((nowMs % 2400L) / 2400.0) * Math.PI * 2.0;

        for (int py = 0; py < TEX_SIZE; py++) {
            double dyPx = halfTex - py;
            for (int px = 0; px < TEX_SIZE; px++) {
                double dxPx = px - halfTex;
                double rPx = Math.hypot(dxPx, dyPx);

                double wx = player.getX() + (dxPx * rightX + dyPx * fwdX) * blocksPerPx;
                double wz = player.getZ() + (dxPx * rightZ + dyPx * fwdZ) * blocksPerPx;

                int cell = 0;
                if (gridSize > 0 && grid.length >= gridSize * gridSize) {
                    int gx = Mth.floor(wx) - gCx + halfGrid;
                    int gz = Mth.floor(wz) - gCz + halfGrid;
                    if (gx >= 0 && gx < gridSize && gz >= 0 && gz < gridSize) {
                        cell = grid[gz * gridSize + gx];
                    }
                }

                int col = switch (cell) {
                    case 1 -> floorCol;
                    case 2 -> wallCol;
                    case 3 -> doorCol;
                    case 4 -> glassCol;
                    default -> bgCol;
                };

                if (Math.abs(rPx - 22.0) < 0.65 || Math.abs(rPx - 42.0) < 0.65
                        || (px == TEX_SIZE / 2 && (py & 3) == 0) || (py == TEX_SIZE / 2 && (px & 3) == 0)) {
                    col = blendAbgr(col, gridLine, 0.45f);
                }

                if (rPx < halfTex - 1.0 && rPx > 3.0) {
                    double ang = Math.atan2(dxPx, dyPx);
                    double diff = sweepAngle - ang;
                    while (diff < 0.0) diff += Math.PI * 2.0;
                    while (diff >= Math.PI * 2.0) diff -= Math.PI * 2.0;
                    if (diff < 0.35) {
                        float t = (float) (1.0 - diff / 0.35) * 0.28f;
                        int sweepCol = alert >= 2 ? abgr(255, 255, 70, 80) : abgr(255, 80, 255, 190);
                        col = blendAbgr(col, sweepCol, t);
                    }
                }

                img.setPixelRGBA(px, py, col);
            }
        }

        for (TacticalRadarPayload.Contact c : p.contacts()) {
            if (c.kind() == 1 || c.kind() == 2) continue;
            double dx = c.x() - player.getX();
            double dz = c.z() - player.getZ();
            double rx = dx * rightX + dz * rightZ;
            double rf = dx * fwdX + dz * fwdZ;
            int cx = (int) Math.round(halfTex + rx * pxPerBlock);
            int cy = (int) Math.round(halfTex - rf * pxPerBlock);

            double cYaw = Math.toRadians(c.yawDeg());
            double cFwdX = -Math.sin(cYaw);
            double cFwdZ =  Math.cos(cYaw);
            double sDirX = cFwdX * rightX + cFwdZ * rightZ;
            double sDirY = -(cFwdX * fwdX + cFwdZ * fwdZ);

            boolean isEnemy = (c.kind() == 0);
            boolean isActiveCam = (c.kind() == 4);
            int coneCol = isEnemy ? abgr(255, 255, 55, 65) : (isActiveCam ? abgr(255, 255, 150, 45) : abgr(255, 55, 215, 255));
            int dotCol  = isEnemy ? abgr(255, 255, 45, 55) : (isActiveCam ? abgr(255, 255, 185, 40) : abgr(255, 70, 235, 255));
            int coneLen = isEnemy ? 16 : 12;

            drawVisionCone(img, cx, cy, sDirX, sDirY, coneLen, 0.52, coneCol, isEnemy ? 0.38f : 0.30f);
            drawDot(img, cx, cy, isEnemy ? 2 : 1, dotCol);
            setSafePixel(img, cx, cy, abgr(255, 255, 255, 255));
        }

        int mid = TEX_SIZE / 2;
        int playerCol = abgr(255, 130, 255, 220);
        setSafePixel(img, mid, mid - 3, playerCol);
        for (int ox = -1; ox <= 1; ox++) setSafePixel(img, mid + ox, mid - 2, playerCol);
        for (int ox = -2; ox <= 2; ox++) setSafePixel(img, mid + ox, mid - 1, playerCol);
        for (int ox = -1; ox <= 1; ox++) setSafePixel(img, mid + ox, mid, abgr(255, 255, 255, 255));
        setSafePixel(img, mid, mid + 1, playerCol);

        radarTex.upload();
    }

    private static void drawVisionCone(
            NativeImage img, int cx, int cy,
            double dirX, double dirY,
            int maxLen, double halfAngleRad, int coneCol, float alpha
    ) {
        double cosLim = Math.cos(halfAngleRad);
        int x0 = Math.max(0, cx - maxLen);
        int x1 = Math.min(TEX_SIZE - 1, cx + maxLen);
        int y0 = Math.max(0, cy - maxLen);
        int y1 = Math.min(TEX_SIZE - 1, cy + maxLen);
        double maxSq = maxLen * maxLen;

        for (int y = y0; y <= y1; y++) {
            double dy = y - cy;
            for (int x = x0; x <= x1; x++) {
                double dx = x - cx;
                double dSq = dx * dx + dy * dy;
                if (dSq < 2.0 || dSq > maxSq) continue;
                double d = Math.sqrt(dSq);
                double dot = (dx * dirX + dy * dirY) / d;
                if (dot >= cosLim) {
                    float fade = (float) (1.0 - d / maxLen) * alpha;
                    int prev = img.getPixelRGBA(x, y);
                    img.setPixelRGBA(x, y, blendAbgr(prev, coneCol, fade));
                }
            }
        }
    }

    private static void drawDot(NativeImage img, int cx, int cy, int r, int col) {
        for (int dy = -r; dy <= r; dy++) {
            for (int dx = -r; dx <= r; dx++) {
                if (dx * dx + dy * dy <= r * r + 1) {
                    setSafePixel(img, cx + dx, cy + dy, col);
                }
            }
        }
    }

    private static void setSafePixel(NativeImage img, int x, int y, int col) {
        if (x >= 0 && x < TEX_SIZE && y >= 0 && y < TEX_SIZE) {
            img.setPixelRGBA(x, y, col);
        }
    }

    private static int abgr(int a, int r, int g, int b) {
        return ((a & 0xFF) << 24) | ((b & 0xFF) << 16) | ((g & 0xFF) << 8) | (r & 0xFF);
    }

    private static int blendAbgr(int base, int overlay, float t) {
        int br = base & 0xFF, bg = (base >> 8) & 0xFF, bb = (base >> 16) & 0xFF;
        int or = overlay & 0xFF, og = (overlay >> 8) & 0xFF, ob = (overlay >> 16) & 0xFF;
        int r = Mth.clamp(Math.round(br + (or - br) * t), 0, 255);
        int g = Mth.clamp(Math.round(bg + (og - bg) * t), 0, 255);
        int b = Mth.clamp(Math.round(bb + (ob - bb) * t), 0, 255);
        return abgr(255, r, g, b);
    }
}
