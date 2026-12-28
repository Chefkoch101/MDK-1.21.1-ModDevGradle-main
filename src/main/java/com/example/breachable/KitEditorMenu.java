package com.example.breachable;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ItemStack;

/**
 * Reworked R6 Tactical Kit Editor (all slots optional!):
 * - Pools Row   : P1..P3 (Primary Weapons 41..43), S1..S2 (Secondary/Special Weapons 44..45), G1..G2 (Sec. Gadget Choice 46..47)
 * - Tactical Bar: U1..U4 (Utility 2..5), R1..R2 (Role tools 6..7: ATK Drones / DEF Barricades & Reinforcements)
 * - Left Column : Armor (36..39) & Offhand (40)
 * - Reserve Row : Hidden Reserve / Manual Ammo (9..17)
 */
public class KitEditorMenu extends AbstractContainerMenu {
    public static final int SLOT_BOOTS = 36;
    public static final int SLOT_LEGS = 37;
    public static final int SLOT_CHEST = 38;
    public static final int SLOT_HELMET = 39;
    public static final int SLOT_OFFHAND = 40;
    public static final int SLOT_PRIMARY_START = 41;
    public static final int PRIMARY_COUNT = 3;
    public static final int SLOT_SECONDARY_START = 44;
    public static final int SECONDARY_COUNT = 2;
    public static final int SLOT_GADGET_START = 46;
    public static final int GADGET_COUNT = 2;
    public static final int KIT_SLOT_COUNT = 48;

    // Number of UI slots belonging to the kit container (for quickMoveStack split)
    private static final int KIT_UI_SLOT_COUNT = 28; // 3 + 2 + 2 + 4 + 2 + 9 + 4 + 1 + 1 (DEF Cam Slot 8)

    private final SimpleContainer kitContainer;
    private String originalKitName;
    private final String initialTeam;
    private final String initialDescription;

    public KitEditorMenu(int containerId, Inventory playerInv, RegistryFriendlyByteBuf extraData) {
        this(
                containerId,
                playerInv,
                new SimpleContainer(KIT_SLOT_COUNT),
                extraData.readUtf(48),
                extraData.readUtf(16),
                extraData.readUtf(180)
        );
    }

