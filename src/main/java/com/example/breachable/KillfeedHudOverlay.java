package com.example.breachable;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.util.Mth;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** Top-right live tactical killfeed HUD for active match rounds. */
@EventBusSubscriber(modid = Breachable.MOD_ID, bus = EventBusSubscriber.Bus.GAME, value = Dist.CLIENT)
public final class KillfeedHudOverlay {
    private static final long DISPLAY_MS = 5500L;
    private static final long FADE_MS = 800L;
    private static final int MAX_ENTRIES = 6;

    private record Entry(
            String killerName,
            String killerTeam,
            String victimName,
            String victimTeam,
            String weaponLabel,
            boolean headshot,
            boolean wallbang,
            long createdMs
    ) {}

    private static final List<Entry> ENTRIES = new CopyOnWriteArrayList<>();

    private KillfeedHudOverlay() {}

    public static void handlePayload(KillfeedPayload payload) {
        if (payload.clear()) {
            ENTRIES.clear();
            return;
        }
        ENTRIES.add(0, new Entry(
                payload.killerName(),
                payload.killerTeam(),
                payload.victimName(),
                payload.victimTeam(),
                payload.weaponLabel(),
                payload.headshot(),
                payload.wallbang(),
                System.currentTimeMillis()
        ));
        while (ENTRIES.size() > MAX_ENTRIES) {
            ENTRIES.remove(ENTRIES.size() - 1);
        }
    }

    public static void clear() {
        ENTRIES.clear();
    }

    @SubscribeEvent
    public static void onClientLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        ENTRIES.clear();
    }

    @SubscribeEvent
    public static void onRenderGuiPost(RenderGuiEvent.Post event) {
        if (!Wave8Config.KILLFEED_ENABLED.get()) return;
        if (ENTRIES.isEmpty()) return;

        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.options.hideGui) return;

        long now = System.currentTimeMillis();
        ENTRIES.removeIf(e -> (now - e.createdMs()) >= DISPLAY_MS);
        if (ENTRIES.isEmpty()) return;

        GuiGraphics gg = event.getGuiGraphics();
        Font font = mc.font;
        int screenW = mc.getWindow().getGuiScaledWidth();
        int rightEdge = screenW - 8;

        // Sit cleanly below the top R6 roster HUD (never overlaps roster cards or GD656Killicon top banner)
        boolean rosterVisible = MatchRosterClientState.getLatest() != null && MatchRosterClientState.getLatest().active();
        int baseY = rosterVisible ? (TacticalScannerClientState.isFresh() ? 58 : 42) : 12;
        int y = baseY + Wave8Config.KILLFEED_Y_OFFSET.get();

        for (Entry e : ENTRIES) {
            long age = now - e.createdMs();
            float alpha = 1.0F;
            if (age > DISPLAY_MS - FADE_MS) {
                alpha = Mth.clamp((DISPLAY_MS - age) / (float) FADE_MS, 0.0F, 1.0F);
            }
            int aByte = Math.max(8, Math.round(alpha * 255.0F));
            int bgAlpha = Math.max(6, Math.round(alpha * 195.0F));

            String killerStr = e.killerName().isEmpty() ? "" : e.killerName();
            String victimStr = e.victimName();

            StringBuilder mid = new StringBuilder();
            String cause = e.weaponLabel().isEmpty() ? "✕" : e.weaponLabel();
            mid.append("[").append(cause).append("]");
            if (e.wallbang()) mid.append(" [WB]");
            if (e.headshot()) mid.append(" [HS]");
            String midStr = mid.toString();

            int killerW = killerStr.isEmpty() ? 0 : font.width(killerStr) + 6;
            int midW = font.width(midStr) + 6;
            int victimW = font.width(victimStr);
            int totalW = killerW + midW + victimW + 14;

            int x0 = rightEdge - totalW;
            int x1 = rightEdge;
            int rowH = 14;

            int accentRgb = teamColorRgb(e.killerName().isEmpty() ? e.victimTeam() : e.killerTeam());
            gg.fill(x0, y, x1, y + rowH, (bgAlpha << 24) | 0x0B1018);
            gg.fill(x1 - 2, y, x1, y + rowH, (aByte << 24) | accentRgb);
            gg.fill(x0, y + rowH - 1, x1, y + rowH, ((aByte / 3) << 24) | accentRgb);

            int cx = x0 + 6;
            int ty = y + 3;
            if (!killerStr.isEmpty()) {
                gg.drawString(font, killerStr, cx, ty, (aByte << 24) | teamColorRgb(e.killerTeam()), true);
                cx += killerW;
            }
            int midRgb = e.headshot() ? 0xFF5555 : (e.wallbang() ? 0xFFBB44 : 0xB8C7D9);
            gg.drawString(font, midStr, cx, ty, (aByte << 24) | midRgb, true);
            cx += midW;
            gg.drawString(font, victimStr, cx, ty, (aByte << 24) | teamColorRgb(e.victimTeam()), true);

            y += rowH + 3;
        }
    }

    private static int teamColorRgb(String team) {
        if ("ATK".equals(team)) return 0xFFAA22;
        if ("DEF".equals(team)) return 0x33CCFF;
        return 0xCCCCCC;
    }
}
