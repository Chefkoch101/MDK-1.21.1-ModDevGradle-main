package com.example.breachable;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.List;

/** Dark tactical Team Leader Squad Configurator (minion count + existing kit picker per minion). */
public class SquadConfigScreen extends Screen {
    private static final int PANEL_W = 310;
    private static final int PANEL_H = 228;

    private final SquadConfigPayload data;
    private int squadCount;
    private final List<String> slotKits;
    private int left;
    private int top;

    public SquadConfigScreen(SquadConfigPayload data) {
        super(Component.literal("Team Leader Squad Config"));
        this.data = data;
        this.squadCount = Math.max(1, Math.min(data.maxCount(), data.squadCount()));
        this.slotKits = new ArrayList<>();
        for (int i = 0; i < data.maxCount(); i++) {
            this.slotKits.add(i < data.slotKits().size() ? data.slotKits().get(i) : "");
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    protected void init() {
        super.init();
        this.left = (this.width - PANEL_W) / 2;
        this.top = (this.height - PANEL_H) / 2;
        rebuildWidgetsLocal();
    }

    private void rebuildWidgetsLocal() {
        this.clearWidgets();

        this.addRenderableWidget(Button.builder(Component.literal("§c✕"), b -> this.onClose())
                .bounds(left + PANEL_W - 24, top + 5, 18, 16).build());

        int rowCountY = top + 34;
        Button minusBtn = Button.builder(Component.literal("§c−"), b -> {
            if (squadCount > 1) {
                squadCount--;
                rebuildWidgetsLocal();
            }
        }).bounds(left + 148, rowCountY, 22, 18).build();
        minusBtn.active = squadCount > 1;
        this.addRenderableWidget(minusBtn);

        Button plusBtn = Button.builder(Component.literal("§a+"), b -> {
            if (squadCount < data.maxCount()) {
                squadCount++;
                rebuildWidgetsLocal();
            }
        }).bounds(left + 206, rowCountY, 22, 18).build();
        plusBtn.active = squadCount < data.maxCount();
        this.addRenderableWidget(plusBtn);

        this.addRenderableWidget(Button.builder(Component.translatable("gui.breachable.squad.sync_all"), b -> {
            String first = slotKits.isEmpty() ? "" : slotKits.get(0);
            for (int i = 0; i < slotKits.size(); i++) slotKits.set(i, first);
            rebuildWidgetsLocal();
        }).bounds(left + 234, rowCountY, 66, 18).build());

        int listStartY = top + 68;
        int visibleSlots = Math.min(squadCount, 5);
        for (int i = 0; i < visibleSlots; i++) {
            final int slotIdx = i;
            String curKit = slotKits.get(i);
            String label = formatSlotKitLabel(curKit);
            this.addRenderableWidget(Button.builder(Component.literal(label), b -> {
                cycleSlotKit(slotIdx);
                rebuildWidgetsLocal();
            }).bounds(left + 84, listStartY + i * 23, PANEL_W - 96, 19).build());
        }

        int btnY = top + PANEL_H - 28;
        this.addRenderableWidget(Button.builder(Component.translatable("gui.breachable.squad.save"), b -> {
            PacketDistributor.sendToServer(new SquadConfigActionPayload("SAVE", squadCount, new ArrayList<>(slotKits)));
            this.onClose();
        }).bounds(left + 10, btnY, 92, 20).build());

        String deployKey = data.aliveCount() > 0 ? "gui.breachable.squad.regroup" : "gui.breachable.squad.deploy";
        this.addRenderableWidget(Button.builder(Component.translatable(deployKey), b -> {
            String act = data.aliveCount() > 0 ? "REGROUP" : "DEPLOY";
            PacketDistributor.sendToServer(new SquadConfigActionPayload(act, squadCount, new ArrayList<>(slotKits)));
            this.onClose();
        }).bounds(left + 108, btnY, 102, 20).build());

        Button dismissBtn = Button.builder(Component.translatable("gui.breachable.squad.dismiss"), b -> {
            PacketDistributor.sendToServer(new SquadConfigActionPayload("DISMISS", squadCount, new ArrayList<>(slotKits)));
            this.onClose();
        }).bounds(left + 216, btnY, 84, 20).build();
        dismissBtn.active = data.aliveCount() > 0;
        this.addRenderableWidget(dismissBtn);
    }

    private void cycleSlotKit(int slotIdx) {
        List<String> kits = data.availableKitNames();
        if (kits.isEmpty()) {
            slotKits.set(slotIdx, "");
            return;
        }
        String cur = slotKits.get(slotIdx);
        if (cur.isEmpty()) {
            slotKits.set(slotIdx, kits.get(0));
            return;
        }
        int idx = kits.indexOf(cur);
        if (idx < 0 || idx + 1 >= kits.size()) {
            slotKits.set(slotIdx, "");
        } else {
            slotKits.set(slotIdx, kits.get(idx + 1));
        }
    }

    private String formatSlotKitLabel(String kitName) {
        if (kitName == null || kitName.isEmpty()) {
            return I18n.get("gui.breachable.squad.kit_auto");
        }
        int idx = data.availableKitNames().indexOf(kitName);
        String team = (idx >= 0 && idx < data.availableKitTeams().size()) ? data.availableKitTeams().get(idx) : "ANY";
        String color = team.equals("ATK") ? "§6" : (team.equals("DEF") ? "§b" : "§a");
        return color + kitName + " §7[" + team + "]";
    }

    @Override
    public void renderBackground(GuiGraphics gg, int mouseX, int mouseY, float partialTick) {
        gg.fill(0, 0, this.width, this.height, 0xA8070B10);
        gg.fill(left - 1, top - 1, left + PANEL_W + 1, top + PANEL_H + 1, 0xCCFFAA22);
        gg.fill(left, top, left + PANEL_W, top + PANEL_H, 0xEE111720);
        gg.fill(left, top, left + PANEL_W, top + 25, 0xFF1A222E);
        gg.fill(left, top + 25, left + PANEL_W, top + 26, 0x88FFAA22);
    }

    @Override
    public void render(GuiGraphics gg, int mouseX, int mouseY, float partialTick) {
        super.render(gg, mouseX, mouseY, partialTick);

        String title = I18n.get("gui.breachable.squad.title", data.aliveCount(), data.currentOrder());
        gg.drawString(this.font, title, left + 10, top + 9, 0xFFFFFF);

        gg.drawString(this.font, I18n.get("gui.breachable.squad.count_label"), left + 12, top + 39, 0xCCCCCC);
        gg.drawCenteredString(this.font, "§e" + squadCount + " §7/ " + data.maxCount(), left + 188, top + 39, 0xFFFFFF);

        gg.drawString(this.font, I18n.get("gui.breachable.squad.kits_header"), left + 12, top + 57, 0x99BBCC);

        int listStartY = top + 68;
        int visibleSlots = Math.min(squadCount, 5);
        for (int i = 0; i < visibleSlots; i++) {
            gg.drawString(this.font, I18n.get("gui.breachable.squad.bot_slot", (i + 1)), left + 14, listStartY + i * 23 + 5, 0xDDDDDD);
        }

        gg.drawString(this.font, I18n.get("gui.breachable.squad.hint"), left + 12, top + PANEL_H - 41, 0x88AABB);
    }
}
