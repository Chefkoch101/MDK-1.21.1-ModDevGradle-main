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
 * Dark tactical visual Kit Editor UI.
 * Displays the kit's Armor, Offhand, Main Inventory, and Hotbar alongside the player's own inventory
 * so admins can drag/drop items, edit the kit name/team/description, and save backwards-compatibly.
 */
public class KitEditorScreen extends AbstractContainerScreen<KitEditorMenu> {
    private EditBox nameBox;
    private EditBox descBox;
    private String selectedTeam;
    private Button teamBtn;

    public KitEditorScreen(KitEditorMenu menu, Inventory playerInventory, Component title) {
        super(menu, playerInventory, title);
        this.imageWidth = 236;
        this.imageHeight = 244;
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
        }).bounds(x + 8, y + 132, 72, 16).build());

        this.addRenderableWidget(Button.builder(Component.translatable("gui.breachable.kiteditor.import_inv"), b -> {
            sendAction("IMPORT_INV");
        }).bounds(x + 84, y + 132, 90, 16).build());

        this.addRenderableWidget(Button.builder(Component.translatable("gui.breachable.kiteditor.clear"), b -> {
            sendAction("CLEAR");
        }).bounds(x + 178, y + 132, 50, 16).build());

        this.addRenderableWidget(Button.builder(Component.translatable("gui.breachable.kiteditor.load_inv"), b -> {
            sendAction("LOAD_INV");
        }).bounds(x + 6, y + 162, 54, 16).build());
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
            // Swallow inventory & hotbar keys while typing so text entry never closes the editor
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
        gg.fill(x + 6, y + 150, x + imageWidth - 6, y + 151, 0x5533CCEE);

        gg.drawString(this.font, I18n.get("gui.breachable.kiteditor.armor"), x + 8, y + 43, 0x99BBCC);
        gg.drawString(this.font, I18n.get("gui.breachable.kiteditor.layout"), x + 64, y + 43, 0x99BBCC);
        gg.drawString(this.font, I18n.get("gui.breachable.kiteditor.offhand"), x + 35, y + 100, 0x99BBCC);
        gg.drawString(this.font, I18n.get("gui.breachable.kiteditor.your_inv"), x + 64, y + 153, 0x8899AA);

        drawSlotBg(gg, x + 10, y + 52, 0xFF2B3A4D, "H", this.menu.getKitContainer().getItem(KitEditorMenu.SLOT_HELMET).isEmpty());
        drawSlotBg(gg, x + 10, y + 70, 0xFF2B3A4D, "C", this.menu.getKitContainer().getItem(KitEditorMenu.SLOT_CHEST).isEmpty());
        drawSlotBg(gg, x + 10, y + 88, 0xFF2B3A4D, "L", this.menu.getKitContainer().getItem(KitEditorMenu.SLOT_LEGS).isEmpty());
        drawSlotBg(gg, x + 10, y + 110, 0xFF2B3A4D, "B", this.menu.getKitContainer().getItem(KitEditorMenu.SLOT_BOOTS).isEmpty());

        drawSlotBg(gg, x + 36, y + 110, 0xFF2B3A4D, "OH", this.menu.getKitContainer().getItem(KitEditorMenu.SLOT_OFFHAND).isEmpty());

        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 9; col++) {
                drawSlotBg(gg, x + 64 + col * 18, y + 52 + row * 18, 0xFF283444, "", false);
            }
        }

        int hbBorder = selectedTeam.equals("ATK") ? 0xAAFFAA22 : (selectedTeam.equals("DEF") ? 0xAA33CCFF : 0xAA44DD88);
        gg.fill(x + 62, y + 108, x + 64 + 9 * 18 + 1, y + 128, hbBorder);
        for (int col = 0; col < 9; col++) {
            boolean empty = this.menu.getKitContainer().getItem(col).isEmpty();
            drawSlotBg(gg, x + 64 + col * 18, y + 110, 0xFF33475B, String.valueOf(col + 1), empty);
        }

        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 9; col++) {
                drawSlotBg(gg, x + 64 + col * 18, y + 162 + row * 18, 0xFF202A36, "", false);
            }
        }
        for (int col = 0; col < 9; col++) {
            drawSlotBg(gg, x + 64 + col * 18, y + 220, 0xFF273444, "", false);
        }

        gg.drawString(this.font, "§7" + I18n.get("gui.breachable.kiteditor.tip1"), x + 6, y + 186, 0x8899AA);
        gg.drawString(this.font, "§7" + I18n.get("gui.breachable.kiteditor.tip2"), x + 6, y + 198, 0x8899AA);
        gg.drawString(this.font, "§a" + I18n.get("gui.breachable.kiteditor.tip3"), x + 6, y + 214, 0x66EE99);
    }

    private void drawSlotBg(GuiGraphics gg, int sx, int sy, int borderCol, String hint, boolean showHint) {
        gg.fill(sx - 1, sy - 1, sx + 17, sy + 17, borderCol);
        gg.fill(sx, sy, sx + 16, sy + 16, 0xFF0C1219);
        if (showHint && !hint.isEmpty()) {
            gg.drawCenteredString(this.font, hint, sx + 8, sy + 4, 0x44667788);
        }
    }

    @Override
    protected void renderLabels(GuiGraphics gg, int mouseX, int mouseY) {
        // Labels are rendered cleanly inside renderBg
    }

    @Override
    public void render(GuiGraphics gg, int mouseX, int mouseY, float partialTick) {
        // Note: super.render already invokes renderBackground once (avoids 1.21.1 double-blur crash)
        super.render(gg, mouseX, mouseY, partialTick);
        this.renderTooltip(gg, mouseX, mouseY);
    }
}
