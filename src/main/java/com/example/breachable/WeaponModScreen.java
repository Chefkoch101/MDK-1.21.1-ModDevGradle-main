package com.example.breachable;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.List;

/**
 * Dark tactical R6-style Weapon Selection, Dynamic TaCZ Attachment Modding & Secondary Gadget Choice (G1/G2) Screen.
 */
public class WeaponModScreen extends Screen {
    private static final int PANEL_W = 412;
    private static final int PANEL_H = 258;

    private int left;
    private int top;
    private int activeCategory = 0; // 0 = Primary, 1 = Secondary, 2 = Secondary Gadget (G1/G2)
    private String selectedSlotType = "SCOPE";
    private int attachScroll = 0;
    private long lastBuiltRevision = -1L;

    public WeaponModScreen() {
        super(Component.literal("Weapon Loadout"));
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
        WeaponModSyncPayload st = WeaponModClientState.getLatest();
        if (st != null) {
            if (st.primaryWeapons().isEmpty()) {
                if (!st.secondaryWeapons().isEmpty()) this.activeCategory = 1;
                else if (!st.secondaryGadgets().isEmpty()) this.activeCategory = 2;
            }
        }
        rebuildModWidgets();
    }

    private void send(String action, String kitName, String a1, String a2) {
        PacketDistributor.sendToServer(new WeaponModActionPayload(action, kitName, a1, a2));
    }

    private WeaponModSyncPayload.WeaponEntry getActiveWeapon(WeaponModSyncPayload st) {
        if (activeCategory == 2) return null;
        List<WeaponModSyncPayload.WeaponEntry> list = (activeCategory == 1) ? st.secondaryWeapons() : st.primaryWeapons();
        if (list.isEmpty()) return null;
        int idx = (activeCategory == 1) ? st.selectedSecondaryIndex() : st.selectedPrimaryIndex();
        idx = Math.max(0, Math.min(idx, list.size() - 1));
        return list.get(idx);
    }

    private WeaponModSyncPayload.SlotGroup getActiveSlotGroup(WeaponModSyncPayload.WeaponEntry weapon) {
        if (weapon == null || weapon.slots().isEmpty()) return null;
        for (WeaponModSyncPayload.SlotGroup sg : weapon.slots()) {
            if (sg.slotType().equals(selectedSlotType) && sg.supported()) return sg;
        }
        for (WeaponModSyncPayload.SlotGroup sg : weapon.slots()) {
            if (sg.supported()) {
                selectedSlotType = sg.slotType();
                return sg;
            }
        }
        return weapon.slots().get(0);
    }

