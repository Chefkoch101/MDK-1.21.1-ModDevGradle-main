package com.example.breachable;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Reworked R6 Tactical Kit Editor Screen (all slots optional!).
 * Displays:
 * - Weapon & Secondary Gadget Choice Pools (P1-P3, S1-S2, G1-G2)
 * - Active Round Tactical Bar (U1-U4 + team-adaptive Role Slots R1-R2)
 * - Hidden Reserve / Manual Ammo Strip (9 slots)
 * - Armor, Offhand & Player Inventory
 */
public class KitEditorScreen extends AbstractContainerScreen<KitEditorMenu> {
    private EditBox nameBox;
    private EditBox descBox;
    private String selectedTeam;
    private Button teamBtn;

    public KitEditorScreen(KitEditorMenu menu, Inventory playerInventory, Component title) {
        super(menu, playerInventory, title);
        this.imageWidth = 236;
        this.imageHeight = 250;
        this.selectedTeam = menu.getInitialTeam();
    }

    @Override
    protected void init() {
        super.init();

        int x = this.leftPos;
        int y = this.topPos;

        this.nameBox = new EditBox(this.font, x + 8, y + 3, 114, 15, Component.literal("Kit Name"));
        this.nameBox.setMaxLength(24);
        this.nameBox.setValue(this.menu.getOriginalKitName());
        this.nameBox.setHint(Component.translatable("gui.breachable.hint.kit_name"));
        this.addRenderableWidget(this.nameBox);

        this.teamBtn = Button.builder(Component.literal(formatTeamLabel(selectedTeam)), b -> {
            selectedTeam = selectedTeam.equals("ANY") ? "ATK" : (selectedTeam.equals("ATK") ? "DEF" : "ANY");
            this.teamBtn.setMessage(Component.literal(formatTeamLabel(selectedTeam)));
        }).bounds(x + 126, y + 3, 44, 15).build();
        this.addRenderableWidget(this.teamBtn);

        this.addRenderableWidget(Button.builder(Component.translatable("gui.breachable.kiteditor.back"), b -> {
            sendAction("BACK");
        }).bounds(x + 174, y + 3, 54, 15).build());

        this.descBox = new EditBox(this.font, x + 8, y + 22, 220, 15, Component.literal("Description"));
        this.descBox.setMaxLength(160);
        this.descBox.setValue(this.menu.getInitialDescription());
        this.descBox.setHint(Component.translatable("gui.breachable.kiteditor.desc_hint"));
        this.addRenderableWidget(this.descBox);

        this.addRenderableWidget(Button.builder(Component.translatable("gui.breachable.kiteditor.save"), b -> {
            sendAction("SAVE");
        }).bounds(x + 8, y + 139, 72, 16).build());

        this.addRenderableWidget(Button.builder(Component.translatable("gui.breachable.kiteditor.import_inv"), b -> {
            sendAction("IMPORT_INV");
        }).bounds(x + 84, y + 139, 90, 16).build());

        this.addRenderableWidget(Button.builder(Component.translatable("gui.breachable.kiteditor.clear"), b -> {
            sendAction("CLEAR");
        }).bounds(x + 178, y + 139, 50, 16).build());

        this.addRenderableWidget(Button.builder(Component.translatable("gui.breachable.kiteditor.load_inv"), b -> {
            sendAction("LOAD_INV");
        }).bounds(x + 6, y + 168, 54, 16).build());
    }

    private void sendAction(String action) {
        String name = this.nameBox != null ? this.nameBox.getValue().trim() : this.menu.getOriginalKitName();
        String desc = this.descBox != null ? this.descBox.getValue().trim() : "";
        PacketDistributor.sendToServer(new KitEditorActionPayload(action, name, selectedTeam, desc));
    }

