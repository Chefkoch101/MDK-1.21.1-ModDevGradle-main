package com.example.breachable;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;

import java.util.List;

/**
 * Renders the top-center R6-style operator roster right below the match BossBar.
 * Unidentified enemies appear as '?' until scanned by a drone, sticky cam, Skopos shell, or Tactical Scanner.
 */
@EventBusSubscriber(modid = Breachable.MOD_ID, bus = EventBusSubscriber.Bus.GAME, value = Dist.CLIENT)
public final class MatchRosterClientHud {
    private MatchRosterClientHud() {}

    @SubscribeEvent
    public static void onClientLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        MatchRosterClientState.clear();
    }

    @SubscribeEvent
    public static void onRenderGui(RenderGuiEvent.Post event) {
        MatchRosterPayload p = MatchRosterClientState.getLatest();
        if (p == null || !p.active()) return;

        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.options.hideGui || mc.screen != null) return;
        if (p.atkSlots().isEmpty() && p.defSlots().isEmpty()) return;

        GuiGraphics gg = event.getGuiGraphics();
        int w = gg.guiWidth();
        int cx = w / 2;

        // Sit right beneath the single match BossBar (shift slightly down if Tactical Scanner battery bar is open)
        int topY = TacticalScannerClientState.isFresh() ? 38 : 22;

        int maxSide = Math.max(1, Math.max(p.atkSlots().size(), p.defSlots().size()));
        int cardH = 16;
        int centerW = 44;
        int centerMargin = 4;
        int edgeMargin = 4;
        int sideAvail = Math.max(40, (w / 2) - (centerW / 2) - centerMargin - edgeMargin);
        int gap = (maxSide >= 5 && sideAvail < 252) ? 2 : 3;
        int idealCardW = maxSide <= 5 ? 48 : 38;
        int fittedCardW = (sideAvail - (maxSide - 1) * gap) / maxSide;
        int cardW = Math.max(20, Math.min(idealCardW, fittedCardW));

        // Center score pill (ATK X : Y DEF)
        int centerLeft = cx - centerW / 2;
        gg.fill(centerLeft - 1, topY - 1, centerLeft + centerW + 1, topY + cardH + 1, 0xCC33CCEE);
        gg.fill(centerLeft, topY, centerLeft + centerW, topY + cardH, 0xD80B121B);
        String scoreTxt = "§6" + p.atkScore() + " §7: §b" + p.defScore();
        gg.drawCenteredString(mc.font, scoreTxt, cx, topY + 4, 0xFFFFFF);

        // ATK slots extending to the left of center
        List<MatchRosterPayload.Slot> atk = p.atkSlots();
        for (int i = 0; i < atk.size(); i++) {
            MatchRosterPayload.Slot slot = atk.get(i);
            int x = centerLeft - 4 - (i + 1) * cardW - i * gap;
            if (x < 4) break;
            drawRosterCard(gg, mc, x, topY, cardW, cardH, slot, true, MatchRosterClientState.isFlashing("ATK:", slot.playerName()));
        }

        // DEF slots extending to the right of center
        List<MatchRosterPayload.Slot> def = p.defSlots();
        for (int i = 0; i < def.size(); i++) {
            MatchRosterPayload.Slot slot = def.get(i);
            int x = centerLeft + centerW + 4 + i * (cardW + gap);
            if (x + cardW > w - 4) break;
            drawRosterCard(gg, mc, x, topY, cardW, cardH, slot, false, MatchRosterClientState.isFlashing("DEF:", slot.playerName()));
        }
    }

    private static void drawRosterCard(
            GuiGraphics gg,
            Minecraft mc,
            int x,
            int y,
            int w,
            int h,
            MatchRosterPayload.Slot slot,
            boolean isAtk,
            boolean flash
    ) {
        int teamAccent = isAtk ? 0xFFFFAA11 : 0xFF33CCFF;
        boolean blink = flash && ((System.currentTimeMillis() / 160L) % 2L == 0L);

        int bgCol;
        int borderCol;
        if (!slot.alive()) {
            bgCol = 0xAA0C0F14;
            borderCol = 0x77555A64;
        } else if (blink) {
            bgCol = isAtk ? 0xDD6A450A : 0xDD0B4B66;
            borderCol = 0xFFFFFFFF;
        } else if (slot.isSelf()) {
            bgCol = 0xD4142230;
            borderCol = 0xEEFFFFFF;
        } else {
            bgCol = 0xC80D141D;
            borderCol = (teamAccent & 0x00FFFFFF) | 0xAA000000;
        }

        gg.fill(x - 1, y - 1, x + w + 1, y + h + 1, borderCol);
        gg.fill(x, y, x + w, y + h, bgCol);
        int barCol = slot.alive() ? teamAccent : 0xFF553333;
        gg.fill(x, y, x + w, y + 2, barCol);

        if (!slot.revealed()) {
            String q = slot.alive() ? "?" : "✕";
            int qCol = slot.alive() ? teamAccent : 0xAA6666;
            gg.drawCenteredString(mc.font, q, x + w / 2, y + 5, qCol);
            return;
        }

        String rawLabel = !slot.kitName().isEmpty() ? slot.kitName() : "?";
        String prefix = !slot.alive() ? "§c✕§8" : (blink ? "§f" : (slot.isSelf() ? "§e" : "§f"));
        int maxTextW = w - (slot.alive() ? 4 : 11);
        String trimmed = mc.font.plainSubstrByWidth(rawLabel, Math.max(10, maxTextW));
        gg.drawCenteredString(mc.font, prefix + trimmed, x + w / 2, y + 5, slot.alive() ? 0xFFFFFF : 0x888888);
    }
}