    public KitEditorMenu(
            int containerId,
            Inventory playerInv,
            SimpleContainer kitContainer,
            String kitName,
            String team,
            String description
    ) {
        super(Breachable.KIT_EDITOR_MENU.get(), containerId);
        this.kitContainer = kitContainer;
        this.originalKitName = kitName;
        this.initialTeam = ArenaData.KitDefinition.normalizeTeam(team);
        this.initialDescription = description != null ? description : "";

        // UI Slots 0..2: Primary Weapon Pool (P1, P2, P3) at x = 64, 82, 100, y = 54
        for (int i = 0; i < PRIMARY_COUNT; i++) {
            this.addSlot(new Slot(kitContainer, SLOT_PRIMARY_START + i, 64 + i * 18, 54));
        }

        // UI Slots 3..4: Secondary / Special Weapon Pool (S1, S2) at x = 128, 146, y = 54
        for (int i = 0; i < SECONDARY_COUNT; i++) {
            this.addSlot(new Slot(kitContainer, SLOT_SECONDARY_START + i, 128 + i * 18, 54));
        }

        // UI Slots 5..6: Secondary Gadget Choice Pool (G1, G2) at x = 176, 194, y = 54
        for (int i = 0; i < GADGET_COUNT; i++) {
            this.addSlot(new Slot(kitContainer, SLOT_GADGET_START + i, 176 + i * 18, 54));
        }

        // UI Slots 7..10: Utility Slots U1..U4 (container indices 2..5) at y = 86
        for (int i = 0; i < 4; i++) {
            this.addSlot(new Slot(kitContainer, 2 + i, 64 + i * 18, 86));
        }

        // UI Slots 11..12: Role Tool Slots R1..R2 (container indices 6..7) at x = 152, 170, y = 86
        for (int i = 0; i < 2; i++) {
            this.addSlot(new Slot(kitContainer, 6 + i, 152 + i * 18, 86));
        }

        // UI Slots 13..21: Hidden Reserve / Manual Ammo Strip (container indices 9..17) at y = 118
        for (int col = 0; col < 9; col++) {
            this.addSlot(new Slot(kitContainer, 9 + col, 64 + col * 18, 118));
        }

        // UI Slots 22..25: Armor (Helmet..Boots at x = 10, y = 54, 72, 90, 118)
        this.addSlot(new Slot(kitContainer, SLOT_BOOTS, 10, 118));
        this.addSlot(new Slot(kitContainer, SLOT_LEGS, 10, 90));
        this.addSlot(new Slot(kitContainer, SLOT_CHEST, 10, 72));
        this.addSlot(new Slot(kitContainer, SLOT_HELMET, 10, 54));

        // UI Slot 26: Offhand (x = 36, y = 118)
        this.addSlot(new Slot(kitContainer, SLOT_OFFHAND, 36, 118));

        // UI Slot 27: Dedicated Defense Cam Controller Slot (container index 8, x = 194, y = 86)
        this.addSlot(new Slot(kitContainer, TacticalInventoryManager.SLOT_DEF_CAMS, 194, 86));

        // Player Main Inventory (3x9 grid, y = 168, 186, 204)
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 9; col++) {
                this.addSlot(new Slot(playerInv, 9 + row * 9 + col, 64 + col * 18, 168 + row * 18));
            }
        }

        // Player Hotbar (y = 226)
        for (int col = 0; col < 9; col++) {
            this.addSlot(new Slot(playerInv, col, 64 + col * 18, 226));
        }
    }

    public SimpleContainer getKitContainer() { return kitContainer; }
    public String getOriginalKitName() { return originalKitName; }
    public void setOriginalKitName(String name) { this.originalKitName = name; }
    public String getInitialTeam() { return initialTeam; }
    public String getInitialDescription() { return initialDescription; }

    /** Smartly imports the admin's current inventory into the R6 tactical slots (0->P1, 1->S1, 2..7->U1..R2, 9..17->Reserve). */
    public void importFromPlayer(ServerPlayer player) {
        kitContainer.clearContent();
        ItemStack s0 = player.getInventory().items.get(0);
        if (!s0.isEmpty() && !(s0.getItem() instanceof MatchTabletItem) && !(s0.getItem() instanceof DefuserItem)) {
            kitContainer.setItem(SLOT_PRIMARY_START, s0.copy());
        }
        ItemStack s1 = player.getInventory().items.get(1);
        if (!s1.isEmpty() && !(s1.getItem() instanceof MatchTabletItem) && !(s1.getItem() instanceof DefuserItem)) {
            kitContainer.setItem(SLOT_SECONDARY_START, s1.copy());
        }
        for (int i = 2; i <= 8; i++) {
            ItemStack st = player.getInventory().items.get(i);
            if (!st.isEmpty() && !(st.getItem() instanceof MatchTabletItem) && !(st.getItem() instanceof DefuserItem)) {
                kitContainer.setItem(i, st.copy());
            }
        }
        int resSlot = 9;
        for (int i = 9; i < 36 && resSlot < 18; i++) {
            ItemStack st = player.getInventory().items.get(i);
            if (!st.isEmpty() && !(st.getItem() instanceof MatchTabletItem) && !(st.getItem() instanceof DefuserItem)) {
                kitContainer.setItem(resSlot++, st.copy());
            }
        }
        for (int i = 0; i < 4; i++) {
            ItemStack st = player.getInventory().armor.get(i);
            if (!st.isEmpty()) {
                kitContainer.setItem(SLOT_BOOTS + i, st.copy());
            }
        }
        ItemStack off = player.getInventory().offhand.get(0);
        if (!off.isEmpty() && !(off.getItem() instanceof MatchTabletItem) && !(off.getItem() instanceof DefuserItem)) {
            kitContainer.setItem(SLOT_OFFHAND, off.copy());
        }
        kitContainer.setChanged();
        this.broadcastChanges();
    }

    /** Loads the current Kit Editor tactical layout into the admin's inventory for live testing. */
    public void exportToPlayer(ServerPlayer player) {
        player.getInventory().clearContent();
        ItemStack p1 = kitContainer.getItem(SLOT_PRIMARY_START);
        if (!p1.isEmpty()) player.getInventory().items.set(0, p1.copy());
        ItemStack s1 = kitContainer.getItem(SLOT_SECONDARY_START);
        if (!s1.isEmpty()) player.getInventory().items.set(1, s1.copy());
        for (int i = 2; i <= 8; i++) {
            ItemStack st = kitContainer.getItem(i);
            if (!st.isEmpty()) player.getInventory().items.set(i, st.copy());
        }
        ItemStack g1 = kitContainer.getItem(SLOT_GADGET_START);
        if (!g1.isEmpty()) {
            if (player.getInventory().items.get(3).isEmpty()) {
                player.getInventory().items.set(3, g1.copy());
            } else {
                player.getInventory().add(g1.copy());
            }
        }
        for (int i = 9; i < 18; i++) {
            ItemStack st = kitContainer.getItem(i);
            if (!st.isEmpty()) player.getInventory().items.set(i, st.copy());
        }
        for (int i = 0; i < 4; i++) {
            ItemStack st = kitContainer.getItem(SLOT_BOOTS + i);
            if (!st.isEmpty()) player.getInventory().armor.set(i, st.copy());
        }
        ItemStack off = kitContainer.getItem(SLOT_OFFHAND);
        if (!off.isEmpty()) player.getInventory().offhand.set(0, off.copy());
        player.getInventory().setChanged();
        player.inventoryMenu.broadcastFullState();
        this.broadcastChanges();
    }

    public void clearKitSlots() {
        kitContainer.clearContent();
        kitContainer.setChanged();
        this.broadcastChanges();
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        Slot slot = this.slots.get(index);
        if (!slot.hasItem()) return ItemStack.EMPTY;

        ItemStack stack = slot.getItem();
        ItemStack copy = stack.copy();

        if (index < KIT_UI_SLOT_COUNT) {
            if (!this.moveItemStackTo(stack, KIT_UI_SLOT_COUNT, this.slots.size(), true)) {
                return ItemStack.EMPTY;
            }
        } else {
            boolean moved = false;
            if (stack.getItem() instanceof ArmorItem armor) {
                EquipmentSlot eq = armor.getEquipmentSlot();
                int targetUiIdx = switch (eq) {
                    case FEET -> 22;
                    case LEGS -> 23;
                    case CHEST -> 24;
                    case HEAD -> 25;
                    default -> -1;
                };
                if (targetUiIdx >= 0 && !this.slots.get(targetUiIdx).hasItem()) {
                    moved = this.moveItemStackTo(stack, targetUiIdx, targetUiIdx + 1, false);
                }
            }
            if (!moved && TacticalInventoryManager.isAmmoOrReserveItem(stack)) {
                moved = this.moveItemStackTo(stack, 13, 22, false);
            }
            if (!moved && stack.getItem() instanceof DroneControllerItem && !this.slots.get(27).hasItem()) {
                moved = this.moveItemStackTo(stack, 27, 28, false);
            }
            if (!moved && WeaponModManager.isWeaponStack(stack)) {
                moved = this.moveItemStackTo(stack, 0, 5, false);
            }
            if (!moved) {
                moved = this.moveItemStackTo(stack, 7, 13, false);
            }
            if (!moved) {
                moved = this.moveItemStackTo(stack, 5, 7, false);
            }
            if (!moved && !this.moveItemStackTo(stack, 13, 22, false)) {
                return ItemStack.EMPTY;
            }
        }

        if (stack.isEmpty()) {
            slot.setByPlayer(ItemStack.EMPTY);
        } else {
            slot.setChanged();
        }
        return copy;
    }

    @Override
    public boolean stillValid(Player player) {
        return player.hasPermissions(2);
    }
}
