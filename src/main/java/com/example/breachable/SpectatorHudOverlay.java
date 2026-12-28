package com.example.breachable;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;

import java.util.List;

/**
 * Clean R6-style bottom Spectator HUD displaying the spectated player's:
 * - Name, Operator Kit, Team Color, HP Bar & Ally Switch Counter
 * - Complete 9-slot Hotbar + Offhand (live item icons, stack counts, active slot highlight)
 * - Held Weapon Name + Live Loaded / Reserve Ammo (TaCZ guns & Breach Sniper)
 */
@EventBusSubscriber(modid = Breachable.MOD_ID, bus = EventBusSubscriber.Bus.GAME, value = Dist.CLIENT)
public final class SpectatorHudOverlay {
    private SpectatorHudOverlay() {}

    @SubscribeEvent
    public static void onClientLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        SpectatorHudClientState.clear();
    }

    @SubscribeEvent
    public static void onRenderGui(RenderGuiEvent.Post event) {
        if (!Wave8Config.SPECTATOR_HUD_ENABLED.get()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.options.hideGui || !mc.player.isSpectator()) return;

        SpectatorHudSyncPayload data = SpectatorHudClientState.getActive();
        if (data == null) return;

        GuiGraphics gg = event.getGuiGraphics();
        Font font = mc.font;
        int sw = gg.guiWidth();
        int sh = gg.guiHeight();

        boolean showHotbar = Wave8Config.SPECTATOR_HUD_SHOW_HOTBAR.get();
        boolean showOffhand = Wave8Config.SPECTATOR_HUD_SHOW_OFFHAND.get();
        boolean showAmmo = Wave8Config.SPECTATOR_HUD_SHOW_WEAPON_AMMO.get();
        boolean showHp = Wave8Config.SPECTATOR_HUD_SHOW_HEALTH.get();

        int hotbarW = showHotbar ? (9 * 20 + (showOffhand ? 26 : 0)) : 0;
        int weaponW = showAmmo ? 124 : 0;
        int innerW = Math.max(210, hotbarW + (showHotbar && showAmmo ? 10 : 0) + weaponW);
        int panelW = innerW + 16;
        int panelH = (showHotbar || showAmmo) ? 54 : 28;
        int x = (sw - panelW) / 2;
        int y = sh - panelH - 12;

        // Background slate & team accent stripe
        int accent = "ATK".equals(data.teamSide()) ? 0xFFFF9922
                : ("DEF".equals(data.teamSide()) ? 0xFF33AAFF : 0xFF33EEAA);

        gg.fill(x, y, x + panelW, y + panelH, 0xDD0B101A);
        gg.renderOutline(x, y, panelW, panelH, 0xFF354563);
        gg.fill(x + 1, y + 1, x + panelW - 1, y + 3, accent);

        // Header Row: Team Tag + Player Name + Kit + Ally Counter + HP Bar
        int headerY = y + 7;
        String teamTag = data.teamSide().isEmpty() ? "" : ("[" + data.teamSide() + "] ");
        String kitTag = data.kitName().isEmpty() ? "" : (" §7(" + data.kitName() + ")");
        String leftTitle = "§f§l" + data.targetName() + kitTag;
        if (!teamTag.isEmpty()) {
            int tagCol = accent;
            gg.drawString(font, teamTag, x + 8, headerY, tagCol, false);
            gg.drawString(font, leftTitle, x + 8 + font.width(teamTag), headerY, 0xFFFFFF, false);
        } else {
            gg.drawString(font, leftTitle, x + 8, headerY, 0xFFFFFF, false);
        }

        // Right header: HP bar + optional [idx/total] switch hint
        int rightEdge = x + panelW - 8;
        if (showHp) {
            float frac = Mth.clamp(data.hp() / Math.max(1.0f, data.maxHp()), 0.0f, 1.0f);
            int barW = 68;
            int barX = rightEdge - barW;
            int hpCol = frac > 0.55f ? 0xFF2ED573 : (frac > 0.25f ? 0xFFFFBB22 : 0xFFFF4444);
            gg.fill(barX, headerY + 1, barX + barW, headerY + 9, 0xFF1A2233);
            gg.fill(barX, headerY + 1, barX + Math.round(barW * frac), headerY + 9, hpCol);
            gg.renderOutline(barX, headerY + 1, barW, 8, 0xFF2D3C58);
            String hpTxt = Math.round(data.hp()) + " HP";
            gg.drawString(font, hpTxt, barX - font.width(hpTxt) - 5, headerY, 0xFFE5ECF6, false);
            rightEdge = barX - font.width(hpTxt) - 10;
        }
        if (data.allyTotal() > 1) {
            String swHint = "§8[" + data.allyIndex() + "/" + data.allyTotal() + " " + I18n.get("hud.breachable.spectator_switch_short") + "]";
            int swW = font.width(swHint);
            if (rightEdge - swW > x + 115) {
                gg.drawString(font, swHint, rightEdge - swW, headerY, 0xAAAAAA, false);
            }
        }

        if (!showHotbar && !showAmmo) return;

        // Divider
        gg.fill(x + 8, y + 20, x + panelW - 8, y + 21, 0xFF233048);

        int contentY = y + 26;
        int curX = x + 8;

        // Offhand + 9-Slot Hotbar
        if (showHotbar) {
            if (showOffhand) {
                drawSlot(gg, font, curX, contentY, data.offhand(), false, true);
                curX += 24;
            }
            List<ItemStack> hb = data.hotbar();
            for (int i = 0; i < 9; i++) {
                ItemStack st = i < hb.size() ? hb.get(i) : ItemStack.EMPTY;
                drawSlot(gg, font, curX + i * 20, contentY, st, i == data.selectedSlot(), false);
            }
            curX += 9 * 20 + 10;
        }

        // Weapon & Ammo Panel
        if (showAmmo) {
            int wx = curX;
            int ww = (x + panelW - 8) - wx;
            gg.fill(wx, contentY - 1, wx + ww, contentY + 21, 0xBB111827);
            gg.renderOutline(wx, contentY - 1, ww, 22, 0xFF2A3A56);

            String wName = data.weaponName().isEmpty() ? I18n.get("hud.breachable.spectator_unarmed") : data.weaponName();
            if (font.width(wName) > ww - 8) {
                wName = font.plainSubstrByWidth(wName, ww - 14) + "..";
            }
            gg.drawString(font, "§7" + wName, wx + 4, contentY + 1, 0xCCCCCC, false);

            if (data.hasGun()) {
                String magCol = data.loadedAmmo() > 0 ? "§f§l" : "§c§l";
                String resStr = data.reserveAmmo() >= 999 ? "INF" : String.valueOf(data.reserveAmmo());
                String ammoLine = magCol + data.loadedAmmo() + " §8/ §e" + resStr;
                gg.drawString(font, ammoLine, wx + 4, contentY + 11, 0xFFFFFF, false);
                if (data.maxMag() > 0) {
                    String cap = "§8(" + data.maxMag() + ")";
                    gg.drawString(font, cap, wx + ww - font.width(cap) - 4, contentY + 11, 0x888888, false);
                }
            } else {
                gg.drawString(font, "§8---", wx + 4, contentY + 11, 0x777777, false);
            }
        }
    }

    private static void drawSlot(GuiGraphics gg, Font font, int x, int y, ItemStack stack, boolean selected, boolean isOffhand) {
        int bg = selected ? 0xCC1E2F4A : 0xAA111826;
        int border = selected ? 0xFFFFCC33 : (isOffhand ? 0xFF4A6B8A : 0xFF2A3750);
        gg.fill(x, y, x + 18, y + 18, bg);
        gg.renderOutline(x, y, 18, 18, border);
        if (!stack.isEmpty()) {
            gg.renderFakeItem(stack, x + 1, y + 1);
            gg.renderItemDecorations(font, stack, x + 1, y + 1);
        } else if (isOffhand) {
            gg.drawCenteredString(font, "§8O", x + 9, y + 5, 0x555555);
        }
    }
}