    private void rebuildModWidgets() {
        this.clearWidgets();
        this.lastBuiltRevision = WeaponModClientState.getRevision();
        WeaponModSyncPayload st = WeaponModClientState.getLatest();

        // Top-right close button
        this.addRenderableWidget(Button.builder(Component.literal("§c✕"), b -> this.onClose())
                .bounds(left + PANEL_W - 24, top + 5, 18, 18).build());

        if (st == null) return;

        // Category tabs: Primary | Secondary | (Sec. Gadget if configured)
        int catY = top + 28;
        boolean hasPrim = !st.primaryWeapons().isEmpty();
        boolean hasSec = !st.secondaryWeapons().isEmpty();
        boolean hasGad = !st.secondaryGadgets().isEmpty();
        int tabW = hasGad ? 126 : 130;

        Button primTab = Button.builder(
                Component.literal((activeCategory == 0 ? "§6▶ " : "§7") + I18n.get("gui.breachable.wmod.primary") + " (" + st.primaryWeapons().size() + ")"),
                b -> { activeCategory = 0; attachScroll = 0; rebuildModWidgets(); }
        ).bounds(left + 10, catY, tabW, 19).build();
        primTab.active = hasPrim;
        this.addRenderableWidget(primTab);

        Button secTab = Button.builder(
                Component.literal((activeCategory == 1 ? "§b▶ " : "§7") + I18n.get("gui.breachable.wmod.secondary") + " (" + st.secondaryWeapons().size() + ")"),
                b -> { activeCategory = 1; attachScroll = 0; rebuildModWidgets(); }
        ).bounds(left + 10 + tabW + 4, catY, tabW, 19).build();
        secTab.active = hasSec;
        this.addRenderableWidget(secTab);

        if (hasGad) {
            Button gadTab = Button.builder(
                    Component.literal((activeCategory == 2 ? "§a▶ " : "§7") + I18n.get("gui.breachable.wmod.gadget_tab") + " (" + st.secondaryGadgets().size() + ")"),
                    b -> { activeCategory = 2; attachScroll = 0; rebuildModWidgets(); }
            ).bounds(left + 10 + (tabW + 4) * 2, catY, tabW, 19).build();
            this.addRenderableWidget(gadTab);
        }

        if (activeCategory == 2 && hasGad) {
            // Secondary Gadget Choice (G1 / G2) cards
            List<WeaponModSyncPayload.GadgetOption> gads = st.secondaryGadgets();
            int cardW = Math.min(180, (PANEL_W - 28 - Math.max(0, gads.size() - 1) * 8) / gads.size());
            int totalW = gads.size() * cardW + Math.max(0, gads.size() - 1) * 8;
            int sx = left + (PANEL_W - totalW) / 2;
            int gy = top + 96;
            for (int i = 0; i < gads.size(); i++) {
                final int idx = i;
                WeaponModSyncPayload.GadgetOption opt = gads.get(i);
                boolean sel = idx == st.selectedGadgetIndex();
                String shortName = this.font.plainSubstrByWidth(opt.displayName(), cardW - 34);
                this.addRenderableWidget(Button.builder(
                        Component.literal("    " + (sel ? "§a✔ " : "§f") + shortName),
                        b -> send("SELECT_GADGET", st.kitName(), String.valueOf(idx), "")
                ).bounds(sx + i * (cardW + 8), gy, cardW, 28).build());
            }
        } else {
            // Weapon option selector buttons (P1/P2/P3 or S1/S2)
            boolean viewingSecondary = activeCategory == 1;
            List<WeaponModSyncPayload.WeaponEntry> pool = viewingSecondary ? st.secondaryWeapons() : st.primaryWeapons();
            int selectedIdx = viewingSecondary ? st.selectedSecondaryIndex() : st.selectedPrimaryIndex();
            int wRowY = top + 52;
            int wBtnW = pool.isEmpty() ? 120 : Math.min(126, (PANEL_W - 24 - Math.max(0, pool.size() - 1) * 4) / pool.size());
            for (int i = 0; i < pool.size(); i++) {
                final int idx = i;
                WeaponModSyncPayload.WeaponEntry entry = pool.get(i);
                boolean sel = idx == selectedIdx;
                String shortName = this.font.plainSubstrByWidth(entry.displayName(), wBtnW - 28);
                String prefix = sel ? "§a✔ " : "§7";
                this.addRenderableWidget(Button.builder(
                        Component.literal("   " + prefix + shortName),
                        b -> {
                            attachScroll = 0;
                            send(viewingSecondary ? "SELECT_SECONDARY" : "SELECT_PRIMARY", st.kitName(), String.valueOf(idx), "");
                        }
                ).bounds(left + 10 + i * (wBtnW + 4), wRowY, wBtnW, 22).build());
            }

            WeaponModSyncPayload.WeaponEntry activeGun = getActiveWeapon(st);
            WeaponModSyncPayload.SlotGroup activeSlot = getActiveSlotGroup(activeGun);

            // Left column: 6 Attachment Slot buttons
            int bodyTop = top + 82;
            if (activeGun != null) {
                for (int i = 0; i < activeGun.slots().size(); i++) {
                    WeaponModSyncPayload.SlotGroup sg = activeGun.slots().get(i);
                    boolean sel = sg.slotType().equals(selectedSlotType);
                    String slotLbl = slotLabel(sg.slotType());
                    String badge = !sg.supported() ? " §8(—)" : (!sg.equippedId().isEmpty() ? " §b●" : " §7○");
                    Button sb = Button.builder(
                            Component.literal((sel ? "§b▶ " : (sg.supported() ? "§f" : "§8")) + slotLbl + badge),
                            b -> {
                                selectedSlotType = sg.slotType();
                                attachScroll = 0;
                                rebuildModWidgets();
                            }
                    ).bounds(left + 10, bodyTop + 26 + i * 20, 126, 18).build();
                    sb.active = sg.supported();
                    this.addRenderableWidget(sb);
                }
            }

            // Right column: Compatible Attachment Picker (None + strictly compatible TaCZ attachments)
            int listX = left + 144;
            int listW = PANEL_W - 154;
            int visibleRows = 6;
            if (activeGun != null && activeSlot != null && activeSlot.supported()) {
                int totalItems = 1 + activeSlot.options().size();
                int maxScroll = Math.max(0, totalItems - visibleRows);
                attachScroll = Math.max(0, Math.min(attachScroll, maxScroll));
                int btnW = maxScroll > 0 ? (listW - 20) : listW;

                for (int row = 0; row < visibleRows; row++) {
                    int itemIdx = attachScroll + row;
                    if (itemIdx >= totalItems) break;
                    int ry = bodyTop + 14 + row * 22;

                    if (itemIdx == 0) {
                        boolean isNone = activeSlot.equippedId().isEmpty();
                        this.addRenderableWidget(Button.builder(
                                Component.literal((isNone ? "§a✔ " : "§7") + I18n.get("gui.breachable.wmod.none")),
                                b -> send("SET_ATTACHMENT", st.kitName(), activeGun.gunId() + "|" + activeSlot.slotType(), "NONE")
                        ).bounds(listX, ry, btnW, 20).build());
                    } else {
                        WeaponModSyncPayload.AttachmentOption opt = activeSlot.options().get(itemIdx - 1);
                        boolean eq = opt.id().equals(activeSlot.equippedId());
                        String trimmed = this.font.plainSubstrByWidth(opt.displayName(), btnW - 34);
                        this.addRenderableWidget(Button.builder(
                                Component.literal("    " + (eq ? "§b✔ " : "§f") + trimmed),
                                b -> send("SET_ATTACHMENT", st.kitName(), activeGun.gunId() + "|" + activeSlot.slotType(), opt.id())
                        ).bounds(listX, ry, btnW, 20).build());
                    }
                }

                if (maxScroll > 0) {
                    Button up = Button.builder(Component.literal("▲"), b -> {
                        if (attachScroll > 0) { attachScroll--; rebuildModWidgets(); }
                    }).bounds(listX + listW - 16, bodyTop + 14, 16, 18).build();
                    up.active = attachScroll > 0;
                    this.addRenderableWidget(up);

                    Button dn = Button.builder(Component.literal("▼"), b -> {
                        if (attachScroll < maxScroll) { attachScroll++; rebuildModWidgets(); }
                    }).bounds(listX + listW - 16, bodyTop + 14 + (visibleRows - 1) * 22 + 2, 16, 18).build();
                    dn.active = attachScroll < maxScroll;
                    this.addRenderableWidget(dn);
                }
            }
        }

        // Bottom action bar: Back to Match Menu | Reset Gun | Test Equip (lobby only)
        int botY = top + PANEL_H - 26;
        this.addRenderableWidget(Button.builder(
                Component.translatable("gui.breachable.wmod.back"),
                b -> send("BACK_MATCH", st.kitName(), "", "")
        ).bounds(left + 10, botY, 126, 20).build());

        WeaponModSyncPayload.WeaponEntry activeGun = getActiveWeapon(st);
        if (activeGun != null && !activeGun.gunId().isEmpty()) {
            this.addRenderableWidget(Button.builder(
                    Component.translatable("gui.breachable.wmod.reset"),
                    b -> send("RESET_GUN", st.kitName(), activeGun.gunId(), "")
            ).bounds(left + 144, botY, 118, 20).build());
        }

        MatchSyncPayload mst = MatchClientState.getLatest();
        if (mst == null || "LOBBY".equals(mst.phase())) {
            this.addRenderableWidget(Button.builder(
                    Component.translatable("gui.breachable.wmod.test_equip"),
                    b -> send("TEST_EQUIP", st.kitName(), "", "")
            ).bounds(left + PANEL_W - 134, botY, 124, 20).build());
        }
    }

