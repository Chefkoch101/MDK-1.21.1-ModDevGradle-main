package com.example.breachable;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.UUID;

/**
 * Dark tactical NeuraLink Intrusion Tablet UI for The Psychologist (DEF).
 * Lists living enemies (no positions!) for a short-cooldown targeted trip, plus a long-cooldown team breach.
 */
public class NeuraLinkTabletScreen extends Screen {
    private static final int PANEL_W = 290;
    private static final int PANEL_H = 224;
    private static final UUID NIL_UUID = new UUID(0L, 0L);

    private final PsychologistTabletPayload data;
    private final long openedAtMs;
    private int left;
    private int top;

    public NeuraLinkTabletScreen(PsychologistTabletPayload data) {
        super(Component.translatable("screen.breachable.neuralink_title"));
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
        int maxRows = Math.min(5, data.targets().size());
        for (int i = 0; i < maxRows; i++) {
            PsychologistTabletPayload.TargetEntry target = data.targets().get(i);
            Button btn = Button.builder(
                    Component.translatable("screen.breachable.neuralink_btn_single", data.singleCooldownSec()),
                    b -> {
                        PacketDistributor.sendToServer(new PsychologistActionPayload(false, target.uuid()));
                        this.onClose();
                    }
            ).bounds(left + PANEL_W - 108, y, 96, 20).build();
            btn.active = ready;
            this.addRenderableWidget(btn);
            y += 24;
        }

        Button teamBtn = Button.builder(
                Component.translatable("screen.breachable.neuralink_btn_team", data.teamCooldownSec()),
                b -> {
                    PacketDistributor.sendToServer(new PsychologistActionPayload(true, NIL_UUID));
                    this.onClose();
                }
        ).bounds(left + 12, top + PANEL_H - 32, PANEL_W - 24, 22).build();
        teamBtn.active = ready && !data.targets().isEmpty();
        this.addRenderableWidget(teamBtn);
    }

    @Override
    public void render(GuiGraphics gg, int mouseX, int mouseY, float partialTick) {
        gg.fill(0, 0, this.width, this.height, 0x88060910);

        // Tactical slate panel + subtle violet-cyan header bar
        gg.fill(left, top, left + PANEL_W, top + PANEL_H, 0xEE0D121D);
        gg.renderOutline(left, top, PANEL_W, PANEL_H, 0xFF3E4E6E);
        gg.fill(left + 1, top + 1, left + PANEL_W - 1, top + 26, 0xFF151D2E);
        gg.fill(left + 1, top + 26, left + PANEL_W - 1, top + 27, 0xFF7B4BFF);

        gg.drawString(this.font, "§d§lNEURALINK §7// " + I18n.get("screen.breachable.neuralink_subtitle"), left + 10, top + 9, 0xFFFFFF, false);

        // Cooldown status bar
        int remSec = remainingSeconds();
        int barX = left + 12;
        int barY = top + 34;
        int barW = PANEL_W - 24;
        gg.fill(barX, barY, barX + barW, barY + 14, 0xFF111827);
        gg.renderOutline(barX, barY, barW, 14, 0xFF2B3852);
        if (remSec <= 0) {
            gg.fill(barX + 1, barY + 1, barX + barW - 1, barY + 13, 0x5518B89A);
            gg.drawCenteredString(this.font, "§a" + I18n.get("screen.breachable.neuralink_ready"), left + PANEL_W / 2, barY + 3, 0xFFFFFF);
        } else {
            gg.fill(barX + 1, barY + 1, barX + barW - 1, barY + 13, 0x55C83252);
            gg.drawCenteredString(this.font, "§c" + I18n.get("screen.breachable.neuralink_cooldown", remSec), left + PANEL_W / 2, barY + 3, 0xFFFFFF);
        }

        // Living enemy target rows
        if (data.targets().isEmpty()) {
            gg.drawCenteredString(this.font, "§7" + I18n.get("screen.breachable.neuralink_no_targets"), left + PANEL_W / 2, top + 104, 0xAAAAAA);
        } else {
            int y = top + 58;
            int maxRows = Math.min(5, data.targets().size());
            for (int i = 0; i < maxRows; i++) {
                PsychologistTabletPayload.TargetEntry t = data.targets().get(i);
                gg.fill(left + 12, y, left + PANEL_W - 114, y + 20, 0xCC131B2A);
                gg.renderOutline(left + 12, y, PANEL_W - 126, 20, 0xFF28344B);
                gg.drawString(this.font, "§f" + t.name(), left + 18, y + 6, 0xFFFFFF, false);
                y += 24;
            }
        }

        super.render(gg, mouseX, mouseY, partialTick);
    }
}
