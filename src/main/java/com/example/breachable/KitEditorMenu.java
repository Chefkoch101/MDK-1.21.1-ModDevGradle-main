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
 * Interactive visual container menu for editing Breachable kits.
 * Virtual slots 0..40 mirror the full player loadout (0..8 hotbar, 9..35 main, 36..39 armor boots..helmet, 40 offhand)
 * and serialize back to ArenaData.KitDefinition with full NBT backwards compatibility.
 */
public class KitEditorMenu extends AbstractContainerMenu {
    public static final int KIT_SLOT_COUNT = 41;
    public static final int SLOT_BOOTS = 36;
    public static final int SLOT_LEGS = 37;
    public static final int SLOT_CHEST = 38;
    public static final int SLOT_HELMET = 39;
    public static final int SLOT_OFFHAND = 40;

    private final SimpleContainer kitContainer;
    private String originalKitName;
    private final String initialTeam;
    private final String initialDescription;

    /** Client constructor invoked via IMenuTypeExtension. */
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

    /** Server constructor populated from an existing or brand-new KitDefinition. */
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

        // 0..8: Kit Hotbar (bottom row of kit layout, y = 110)
        for (int col = 0; col < 9; col++) {
            this.addSlot(new Slot(kitContainer, col, 64 + col * 18, 110));
        }

        // 9..35: Kit Main Inventory (3x9 grid, y = 52, 70, 88)
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 9; col++) {
                this.addSlot(new Slot(kitContainer, 9 + row * 9 + col, 64 + col * 18, 52 + row * 18));
            }
        }

        // 36..39: Kit Armor (stored 0=boots..3=helmet in NBT, displayed top-to-bottom helmet..boots at x = 10)
        this.addSlot(new Slot(kitContainer, SLOT_BOOTS, 10, 110));
        this.addSlot(new Slot(kitContainer, SLOT_LEGS, 10, 88));
        this.addSlot(new Slot(kitContainer, SLOT_CHEST, 10, 70));
        this.addSlot(new Slot(kitContainer, SLOT_HELMET, 10, 52));

        // 40: Kit Offhand (x = 36, y = 110)
        this.addSlot(new Slot(kitContainer, SLOT_OFFHAND, 36, 110));

        // 41..67: Player Main Inventory (3x9 grid, y = 162, 180, 198)
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 9; col++) {
                this.addSlot(new Slot(playerInv, 9 + row * 9 + col, 64 + col * 18, 162 + row * 18));
            }
        }

        // 68..76: Player Hotbar (y = 220)
        for (int col = 0; col < 9; col++) {
            this.addSlot(new Slot(playerInv, col, 64 + col * 18, 220));
        }
    }

    public SimpleContainer getKitContainer() { return kitContainer; }
    public String getOriginalKitName() { return originalKitName; }
    public void setOriginalKitName(String name) { this.originalKitName = name; }
    public String getInitialTeam() { return initialTeam; }
    public String getInitialDescription() { return initialDescription; }

    /** Copies the player's current inventory, armor, and offhand into the kit container without consuming items. */
    public void importFromPlayer(ServerPlayer player) {
        kitContainer.clearContent();
        for (int i = 0; i < 36; i++) {
            ItemStack st = player.getInventory().items.get(i);
            if (!st.isEmpty() && !(st.getItem() instanceof MatchTabletItem) && !(st.getItem() instanceof DefuserItem)) {
                kitContainer.setItem(i, st.copy());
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

    /** Copies the current kit editor layout directly into the admin's inventory for live testing. */
    public void exportToPlayer(ServerPlayer player) {
        player.getInventory().clearContent();
        for (int i = 0; i < 36; i++) {
            ItemStack st = kitContainer.getItem(i);
            if (!st.isEmpty()) {
                player.getInventory().items.set(i, st.copy());
            }
        }
        for (int i = 0; i < 4; i++) {
            ItemStack st = kitContainer.getItem(SLOT_BOOTS + i);
            if (!st.isEmpty()) {
                player.getInventory().armor.set(i, st.copy());
            }
        }
        ItemStack off = kitContainer.getItem(SLOT_OFFHAND);
        if (!off.isEmpty()) {
            player.getInventory().offhand.set(0, off.copy());
        }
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

        if (index < KIT_SLOT_COUNT) {
            if (!this.moveItemStackTo(stack, KIT_SLOT_COUNT, this.slots.size(), true)) {
                return ItemStack.EMPTY;
            }
        } else {
            boolean moved = false;
            if (stack.getItem() instanceof ArmorItem armor) {
                EquipmentSlot eq = armor.getEquipmentSlot();
                int targetArmorIdx = switch (eq) {
                    case FEET -> SLOT_BOOTS;
                    case LEGS -> SLOT_LEGS;
                    case CHEST -> SLOT_CHEST;
                    case HEAD -> SLOT_HELMET;
                    default -> -1;
                };
                if (targetArmorIdx >= 0 && !this.slots.get(targetArmorIdx).hasItem()) {
                    moved = this.moveItemStackTo(stack, targetArmorIdx, targetArmorIdx + 1, false);
                }
            }
            if (!moved && !this.moveItemStackTo(stack, 0, 36, false)) {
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