    private static String slotLabel(String slotType) {
        return switch (slotType) {
            case "SCOPE" -> I18n.get("gui.breachable.wmod.slot.scope");
            case "MUZZLE" -> I18n.get("gui.breachable.wmod.slot.muzzle");
            case "GRIP" -> I18n.get("gui.breachable.wmod.slot.grip");
            case "STOCK" -> I18n.get("gui.breachable.wmod.slot.stock");
            case "EXTENDED_MAG" -> I18n.get("gui.breachable.wmod.slot.mag");
            case "LASER" -> I18n.get("gui.breachable.wmod.slot.laser");
            default -> slotType;
        };
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        WeaponModSyncPayload st = WeaponModClientState.getLatest();
        if (st != null && activeCategory != 2 && scrollY != 0) {
            WeaponModSyncPayload.WeaponEntry gun = getActiveWeapon(st);
            WeaponModSyncPayload.SlotGroup sg = getActiveSlotGroup(gun);
            if (sg != null && sg.supported()) {
                int maxScroll = Math.max(0, (1 + sg.options().size()) - 6);
                int next = Math.max(0, Math.min(maxScroll, attachScroll + (scrollY > 0 ? -1 : 1)));
                if (next != attachScroll) {
                    attachScroll = next;
                    rebuildModWidgets();
                    return true;
                }
            }
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public void renderBackground(GuiGraphics gg, int mouseX, int mouseY, float partialTick) {
        gg.fill(0, 0, this.width, this.height, 0xA8070B10);
        gg.fill(left - 1, top - 1, left + PANEL_W + 1, top + PANEL_H + 1, 0xCCFFAA22);
        gg.fill(left, top, left + PANEL_W, top + PANEL_H, 0xEE111720);
        gg.fill(left, top, left + PANEL_W, top + 24, 0xFF182230);
        gg.fill(left, top + 24, left + PANEL_W, top + 25, 0x88FFAA22);
    }

    @Override
    public void render(GuiGraphics gg, int mouseX, int mouseY, float partialTick) {
        if (WeaponModClientState.getRevision() != lastBuiltRevision) {
            rebuildModWidgets();
        }
        super.render(gg, mouseX, mouseY, partialTick);

        WeaponModSyncPayload st = WeaponModClientState.getLatest();
        if (st == null) return;

        gg.drawString(this.font, "§6⚙ " + I18n.get("gui.breachable.wmod.title", st.kitName()), left + 10, top + 8, 0xFFFFFF);

        if (activeCategory == 2) {
            gg.drawCenteredString(this.font, Component.translatable("gui.breachable.wmod.gadget_header"), left + PANEL_W / 2, top + 66, 0x66EE99);
            gg.drawCenteredString(this.font, Component.translatable("gui.breachable.wmod.gadget_sub"), left + PANEL_W / 2, top + 80, 0x99AABB);
            List<WeaponModSyncPayload.GadgetOption> gads = st.secondaryGadgets();
            if (!gads.isEmpty()) {
                int cardW = Math.min(180, (PANEL_W - 28 - Math.max(0, gads.size() - 1) * 8) / gads.size());
                int totalW = gads.size() * cardW + Math.max(0, gads.size() - 1) * 8;
                int sx = left + (PANEL_W - totalW) / 2;
                int gy = top + 96;
                for (int i = 0; i < gads.size(); i++) {
                    ItemStack icon = gads.get(i).iconStack();
                    if (!icon.isEmpty()) {
                        gg.renderFakeItem(icon, sx + i * (cardW + 8) + 5, gy + 6);
                    }
                }
            }
            return;
        }

        // Render real weapon ItemStack icons on weapon selector chips
        boolean viewingSecondary = activeCategory == 1;
        List<WeaponModSyncPayload.WeaponEntry> pool = viewingSecondary ? st.secondaryWeapons() : st.primaryWeapons();
        int wRowY = top + 52;
        int wBtnW = pool.isEmpty() ? 120 : Math.min(126, (PANEL_W - 24 - Math.max(0, pool.size() - 1) * 4) / pool.size());
        for (int i = 0; i < pool.size(); i++) {
            ItemStack icon = pool.get(i).previewStack();
            if (!icon.isEmpty()) {
                gg.renderFakeItem(icon, left + 13 + i * (wBtnW + 4), wRowY + 3);
            }
        }

        int bodyTop = top + 82;
        WeaponModSyncPayload.WeaponEntry activeGun = getActiveWeapon(st);
        WeaponModSyncPayload.SlotGroup activeSlot = getActiveSlotGroup(activeGun);

        // Left preview box for currently active weapon
        gg.fill(left + 10, bodyTop, left + 136, bodyTop + 22, 0xCC0C121B);
        gg.renderOutline(left + 10, bodyTop, 126, 22, 0xFF344866);
        if (activeGun != null) {
            if (!activeGun.previewStack().isEmpty()) {
                gg.renderFakeItem(activeGun.previewStack(), left + 13, bodyTop + 3);
            }
            String trimmed = this.font.plainSubstrByWidth(activeGun.displayName(), 100);
            gg.drawString(this.font, "§f" + trimmed, left + 33, bodyTop + 7, 0xFFFFFF, false);
        }

        // Right column header & attachment ItemStack icons
        int listX = left + 144;
        if (activeGun == null) {
            gg.drawString(this.font, "§7" + I18n.get("gui.breachable.wmod.no_weapons"), listX, bodyTop + 20, 0xAAAAAA);
        } else if (activeGun.slots().isEmpty()) {
            gg.drawString(this.font, "§7" + I18n.get("gui.breachable.wmod.non_tacz_hint"), listX, bodyTop + 20, 0xAAAAAA);
        } else if (activeSlot != null) {
            String hdr = "§b" + slotLabel(activeSlot.slotType()) + " §7(" + activeSlot.options().size() + ")";
            gg.drawString(this.font, hdr, listX, bodyTop + 2, 0xFFFFFF);

            int visibleRows = 6;
            int totalItems = 1 + activeSlot.options().size();
            for (int row = 0; row < visibleRows; row++) {
                int itemIdx = attachScroll + row;
                if (itemIdx <= 0 || itemIdx >= totalItems) continue;
                WeaponModSyncPayload.AttachmentOption opt = activeSlot.options().get(itemIdx - 1);
                if (!opt.iconStack().isEmpty()) {
                    gg.renderFakeItem(opt.iconStack(), listX + 4, bodyTop + 16 + row * 22);
                }
            }
        }
    }
}
