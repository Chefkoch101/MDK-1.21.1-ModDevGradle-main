package com.example.breachable;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

/** Dark crimson tactical DeathMARK target selection screen for Deimos (ATK). */
public class DeathmarkMenuScreen extends Screen {
    private static final int PANEL_W = 304;
    private static final int PANEL_H = 228;

    private final DeimosMenuPayload data;
    private final long openedAtMs;
    private int left;
    private int top;

    public DeathmarkMenuScreen(DeimosMenuPayload data) {
        super(Component.translatable("screen.breachable.deathmark_title"));
        this.data = data;
        this.openedAtMs = System.currentTimeMillis();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private int remainingSeconds() {
        long elapsedMs = System.currentTimeMillis() - openedAtMs;
        long remMs = Math.max(0L, data.cooldownRemainingTicks() * 50L - elapsedMs);
        return (int) Math.ceil(remMs / 1000.0);
    }

    @Override
    protected void init() {
        super.init();
        this.left = (this.width - PANEL_W) / 2;
        this.top = (this.height - PANEL_H) / 2;
        rebuildButtons();
    }

    private void rebuildButtons() {
        this.clearWidgets();
        boolean ready = remainingSeconds() <= 0;

        this.addRenderableWidget(Button.builder(Component.literal("§c✕"), b -> this.onClose())
                .bounds(left + PANEL_W - 24, top + 6, 18, 16).build());

        int y = top + 58;
        int maxRows = Math.min(6, data.targets().size());
        for (int i = 0; i < maxRows; i++) {
            DeimosMenuPayload.TargetEntry t = data.targets().get(i);
            Component lbl = t.identified()
                    ? Component.translatable("screen.breachable.deathmark_btn_track")
                    : Component.translatable("screen.breachable.deathmark_btn_locked");
            Button btn = Button.builder(lbl, b -> {
                PacketDistributor.sendToServer(new DeimosActionPayload(false, t.uuid()));
                this.onClose();
            }).bounds(left + PANEL_W - 96, y, 84, 20).build();
            btn.active = ready && t.identified();
            this.addRenderableWidget(btn);
            y += 24;
        }
    }

    @Override
    public void render(GuiGraphics gg, int mouseX, int mouseY, float partialTick) {
        gg.fill(0, 0, this.width, this.height, 0x88080508);

        // Tactical dark panel with crimson DeathMARK header
        gg.fill(left, top, left + PANEL_W, top + PANEL_H, 0xEE120A0E);
        gg.renderOutline(left, top, PANEL_W, PANEL_H, 0xFF7A2634);
        gg.fill(left + 1, top + 1, left + PANEL_W - 1, top + 26, 0xFF220D14);
        gg.fill(left + 1, top + 26, left + PANEL_W - 1, top + 27, 0xFFE62E3D);

        gg.drawString(this.font, "§c§lDEATHMARK §7// " + I18n.get("screen.breachable.deathmark_charges", data.chargesRemaining()),
                left + 10, top + 9, 0xFFFFFF, false);

        // Cooldown status bar
        int remSec = remainingSeconds();
        int barX = left + 12;
        int barY = top + 34;
        int barW = PANEL_W - 24;
        gg.fill(barX, barY, barX + barW, barY + 14, 0xFF1A0F14);
        gg.renderOutline(barX, barY, barW, 14, 0xFF54222D);
        if (remSec <= 0) {
            gg.fill(barX + 1, barY + 1, barX + barW - 1, barY + 13, 0x55E62E3D);
            gg.drawCenteredString(this.font, "§f" + I18n.get("screen.breachable.deathmark_ready"), left + PANEL_W / 2, barY + 3, 0xFFFFFF);
        } else {
            gg.fill(barX + 1, barY + 1, barX + barW - 1, barY + 13, 0x44442222);
            gg.drawCenteredString(this.font, "§c" + I18n.get("screen.breachable.deathmark_cooldown", remSec), left + PANEL_W / 2, barY + 3, 0xFFFFFF);
        }

        if (data.targets().isEmpty()) {
            gg.drawCenteredString(this.font, "§7" + I18n.get("screen.breachable.deathmark_no_targets"), left + PANEL_W / 2, top + 104, 0xAAAAAA);
        } else {
            int y = top + 58;
            int maxRows = Math.min(6, data.targets().size());
            for (int i = 0; i < maxRows; i++) {
                DeimosMenuPayload.TargetEntry t = data.targets().get(i);
                gg.fill(left + 12, y, left + PANEL_W - 102, y + 20, t.identified() ? 0xCC1E1016 : 0x99120E12);
                gg.renderOutline(left + 12, y, PANEL_W - 114, 20, t.identified() ? 0xFF662834 : 0xFF33262B);
                String rowTxt = t.identified()
                        ? ("§c✦ §6" + t.kitName() + " §7(" + t.name() + ")")
                        : ("§8? " + I18n.get("screen.breachable.deathmark_unidentified"));
                gg.drawString(this.font, this.font.plainSubstrByWidth(rowTxt, PANEL_W - 126), left + 18, y + 6, 0xFFFFFF, false);
                y += 24;
            }
        }

        gg.drawCenteredString(this.font, "§7" + I18n.get("screen.breachable.deathmark_hint"), left + PANEL_W / 2, top + PANEL_H - 18, 0xAA8890);

        super.render(gg, mouseX, mouseY, partialTick);
    }
}