    private static String formatTeamLabel(String team) {
        return switch (team) {
            case "ATK" -> "§6ATK";
            case "DEF" -> "§bDEF";
            default -> "§aANY";
        };
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        boolean handled = super.mouseClicked(mouseX, mouseY, button);
        if (this.nameBox != null && !this.nameBox.isMouseOver(mouseX, mouseY)) {
            this.nameBox.setFocused(false);
        }
        if (this.descBox != null && !this.descBox.isMouseOver(mouseX, mouseY)) {
            this.descBox.setFocused(false);
        }
        return handled;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        EditBox activeBox = (this.nameBox != null && this.nameBox.isFocused())
                ? this.nameBox
                : ((this.descBox != null && this.descBox.isFocused()) ? this.descBox : null);
        if (activeBox != null) {
            if (keyCode == 256) {
                activeBox.setFocused(false);
                return true;
            }
            if (activeBox.keyPressed(keyCode, scanCode, modifiers)) {
                return true;
            }
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean charTyped(char codePoint, int modifiers) {
        if (this.nameBox != null && this.nameBox.isFocused()) {
            return this.nameBox.charTyped(codePoint, modifiers);
        }
        if (this.descBox != null && this.descBox.isFocused()) {
            return this.descBox.charTyped(codePoint, modifiers);
        }
        return super.charTyped(codePoint, modifiers);
    }

    @Override
    protected void renderBg(GuiGraphics gg, float partialTick, int mouseX, int mouseY) {
        int x = this.leftPos;
        int y = this.topPos;

        gg.fill(x - 1, y - 1, x + imageWidth + 1, y + imageHeight + 1, 0xCC33CCEE);
        gg.fill(x, y, x + imageWidth, y + imageHeight, 0xF0111720);

        gg.fill(x, y, x + imageWidth, y + 40, 0xFF16202D);
        gg.fill(x, y + 40, x + imageWidth, y + 41, 0x8833CCEE);
        gg.fill(x + 6, y + 157, x + imageWidth - 6, y + 158, 0x5533CCEE);

        // Row 1 Labels: Primary (P1-P3), Secondary (S1-S2), Gadget Choice (G1-G2)
        gg.drawString(this.font, "§6" + I18n.get("gui.breachable.kiteditor.primary_short"), x + 64, y + 43, 0xFFCC55);
        gg.drawString(this.font, "§b" + I18n.get("gui.breachable.kiteditor.secondary_short"), x + 128, y + 43, 0x55DDFF);
        gg.drawString(this.font, "§a" + I18n.get("gui.breachable.kiteditor.gadget_pool"), x + 176, y + 43, 0x66EE99);

        for (int i = 0; i < KitEditorMenu.PRIMARY_COUNT; i++) {
            boolean empty = this.menu.getKitContainer().getItem(KitEditorMenu.SLOT_PRIMARY_START + i).isEmpty();
            drawSlotBg(gg, x + 64 + i * 18, y + 54, 0xCCFFAA22, "P" + (i + 1), empty);
        }
        for (int i = 0; i < KitEditorMenu.SECONDARY_COUNT; i++) {
            boolean empty = this.menu.getKitContainer().getItem(KitEditorMenu.SLOT_SECONDARY_START + i).isEmpty();
            drawSlotBg(gg, x + 128 + i * 18, y + 54, 0xCC33CCFF, "S" + (i + 1), empty);
        }
        for (int i = 0; i < KitEditorMenu.GADGET_COUNT; i++) {
            boolean empty = this.menu.getKitContainer().getItem(KitEditorMenu.SLOT_GADGET_START + i).isEmpty();
            drawSlotBg(gg, x + 176 + i * 18, y + 54, 0xCC44DD88, "G" + (i + 1), empty);
        }

        // Row 2 Labels: Utility U1..U4 & Role Tools R1..R2 (team-adaptive!)
        gg.drawString(this.font, "§a" + I18n.get("gui.breachable.kiteditor.utility_slots"), x + 64, y + 75, 0x77EEBB);
        String roleHeader = selectedTeam.equals("ATK")
                ? "§6" + I18n.get("gui.breachable.kiteditor.role_atk")
                : (selectedTeam.equals("DEF") ? "§b" + I18n.get("gui.breachable.kiteditor.role_def") : "§7" + I18n.get("gui.breachable.kiteditor.role_any"));
        gg.drawString(this.font, roleHeader, x + 152, y + 75, 0xAACCFF);

        for (int i = 0; i < 4; i++) {
            boolean empty = this.menu.getKitContainer().getItem(2 + i).isEmpty();
            drawSlotBg(gg, x + 64 + i * 18, y + 86, 0xAA44BB88, "U" + (i + 1), empty);
        }
        String r1Hint = selectedTeam.equals("ATK") ? "D1" : (selectedTeam.equals("DEF") ? "BA" : "R1");
        String r2Hint = selectedTeam.equals("ATK") ? "D2" : (selectedTeam.equals("DEF") ? "RF" : "R2");
        int roleCol = selectedTeam.equals("ATK") ? 0xAAFF8833 : (selectedTeam.equals("DEF") ? 0xAA4499FF : 0xAA556677);
        drawSlotBg(gg, x + 152, y + 86, roleCol, r1Hint, this.menu.getKitContainer().getItem(6).isEmpty());
        drawSlotBg(gg, x + 170, y + 86, roleCol, r2Hint, this.menu.getKitContainer().getItem(7).isEmpty());

        // Extra Slot 8: Dedicated Defense Cam Controller slot (x = 194, y = 86)
        String camHeader = selectedTeam.equals("ATK")
                ? "§8" + I18n.get("gui.breachable.kiteditor.slot8_atk")
                : "§3" + I18n.get("gui.breachable.kiteditor.slot8_def");
        gg.drawString(this.font, camHeader, x + 194, y + 75, selectedTeam.equals("ATK") ? 0x667788 : 0x55EEFF);
        int camCol = selectedTeam.equals("ATK") ? 0x66556677 : 0xCC33DDFF;
        String camHint = selectedTeam.equals("ATK") ? "DF" : "CM";
        drawSlotBg(gg, x + 194, y + 86, camCol, camHint, this.menu.getKitContainer().getItem(8).isEmpty());

        // Row 3: Hidden Reserve / Manual Ammo Strip (9 slots)
        gg.drawString(this.font, "§7" + I18n.get("gui.breachable.kiteditor.reserve_ammo"), x + 64, y + 107, 0x8899AA);
        for (int col = 0; col < 9; col++) {
            boolean empty = this.menu.getKitContainer().getItem(9 + col).isEmpty();
            drawSlotBg(gg, x + 64 + col * 18, y + 118, 0xFF283444, "", empty);
        }

        // Left Column: Armor & Offhand
        gg.drawString(this.font, I18n.get("gui.breachable.kiteditor.armor"), x + 8, y + 43, 0x99BBCC);
        gg.drawString(this.font, I18n.get("gui.breachable.kiteditor.offhand"), x + 35, y + 107, 0x99BBCC);
        drawSlotBg(gg, x + 10, y + 54, 0xFF2B3A4D, "H", this.menu.getKitContainer().getItem(KitEditorMenu.SLOT_HELMET).isEmpty());
        drawSlotBg(gg, x + 10, y + 72, 0xFF2B3A4D, "C", this.menu.getKitContainer().getItem(KitEditorMenu.SLOT_CHEST).isEmpty());
        drawSlotBg(gg, x + 10, y + 90, 0xFF2B3A4D, "L", this.menu.getKitContainer().getItem(KitEditorMenu.SLOT_LEGS).isEmpty());
        drawSlotBg(gg, x + 10, y + 118, 0xFF2B3A4D, "B", this.menu.getKitContainer().getItem(KitEditorMenu.SLOT_BOOTS).isEmpty());
        drawSlotBg(gg, x + 36, y + 118, 0xFF2B3A4D, "OH", this.menu.getKitContainer().getItem(KitEditorMenu.SLOT_OFFHAND).isEmpty());

        // Player Inventory
        gg.drawString(this.font, I18n.get("gui.breachable.kiteditor.your_inv"), x + 64, y + 159, 0x8899AA);
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 9; col++) {
                drawSlotBg(gg, x + 64 + col * 18, y + 168 + row * 18, 0xFF202A36, "", false);
            }
        }
        for (int col = 0; col < 9; col++) {
            drawSlotBg(gg, x + 64 + col * 18, y + 226, 0xFF273444, "", false);
        }

        // Compact optional-slots hint on the left
        gg.drawString(this.font, "§7" + I18n.get("gui.breachable.kiteditor.opt_hint1"), x + 6, y + 190, 0x8899AA);
        gg.drawString(this.font, "§7" + I18n.get("gui.breachable.kiteditor.opt_hint2"), x + 6, y + 201, 0x8899AA);
        gg.drawString(this.font, "§a" + I18n.get("gui.breachable.kiteditor.opt_hint3"), x + 6, y + 216, 0x66EE99);
    }

    private void drawSlotBg(GuiGraphics gg, int sx, int sy, int borderCol, String hint, boolean showHint) {
        gg.fill(sx - 1, sy - 1, sx + 17, sy + 17, borderCol);
        gg.fill(sx, sy, sx + 16, sy + 16, 0xFF0C1219);
        if (showHint && !hint.isEmpty()) {
            gg.drawCenteredString(this.font, hint, sx + 8, sy + 4, 0x668899AA);
        }
    }

    @Override
    protected void renderLabels(GuiGraphics gg, int mouseX, int mouseY) {}

    @Override
    public void render(GuiGraphics gg, int mouseX, int mouseY, float partialTick) {
        super.render(gg, mouseX, mouseY, partialTick);
        this.renderTooltip(gg, mouseX, mouseY);
    }
}
