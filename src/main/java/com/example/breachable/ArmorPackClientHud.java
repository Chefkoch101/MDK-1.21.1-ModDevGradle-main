package com.example.breachable;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.util.Mth;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;

/**
 * Renders the 1.2s Ceramic Plate Equipping progress bar AND the compact Ballistic Plate Integrity badge
 * while wearing an active ceramic torso plate (Wave 28a).
 */
@EventBusSubscriber(modid = Breachable.MOD_ID, bus = EventBusSubscriber.Bus.GAME, value = Dist.CLIENT)
public final class ArmorPackClientHud {
    private ArmorPackClientHud() {}

    @SubscribeEvent
    public static void onClientLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        ArmorPackClientState.clear();
    }

    @SubscribeEvent
    public static void onRenderGui(RenderGuiEvent.Post event) {
        ArmorPackSyncPayload p = ArmorPackClientState.getLatest();
        if (!p.equipping() && !p.hasPlate()) return;

        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.options.hideGui || mc.player.isSpectator()) return;

        GuiGraphics gg = event.getGuiGraphics();
        int sw = mc.getWindow().getGuiScaledWidth();
        int sh = mc.getWindow().getGuiScaledHeight();
        int cx = sw / 2;
        int cy = sh / 2;

        // 1. 1.2s Plate Equipping Progress Bar below crosshair
        if (p.equipping()) {
            int bw = 138;
            int bx = cx - bw / 2;
            int by = cy + 28;
            float prog = Mth.clamp(p.equipProgress(), 0.0F, 1.0F);
            int pct = Math.round(prog * 100.0F);
            gg.fill(bx - 3, by - 14, bx + bw + 3, by + 11, 0xCC0A131C);
            gg.renderOutline(bx - 3, by - 14, bw + 6, 25, 0xCC33CCEE);
            gg.drawCenteredString(mc.font, I18n.get("hud.breachable.armor_pack.equipping", pct), cx, by - 11, 0x77EEFF);
            gg.fill(bx, by, bx + bw, by + 6, 0xFF162432);
            gg.fill(bx, by, bx + Math.round(bw * prog), by + 6, 0xFF33CCEE);
        }

        // 2. Compact Ballistic Plate Integrity Indicator (bottom-center-left above hotbar)
        if (p.hasPlate() && p.plateHp() > 0.01F) {
            float frac = Mth.clamp(p.plateHp() / Math.max(0.1F, p.plateMaxHp()), 0.0F, 1.0F);
            int pct = Math.max(1, Math.round(frac * 100.0F));
            String badgeText = I18n.get("hud.breachable.armor_pack.plate_badge", pct);
            int bw = Math.max(82, mc.font.width(badgeText) + 8);
            int bx = cx - 91 - bw - 8;
            if (bx < 6) bx = 6;
            int by = sh - 24;

            int barCol = frac > 0.5F ? 0xFF33CCEE : (frac > 0.25F ? 0xFFFFBB33 : 0xFFFF4444);
            gg.fill(bx - 2, by - 2, bx + bw + 2, by + 18, 0xBB0A121B);
            gg.renderOutline(bx - 2, by - 2, bw + 4, 20, frac > 0.25F ? 0xAA33CCEE : 0xCCFF4444);
            gg.drawString(mc.font, badgeText, bx + 3, by + 1, 0xEEFFFF);
            gg.fill(bx + 2, by + 11, bx + bw - 2, by + 15, 0xFF1A2530);
            gg.fill(bx + 2, by + 11, bx + 2 + Math.round((bw - 4) * frac), by + 15, barCol);
        }
    }
}
