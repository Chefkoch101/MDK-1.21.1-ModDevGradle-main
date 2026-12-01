package com.example.breachable;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.resources.language.I18n;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;

import java.util.List;

/** Renders the end-of-round / end-of-match summary overlay (MVP, K/D/A, objectives, damage, score). */
@EventBusSubscriber(modid = Breachable.MOD_ID, bus = EventBusSubscriber.Bus.GAME, value = Dist.CLIENT)
public final class MatchSummaryClientHud {
    private static final int PANEL_W = 316;

    private MatchSummaryClientHud() {}

    @SubscribeEvent
    public static void onClientLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        MatchSummaryClientState.clear();
    }

    @SubscribeEvent
    public static void onRenderGui(RenderGuiEvent.Post event) {
        MatchSummaryPayload p = MatchSummaryClientState.getActive();
        if (p == null) return;

        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.options.hideGui || mc.screen != null) return;

        GuiGraphics gg = event.getGuiGraphics();
        int w = gg.guiWidth();
        int h = gg.guiHeight();

        List<MatchSummaryPayload.PlayerRow> rows = p.rows();
        int visibleRows = Math.min(rows.size(), 10);
        boolean hasMvp = !p.mvpName().isEmpty() && p.mvpScore() > 0;

        int headerH = 20;
        int mvpH = hasMvp ? 18 : 0;
        int colHeaderH = 13;
        int rowsH = Math.max(14, visibleRows * 12 + 4);
        int panelH = headerH + mvpH + colHeaderH + rowsH + 4;

        int left = (w - PANEL_W) / 2;
        // Position below the vanilla title banner without clipping off the bottom
        int top = Math.max(38, Math.min(h - panelH - 18, (h / 2) + 20));

        int borderCol = p.isMatchEnd() ? 0xDDFFCC33 : 0xCC33CCEE;

        // Outer frame and dark backdrop
        gg.fill(left - 1, top - 1, left + PANEL_W + 1, top + panelH + 1, borderCol);
        gg.fill(left, top, left + PANEL_W, top + panelH, 0xDC0D131C);

        // Header bar
        gg.fill(left, top, left + PANEL_W, top + headerH, 0xFF16202E);
        gg.fill(left, top + headerH, left + PANEL_W, top + headerH + 1, 0x8833CCEE);

        String titleText = p.isMatchEnd()
                ? I18n.get("hud.breachable.summary.match_title")
                : I18n.get("hud.breachable.summary.round_title", p.roundNumber());
        gg.drawString(mc.font, titleText, left + 8, top + 6, p.isMatchEnd() ? 0xFFDD55 : 0x55EEFF);

        String scoreText = "§6ATK " + p.atkScore() + " §7: §b" + p.defScore() + " DEF";
        int scoreW = mc.font.width(scoreText);
        gg.drawString(mc.font, scoreText, left + PANEL_W - scoreW - 8, top + 6, 0xFFFFFF);

        int curY = top + headerH + 1;

        // MVP banner
        if (hasMvp) {
            gg.fill(left, curY, left + PANEL_W, curY + mvpH, 0x38FFBB22);
            gg.fill(left, curY + mvpH - 1, left + PANEL_W, curY + mvpH, 0x66FFCC44);

            String teamColor = p.mvpTeam().equals("ATK") ? "§6" : (p.mvpTeam().equals("DEF") ? "§b" : "§f");
            String mvpPrefix = p.isMatchEnd()
                    ? I18n.get("hud.breachable.summary.match_mvp")
                    : I18n.get("hud.breachable.summary.round_mvp");

            StringBuilder stats = new StringBuilder();
            stats.append(p.mvpKills()).append("K");
            if (p.mvpAssists() > 0) stats.append(" ").append(p.mvpAssists()).append("A");
            if (p.mvpPlants() > 0) stats.append(" ").append(p.mvpPlants()).append("P");
            if (p.mvpDefuses() > 0) stats.append(" ").append(p.mvpDefuses()).append("D");

            String mvpLine = "§e★ " + mvpPrefix + ": " + teamColor + p.mvpName()
                    + " §7(" + stats + " | §e" + p.mvpScore() + " " + I18n.get("hud.breachable.summary.pts_short") + "§7)";
            gg.drawCenteredString(mc.font, mvpLine, left + PANEL_W / 2, curY + 5, 0xFFEE88);
            curY += mvpH;
        }

        // Table column headers
        int colName = left + 10;
        int colKda = left + 148;
        int colObj = left + 206;
        int colDmg = left + 244;
        int colPts = left + 280;

        gg.fill(left, curY, left + PANEL_W, curY + colHeaderH, 0xAA101824);
        gg.drawString(mc.font, I18n.get("hud.breachable.summary.col_player"), colName, curY + 3, 0x99AABB);
        gg.drawString(mc.font, "K/D/A", colKda, curY + 3, 0x99AABB);
        gg.drawString(mc.font, I18n.get("hud.breachable.summary.col_obj"), colObj, curY + 3, 0x99AABB);
        gg.drawString(mc.font, I18n.get("hud.breachable.summary.col_dmg"), colDmg, curY + 3, 0x99AABB);
        gg.drawString(mc.font, I18n.get("hud.breachable.summary.col_pts"), colPts, curY + 3, 0xFFDD66);
        curY += colHeaderH + 2;

        // Player rows
        String myName = mc.player.getGameProfile().getName();
        if (visibleRows == 0) {
            gg.drawCenteredString(mc.font, I18n.get("gui.breachable.empty"), left + PANEL_W / 2, curY + 2, 0x888888);
            return;
        }

        for (int i = 0; i < visibleRows; i++) {
            MatchSummaryPayload.PlayerRow r = rows.get(i);
            boolean isMvpRow = hasMvp && r.name().equals(p.mvpName());
            boolean isMe = r.name().equals(myName);

            int rowBg = isMvpRow ? 0x30FFCC33 : (isMe ? 0x2633CCEE : (i % 2 == 0 ? 0x241B2636 : 0x100E151F));
            gg.fill(left + 2, curY - 1, left + PANEL_W - 2, curY + 10, rowBg);

            // Left team color accent bar
            int teamBarCol = r.team().equals("ATK") ? 0xFFFFAA00 : (r.team().equals("DEF") ? 0xFF33CCFF : 0xFF888888);
            gg.fill(left + 3, curY - 1, left + 5, curY + 10, teamBarCol);

            String displayName = r.name().length() > 16 ? r.name().substring(0, 16) : r.name();
            String prefix = isMvpRow ? "§e★ " : "";
            String suffix = (!p.isMatchEnd() && !r.alive()) ? " §8[✕]" : "";
            int nameColor = isMe ? 0xFFFFFFFF : (r.alive() || p.isMatchEnd() ? 0xFFE2E8F0 : 0xFF99A3B0);
            gg.drawString(mc.font, prefix + displayName + suffix, colName, curY + 1, nameColor);

            String kdaStr = r.kills() + "/" + r.deaths() + "/" + r.assists();
            gg.drawString(mc.font, kdaStr, colKda, curY + 1, 0xFFDDDDDD);

            String objStr;
            if (r.plants() > 0 && r.defuses() > 0) objStr = r.plants() + "P " + r.defuses() + "D";
            else if (r.plants() > 0) objStr = r.plants() + "P";
            else if (r.defuses() > 0) objStr = r.defuses() + "D";
            else objStr = "-";
            gg.drawString(mc.font, objStr, colObj, curY + 1, (r.plants() > 0 || r.defuses() > 0) ? 0xFF66EECC : 0xFF778899);

            gg.drawString(mc.font, String.valueOf(r.damage()), colDmg, curY + 1, 0xFFCCCCCC);
            gg.drawString(mc.font, String.valueOf(r.score()), colPts, curY + 1, isMvpRow ? 0xFFFFDD55 : 0xFFEEDD88);

            curY += 12;
        }
    }
}
