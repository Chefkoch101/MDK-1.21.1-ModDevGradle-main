package com.example.breachable;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.event.entity.item.ItemTossEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Server-side authority for the unlimited R6-style Tactical Inventory System:
 * - Supports ANY number of tactical items (no 9-slot limit — future-proofed for 10, 12, 20+ items + Defuser!).
 * - Vanilla hotbar slots 0..7 map directly for zero-latency switching (preserving Primary=0 / Secondary=1).
 * - Vanilla hotbar slot 8 acts as the active staging hand slot for any overflow tactical slots (slot #9, #10, ..., #N),
 *   seamlessly swapping with backing storage in inv.items[9..35] or server overflow stash (if all 36 slots are full).
 * - Ammunition / explosive shells remain strictly hidden in reserve 9..35 (invisible on HUD, readable by TaCZ reload).
 * - Unused slots stay hidden; dynamic slots (like Defuser) appear/disappear cleanly on pickup, plant, or drop.
 */
public final class TacticalInventoryManager {
    public static final int SLOT_PRIMARY = 0;
    public static final int SLOT_SECONDARY = 1;
    public static final int SLOT_UTIL_1 = 2;
    public static final int SLOT_UTIL_2 = 3;
    public static final int SLOT_UTIL_3 = 4;
    public static final int SLOT_UTIL_4 = 5;
    public static final int SLOT_ROLE_1 = 6;
    public static final int SLOT_ROLE_2 = 7;
    public static final int SLOT_DEFUSER = 8;
    public static final int SLOT_DEF_CAMS = 8;
    public static final int SLOT_OVERFLOW_HAND = 8;
    public static final int RESERVE_START = 9;
    public static final int RESERVE_END = 36;

    private static final class VirtualSlot {
        int backingInvSlot; // 0..35 in player.getInventory().items, or -1 if held in overflowStack beyond 36 slots
        final String tag;
        final int accentColor;
        final boolean dynamic;
        @Nullable Item originalItem;
        ItemStack overflowStack;

        VirtualSlot(int backingInvSlot, String tag, int accentColor, boolean dynamic, @Nullable Item originalItem, ItemStack overflowStack) {
            this.backingInvSlot = backingInvSlot;
            this.tag = tag;
            this.accentColor = accentColor;
            this.dynamic = dynamic;
            this.originalItem = originalItem;
            this.overflowStack = overflowStack != null ? overflowStack : ItemStack.EMPTY;
        }

        ItemStack readStack(Inventory inv) {
            if (backingInvSlot >= 0 && backingInvSlot < inv.items.size()) {
                return inv.items.get(backingInvSlot);
            }
            return overflowStack;
        }

        boolean isEmpty(Inventory inv) {
            return readStack(inv).isEmpty();
        }
    }

    private static final class PlayerTacticalState {
        final String side;
        int selectedVirtualIdx = 0;
        final List<VirtualSlot> slots = new ArrayList<>();

        PlayerTacticalState(String side) {
            this.side = side;
        }
    }

    private static final Map<UUID, PlayerTacticalState> PLAYER_STATES = new HashMap<>();

    private TacticalInventoryManager() {}

    public static void clearAll() {
        PLAYER_STATES.clear();
    }

    public static boolean isPlayerInTacticalMode(UUID playerId) {
        return Wave8Config.TACTICAL_INV_ENABLED.get() && PLAYER_STATES.containsKey(playerId);
    }

    /** Returns true for TaCZ ammunition/ammo boxes and Breach Sniper explosive shells (stored in hidden reserve). */
    public static boolean isAmmoOrReserveItem(ItemStack stack) {
        if (stack.isEmpty()) return false;
        if (stack.getItem() instanceof ExplosiveShellItem) return true;
        ResourceLocation id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (id != null) {
            String ns = id.getNamespace();
            String path = id.getPath();
            if ("tacz".equals(ns) && (path.equals("ammo") || path.equals("ammo_box"))) {
                return true;
            }
            if (ns.equals("superbwarfare") && path.contains("ammo")) {
                return true;
            }
        }
        String cls = stack.getItem().getClass().getName();
        return cls.startsWith("com.tacz.") && cls.toLowerCase().contains("ammo");
    }

    /** Inserts an item stack strictly into hidden reserve slots 9..35 (merging stacks first) without touching 0..8. */
    public static boolean placeInHiddenReserve(ServerPlayer player, ItemStack stack) {
        if (stack.isEmpty()) return false;
        Inventory inv = player.getInventory();
        ItemStack remaining = stack.copy();

        for (int i = RESERVE_START; i < RESERVE_END && !remaining.isEmpty(); i++) {
            ItemStack cur = inv.items.get(i);
            if (!cur.isEmpty() && ItemStack.isSameItemSameComponents(cur, remaining)) {
                int max = Math.min(cur.getMaxStackSize(), inv.getMaxStackSize());
                int space = max - cur.getCount();
                if (space > 0) {
                    int move = Math.min(space, remaining.getCount());
                    cur.grow(move);
                    remaining.shrink(move);
                }
            }
        }
        for (int i = RESERVE_START; i < RESERVE_END && !remaining.isEmpty(); i++) {
            if (inv.items.get(i).isEmpty()) {
                int max = Math.min(remaining.getMaxStackSize(), inv.getMaxStackSize());
                int move = Math.min(max, remaining.getCount());
                inv.items.set(i, remaining.split(move));
            }
        }
        return remaining.getCount() < stack.getCount();
    }

    /**
     * Organizes a combatant's freshly applied kit into the unlimited R6 tactical layout:
     * - Keeps Primary (0), Secondary (1), U1..U4 (2..5), and Role R1..R2 (6..7) in native hotbar slots 0..7.
     * - Automatically promotes slot 8, any extra non-ammo utility items from 9..35, and the Defuser into
     *   virtual slots on the custom hotbar (never losing a 10th, 11th, or Nth item!).
     */
    public static void prepareAndActivateForRound(ServerPlayer player, String side, boolean giveDefuser) {
        Inventory inv = player.getInventory();
        boolean tacticalEnabled = Wave8Config.TACTICAL_INV_ENABLED.get();

        // 1. Strip MatchTabletItem during combat rounds if configured
        if (tacticalEnabled && Wave8Config.TACTICAL_INV_HIDE_MATCH_TABLET.get()) {
            for (int i = 0; i < inv.items.size(); i++) {
                if (inv.items.get(i).getItem() instanceof MatchTabletItem) {
                    inv.items.set(i, ItemStack.EMPTY);
                }
            }
            for (int i = 0; i < inv.offhand.size(); i++) {
                if (inv.offhand.get(i).getItem() instanceof MatchTabletItem) {
                    inv.offhand.set(i, ItemStack.EMPTY);
                }
            }
        }

        // 2. Relocate all ammo/shells from hotbar 0..8 cleanly into hidden reserve 9..35
        if (tacticalEnabled) {
            for (int i = 0; i <= SLOT_OVERFLOW_HAND; i++) {
                ItemStack st = inv.items.get(i);
                if (!st.isEmpty() && isAmmoOrReserveItem(st)) {
                    inv.items.set(i, ItemStack.EMPTY);
                    placeInHiddenReserve(player, st);
                }
            }
        }

        // 3. Extract any DefuserItem from anywhere in inventory/offhand so it is placed cleanly at the right end
        ItemStack foundDefuser = ItemStack.EMPTY;
        for (int i = 0; i < inv.items.size(); i++) {
            ItemStack st = inv.items.get(i);
            if (!st.isEmpty() && st.getItem() instanceof DefuserItem) {
                foundDefuser = st.copy();
                inv.items.set(i, ItemStack.EMPTY);
            }
        }
        for (int i = 0; i < inv.offhand.size(); i++) {
            ItemStack st = inv.offhand.get(i);
            if (!st.isEmpty() && st.getItem() instanceof DefuserItem) {
                foundDefuser = st.copy();
                inv.offhand.set(i, ItemStack.EMPTY);
            }
        }

        // 4. Smart role-slot normalization (move barricades / reinforcements / drones / DEF cam controller)
        if (tacticalEnabled) {
            if ("DEF".equals(side)) {
                relocateMatchingItemToRoleSlot(inv, SLOT_ROLE_1, st -> st.getItem() instanceof BarricadeItem b && !b.isArmored());
                relocateMatchingItemToRoleSlot(inv, SLOT_ROLE_2, st -> st.getItem() instanceof ReinforcementItem);
                relocateMatchingItemToRoleSlot(inv, SLOT_DEF_CAMS, st -> st.getItem() instanceof DroneControllerItem);
            } else if ("ATK".equals(side)) {
                relocateMatchingItemToRoleSlot(inv, SLOT_ROLE_1, st -> st.getItem() instanceof ReconDroneItem);
                relocateMatchingItemToRoleSlot(inv, SLOT_ROLE_2, st -> st.getItem() instanceof DroneControllerItem);
            }
        }

        // 5. Optional automatic team base tools when Role slots are empty
        if ("DEF".equals(side) && Wave8Config.TACTICAL_INV_AUTO_DEF_TOOLS.get()) {
            int barCount = Wave8Config.TACTICAL_INV_DEF_BARRICADES.get();
            if (barCount > 0 && inv.items.get(SLOT_ROLE_1).isEmpty() && !hasMatchingItem(inv, st -> st.getItem() instanceof BarricadeItem b && !b.isArmored())) {
                inv.items.set(SLOT_ROLE_1, new ItemStack(Breachable.BARRICADE_ITEM.get(), barCount));
            }
            int reinfCount = Wave8Config.TACTICAL_INV_DEF_REINFORCEMENTS.get();
            if (reinfCount > 0 && inv.items.get(SLOT_ROLE_2).isEmpty() && !hasMatchingItem(inv, st -> st.getItem() instanceof ReinforcementItem)) {
                inv.items.set(SLOT_ROLE_2, new ItemStack(Breachable.REINFORCEMENT_ITEM.get(), reinfCount));
            }
        } else if ("ATK".equals(side) && BreachConfig.MATCH_GIVE_PREP_DRONES.get()) {
            if (inv.items.get(SLOT_ROLE_1).isEmpty() && !hasMatchingItem(inv, st -> st.getItem() instanceof ReconDroneItem)) {
                inv.items.set(SLOT_ROLE_1, new ItemStack(Breachable.RECON_DRONE_ITEM.get(), 1));
            }
            if (inv.items.get(SLOT_ROLE_2).isEmpty() && !hasMatchingItem(inv, st -> st.getItem() instanceof DroneControllerItem)) {
                inv.items.set(SLOT_ROLE_2, new ItemStack(Breachable.DRONE_CONTROLLER_ITEM.get(), 1));
            }
        }

        // 5b. Dedicated Defense Cam Controller in Slot 8 (never wastes a utility slot!)
        if ("DEF".equals(side) && Wave8Config.TACTICAL_INV_AUTO_DEF_CAM_CONTROLLER.get()) {
            if (inv.items.get(SLOT_DEF_CAMS).isEmpty()
                    && !hasMatchingItem(inv, st -> st.getItem() instanceof DroneControllerItem)) {
                inv.items.set(SLOT_DEF_CAMS, new ItemStack(Breachable.DRONE_CONTROLLER_ITEM.get(), 1));
            }
        }

        // 6. Prepare Defuser stack if player is carrier
        if (giveDefuser && foundDefuser.isEmpty()) {
            foundDefuser = new ItemStack(Breachable.DEFUSER_ITEM.get());
        }

        if (!tacticalEnabled) {
            if (!foundDefuser.isEmpty()) {
                if (inv.items.get(SLOT_DEFUSER).isEmpty()) inv.items.set(SLOT_DEFUSER, foundDefuser);
                else inv.add(foundDefuser);
            }
            deactivateForPlayer(player);
            inv.setChanged();
            player.inventoryMenu.broadcastFullState();
            return;
        }

        // 7. Build the ordered unlimited VirtualSlot list!
        //    Order: PRI (0) -> SEC (1) -> U1..U4 (2..5) -> Extra Utilities (U5..Un from slot 8 on ATK & 9..35) -> R1 (6) -> R2 (7) -> DEF CAM (8 on DEF) -> DEFUSER (dynamic)
        PlayerTacticalState state = new PlayerTacticalState(side);
        Set<Integer> claimed = new HashSet<>();

        // 7a. Primary (0), Secondary (1), Utility U1..U4 (2..5)
        for (int s = SLOT_PRIMARY; s <= SLOT_UTIL_4; s++) {
            ItemStack st = inv.items.get(s);
            if (!st.isEmpty()) {
                state.slots.add(new VirtualSlot(s, baseTagForSlot(s, side), accentColorForSlot(s, side), false, st.getItem(), ItemStack.EMPTY));
                claimed.add(s);
            }
        }

        // 7b. Extra non-ammo utilities (any non-defuser item in slot 8 on ATK + any non-ammo items in 9..35)
        int extraUtilNum = 5;
        if (!"DEF".equals(side)) {
            ItemStack st8 = inv.items.get(SLOT_OVERFLOW_HAND);
            if (!st8.isEmpty() && !isAmmoOrReserveItem(st8) && !(st8.getItem() instanceof MatchTabletItem)) {
                state.slots.add(new VirtualSlot(SLOT_OVERFLOW_HAND, "U" + (extraUtilNum++), 0xFF44DD99, false, st8.getItem(), ItemStack.EMPTY));
                claimed.add(SLOT_OVERFLOW_HAND);
            }
        }
        for (int i = RESERVE_START; i < RESERVE_END; i++) {
            ItemStack st = inv.items.get(i);
            if (st.isEmpty() || isAmmoOrReserveItem(st) || st.getItem() instanceof MatchTabletItem) continue;
            state.slots.add(new VirtualSlot(i, "U" + (extraUtilNum++), 0xFF44DD99, false, st.getItem(), ItemStack.EMPTY));
            claimed.add(i);
        }

        // 7c. Role tools R1 (6) & R2 (7)
        for (int s = SLOT_ROLE_1; s <= SLOT_ROLE_2; s++) {
            ItemStack st = inv.items.get(s);
            if (!st.isEmpty()) {
                state.slots.add(new VirtualSlot(s, baseTagForSlot(s, side), accentColorForSlot(s, side), false, st.getItem(), ItemStack.EMPTY));
                claimed.add(s);
            }
        }

        // 7d. Defense Cam Controller slot (slot 8 on DEF)
        if ("DEF".equals(side)) {
            ItemStack st8 = inv.items.get(SLOT_DEF_CAMS);
            if (!st8.isEmpty()) {
                state.slots.add(new VirtualSlot(SLOT_DEF_CAMS, "CAM", 0xFF33DDFF, false, st8.getItem(), ItemStack.EMPTY));
                claimed.add(SLOT_DEF_CAMS);
            }
        }

        // 7e. Dynamic Defuser slot at the far right (uses slot 8 if unclaimed, else free slot in 9..35, else infinite stash!)
        if (!foundDefuser.isEmpty()) {
            int defBacking = -1;
            ItemStack defOverflow = ItemStack.EMPTY;
            if (!claimed.contains(SLOT_OVERFLOW_HAND) && inv.items.get(SLOT_OVERFLOW_HAND).isEmpty()) {
                inv.items.set(SLOT_OVERFLOW_HAND, foundDefuser);
                defBacking = SLOT_OVERFLOW_HAND;
                claimed.add(SLOT_OVERFLOW_HAND);
            } else {
                int freeRes = findFreeReserveSlot(inv, claimed);
                if (freeRes >= 0) {
                    inv.items.set(freeRes, foundDefuser);
                    defBacking = freeRes;
                    claimed.add(freeRes);
                } else {
                    defBacking = -1;
                    defOverflow = foundDefuser;
                }
            }
            state.slots.add(new VirtualSlot(defBacking, "DEF", 0xFFFFDD22, true, foundDefuser.getItem(), defOverflow));
        }

        // 8. Select first non-empty virtual slot cleanly
        int initVIdx = findFirstNonEmptyVirtualIdx(state, inv);
        state.selectedVirtualIdx = Math.max(0, initVIdx);
        if (!state.slots.isEmpty()) {
            VirtualSlot initSlot = state.slots.get(state.selectedVirtualIdx);
            if (initSlot.backingInvSlot >= 0 && initSlot.backingInvSlot <= SLOT_OVERFLOW_HAND) {
                inv.selected = initSlot.backingInvSlot;
            } else {
                stageVirtualSlotIntoHandSlot8(player, state, state.selectedVirtualIdx);
                inv.selected = SLOT_OVERFLOW_HAND;
            }
        } else {
            inv.selected = 0;
        }

        PLAYER_STATES.put(player.getUUID(), state);
        inv.setChanged();
        player.inventoryMenu.broadcastFullState();
        sendSync(player, state);
    }

    /** Handles Client -> Server selection of ANY virtual slot index (0..N-1), staging overflow slots into hand slot 8 seamlessly. */
    public static void handleSelectVirtualSlot(ServerPlayer player, int requestedVirtualIdx) {
        UUID id = player.getUUID();
        PlayerTacticalState state = PLAYER_STATES.get(id);
        if (state == null || !Wave8Config.TACTICAL_INV_ENABLED.get()) return;
        if (!player.isAlive() || player.isSpectator() || player.getAbilities().instabuild) return;
        if (state.slots.isEmpty()) return;

        int vIdx = Math.max(0, Math.min(requestedVirtualIdx, state.slots.size() - 1));
        VirtualSlot target = state.slots.get(vIdx);
        Inventory inv = player.getInventory();

        if (target.backingInvSlot >= 0 && target.backingInvSlot <= SLOT_OVERFLOW_HAND) {
            state.selectedVirtualIdx = vIdx;
            inv.selected = target.backingInvSlot;
            sendSync(player, state);
            return;
        }

        // Overflow slot (backingInvSlot >= 9 or -1): stage cleanly into Vanilla hotbar slot 8!
        stageVirtualSlotIntoHandSlot8(player, state, vIdx);
        state.selectedVirtualIdx = vIdx;
        inv.selected = SLOT_OVERFLOW_HAND;

        inv.setChanged();
        player.inventoryMenu.broadcastFullState();
        sendSync(player, state);
    }

    /**
     * Atomically swaps target virtual slot's ItemStack into Vanilla hotbar slot 8,
     * moving any previous occupant of slot 8 back into target's backing slot (or a free reserve slot / overflow stash).
     * Guarantees ZERO item loss and ZERO duplication.
     */
    private static void stageVirtualSlotIntoHandSlot8(ServerPlayer player, PlayerTacticalState state, int targetVirtualIdx) {
        VirtualSlot target = state.slots.get(targetVirtualIdx);
        if (target.backingInvSlot == SLOT_OVERFLOW_HAND) return;

        Inventory inv = player.getInventory();
        VirtualSlot occupant = findSlotByBackingIndex(state, SLOT_OVERFLOW_HAND);
        ItemStack stackIn8 = inv.items.get(SLOT_OVERFLOW_HAND).copy();
        ItemStack targetStack = target.readStack(inv).copy();

        int oldTargetBacking = target.backingInvSlot;
        if (oldTargetBacking >= RESERVE_START && oldTargetBacking < inv.items.size()) {
            // Simple atomic swap between inv[8] and inv[oldTargetBacking]
            inv.items.set(oldTargetBacking, stackIn8);
            if (occupant != null) {
                occupant.backingInvSlot = oldTargetBacking;
                occupant.overflowStack = ItemStack.EMPTY;
            }
        } else {
            // Target was stored in infinite server overflowStack (backingInvSlot == -1)
            target.overflowStack = ItemStack.EMPTY;
            if (occupant != null) {
                Set<Integer> claimed = collectClaimedSlots(state);
                int freeRes = findFreeReserveSlot(inv, claimed);
                if (freeRes >= 0) {
                    inv.items.set(freeRes, stackIn8);
                    occupant.backingInvSlot = freeRes;
                    occupant.overflowStack = ItemStack.EMPTY;
                } else {
                    occupant.backingInvSlot = -1;
                    occupant.overflowStack = stackIn8;
                }
            } else if (!stackIn8.isEmpty()) {
                placeInHiddenReserve(player, stackIn8);
            }
        }

        inv.items.set(SLOT_OVERFLOW_HAND, targetStack);
        target.backingInvSlot = SLOT_OVERFLOW_HAND;
    }

    public static void deactivateForPlayer(ServerPlayer player) {
        UUID id = player.getUUID();
        PlayerTacticalState removed = PLAYER_STATES.remove(id);
        if (removed != null || !Wave8Config.TACTICAL_INV_ENABLED.get()) {
            PacketDistributor.sendToPlayer(player, TacticalInvSyncPayload.inactive());
        }
    }

    public static void deactivateAll(MinecraftServer server) {
        if (PLAYER_STATES.isEmpty()) return;
        PLAYER_STATES.clear();
        TacticalInvSyncPayload off = TacticalInvSyncPayload.inactive();
        for (ServerPlayer sp : server.getPlayerList().getPlayers()) {
            PacketDistributor.sendToPlayer(sp, off);
        }
    }

    public static void syncOnLogin(ServerPlayer player) {
        UUID id = player.getUUID();
        PlayerTacticalState state = PLAYER_STATES.get(id);
        if (Wave8Config.TACTICAL_INV_ENABLED.get()
                && state != null
                && MatchManager.isPlayerAliveInRound(id)) {
            sendSync(player, state);
        } else {
            PLAYER_STATES.remove(id);
            PacketDistributor.sendToPlayer(player, TacticalInvSyncPayload.inactive());
        }
    }

    public static void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        PLAYER_STATES.remove(event.getEntity().getUUID());
    }

    /**
     * Server-side anti-drop during active rounds:
     * Blocks tossing weapons/gadgets, while optionally allowing ATK players to drop the Defuser for teammates!
     */
    public static void onItemToss(ItemTossEvent event) {
        Player rawPlayer = event.getPlayer();
        if (!(rawPlayer instanceof ServerPlayer player)) return;
        if (player.getAbilities().instabuild) return;
        PlayerTacticalState state = PLAYER_STATES.get(player.getUUID());
        if (state == null || !Wave8Config.TACTICAL_INV_ENABLED.get()) return;
        if (!Wave8Config.TACTICAL_INV_BLOCK_DROP.get()) return;

        ItemEntity droppedEnt = event.getEntity();
        ItemStack stack = droppedEnt.getItem();
        if (stack.isEmpty()) return;

        if (stack.getItem() instanceof DefuserItem && Wave8Config.TACTICAL_INV_ALLOW_DROP_DEFUSER.get()) {
            droppedEnt.setGlowingTag(true);
            ServerLevel level = player.serverLevel();
            level.getServer().getPlayerList().broadcastSystemMessage(
                    Component.translatable("msg.breachable.defuser_dropped"), false
            );
            return;
        }

        // Cancel toss & cleanly return item to its exact tactical slot!
        event.setCanceled(true);
        Inventory inv = player.getInventory();
        int sel = inv.selected;
        if (sel >= 0 && sel <= SLOT_OVERFLOW_HAND && inv.items.get(sel).isEmpty()) {
            inv.items.set(sel, stack.copy());
        } else if (isAmmoOrReserveItem(stack)) {
            placeInHiddenReserve(player, stack);
        } else {
            // Try matching an empty VirtualSlot with the same item type
            boolean placed = false;
            for (VirtualSlot vs : state.slots) {
                if (vs.backingInvSlot >= 0 && inv.items.get(vs.backingInvSlot).isEmpty() && vs.originalItem == stack.getItem()) {
                    inv.items.set(vs.backingInvSlot, stack.copy());
                    placed = true;
                    break;
                }
            }
            if (!placed && !placeInHiddenReserve(player, stack.copy())) {
                inv.add(stack.copy());
            }
        }
        inv.setChanged();
        player.inventoryMenu.broadcastFullState();
    }

    /**
     * Continuously maintains the unlimited tactical inventory during rounds:
     * - Routes any stray ammo out of 0..8 into hidden reserve 9..35
     * - Dynamically attaches picked-up Defusers or recovered gadgets (Pest Bots, Sticky Cams, etc.)
     * - Removes depleted dynamic slots (e.g. Defuser after planting or dropping)
     * - Keeps inv.selected and selectedVirtualIdx cleanly synchronized
     */
    public static void onPlayerTickPost(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        UUID id = player.getUUID();
        PlayerTacticalState state = PLAYER_STATES.get(id);
        if (state == null || !Wave8Config.TACTICAL_INV_ENABLED.get()) return;
        if (player.getAbilities().instabuild || player.isSpectator() || !player.isAlive()) return;

        Inventory inv = player.getInventory();
        boolean invChanged = false;
        boolean syncNeeded = false;

        // 1. Keep ammo/shells strictly out of hotbar 0..8
        for (int i = 0; i <= SLOT_OVERFLOW_HAND; i++) {
            ItemStack st = inv.items.get(i);
            if (!st.isEmpty() && isAmmoOrReserveItem(st)) {
                inv.items.set(i, ItemStack.EMPTY);
                placeInHiddenReserve(player, st);
                invChanged = true;
            }
        }

        // 2. Pull any DefuserItem out of offhand cleanly into main inventory so it gets its dynamic DEF slot
        for (int i = 0; i < inv.offhand.size(); i++) {
            ItemStack st = inv.offhand.get(i);
            if (!st.isEmpty() && st.getItem() instanceof DefuserItem) {
                inv.offhand.set(i, ItemStack.EMPTY);
                invChanged = true;
                attachDefuserStack(player, state, st.copy());
                syncNeeded = true;
            }
        }

        // 3. Detect any newly acquired untracked non-ammo items in inv.items[0..35]
        Set<Integer> claimed = collectClaimedSlots(state);
        for (int k = 0; k < inv.items.size(); k++) {
            if (claimed.contains(k)) continue;
            ItemStack st = inv.items.get(k);
            if (st.isEmpty() || isAmmoOrReserveItem(st) || st.getItem() instanceof MatchTabletItem) continue;

            if (st.getItem() instanceof DefuserItem) {
                VirtualSlot existingDef = findDefuserSlot(state);
                if (existingDef != null && !existingDef.isEmpty(inv)) {
                    // Already carrying a Defuser -> drop duplicate cleanly
                    inv.items.set(k, ItemStack.EMPTY);
                    invChanged = true;
                } else if (existingDef != null) {
                    existingDef.backingInvSlot = k;
                    existingDef.overflowStack = ItemStack.EMPTY;
                    claimed.add(k);
                    syncNeeded = true;
                } else {
                    state.slots.add(new VirtualSlot(k, "DEF", 0xFFFFDD22, true, st.getItem(), ItemStack.EMPTY));
                    claimed.add(k);
                    syncNeeded = true;
                }
                continue;
            }

            // Non-defuser gadget picked up (e.g. Pest Bot, Sticky Cam, Snap Trap, or newly given item):
            // First try returning it into its original empty VirtualSlot so the hotbar stays super tidy!
            VirtualSlot matchingEmpty = null;
            for (VirtualSlot vs : state.slots) {
                if (!vs.dynamic && vs.isEmpty(inv) && vs.originalItem == st.getItem()) {
                    matchingEmpty = vs;
                    break;
                }
            }
            if (matchingEmpty != null) {
                if (matchingEmpty.backingInvSlot >= 0) {
                    inv.items.set(matchingEmpty.backingInvSlot, st.copy());
                    inv.items.set(k, ItemStack.EMPTY);
                    invChanged = true;
                } else {
                    matchingEmpty.backingInvSlot = k;
                    matchingEmpty.overflowStack = ItemStack.EMPTY;
                    claimed.add(k);
                    syncNeeded = true;
                }
            } else {
                // Brand-new item mid-round: append as dynamic utility slot (keeping DEF always rightmost!)
                String tag = nextExtraUtilityTag(state);
                VirtualSlot added = new VirtualSlot(k, tag, 0xFF44DD99, true, st.getItem(), ItemStack.EMPTY);
                insertBeforeDefuser(state, added);
                claimed.add(k);
                syncNeeded = true;
            }
        }

        // 4. Prune depleted dynamic slots (e.g. Defuser right after planting or dropping)
        Iterator<VirtualSlot> it = state.slots.iterator();
        while (it.hasNext()) {
            VirtualSlot vs = it.next();
            if (vs.dynamic && vs.isEmpty(inv)) {
                it.remove();
                syncNeeded = true;
            }
        }

        // 5. Keep inv.selected and state.selectedVirtualIdx aligned cleanly
        if (!state.slots.isEmpty()) {
            int curSel = inv.selected;
            int ownerVIdx = findVirtualIdxByBacking(state, curSel);
            if (ownerVIdx >= 0) {
                if (ownerVIdx != state.selectedVirtualIdx) {
                    state.selectedVirtualIdx = ownerVIdx;
                    syncNeeded = true;
                }
            } else {
                // Player's current Vanilla slot is no longer a valid tactical slot -> snap to first non-empty!
                int fallback = findFirstNonEmptyVirtualIdx(state, inv);
                state.selectedVirtualIdx = fallback;
                VirtualSlot fb = state.slots.get(fallback);
                if (fb.backingInvSlot >= 0 && fb.backingInvSlot <= SLOT_OVERFLOW_HAND) {
                    inv.selected = fb.backingInvSlot;
                } else {
                    stageVirtualSlotIntoHandSlot8(player, state, fallback);
                    inv.selected = SLOT_OVERFLOW_HAND;
                }
                invChanged = true;
                syncNeeded = true;
            }
        }

        if (invChanged) {
            inv.setChanged();
            player.inventoryMenu.broadcastFullState();
        }
        if (syncNeeded) {
            sendSync(player, state);
        }
    }

    private static void attachDefuserStack(ServerPlayer player, PlayerTacticalState state, ItemStack defStack) {
        Inventory inv = player.getInventory();
        VirtualSlot existing = findDefuserSlot(state);
        if (existing != null && !existing.isEmpty(inv)) return;

        Set<Integer> claimed = collectClaimedSlots(state);
        int backing = -1;
        ItemStack overflow = ItemStack.EMPTY;
        if (!claimed.contains(SLOT_OVERFLOW_HAND) && inv.items.get(SLOT_OVERFLOW_HAND).isEmpty()) {
            inv.items.set(SLOT_OVERFLOW_HAND, defStack);
            backing = SLOT_OVERFLOW_HAND;
        } else {
            int freeRes = findFreeReserveSlot(inv, claimed);
            if (freeRes >= 0) {
                inv.items.set(freeRes, defStack);
                backing = freeRes;
            } else {
                overflow = defStack;
            }
        }
        if (existing != null) {
            existing.backingInvSlot = backing;
            existing.overflowStack = overflow;
        } else {
            state.slots.add(new VirtualSlot(backing, "DEF", 0xFFFFDD22, true, defStack.getItem(), overflow));
        }
    }

    private static void sendSync(ServerPlayer player, PlayerTacticalState state) {
        List<TacticalInvSyncPayload.SlotEntry> entries = new ArrayList<>(state.slots.size());
        for (VirtualSlot vs : state.slots) {
            entries.add(new TacticalInvSyncPayload.SlotEntry(
                    vs.backingInvSlot,
                    vs.tag,
                    vs.accentColor,
                    vs.dynamic,
                    vs.backingInvSlot < 0 ? vs.overflowStack.copy() : ItemStack.EMPTY
            ));
        }
        int clampedSel = state.slots.isEmpty() ? 0 : Math.max(0, Math.min(state.selectedVirtualIdx, state.slots.size() - 1));
        PacketDistributor.sendToPlayer(player, new TacticalInvSyncPayload(true, state.side, clampedSel, entries));
    }

    @Nullable
    private static VirtualSlot findSlotByBackingIndex(PlayerTacticalState state, int backingSlot) {
        for (VirtualSlot vs : state.slots) {
            if (vs.backingInvSlot == backingSlot) return vs;
        }
        return null;
    }

    private static int findVirtualIdxByBacking(PlayerTacticalState state, int backingSlot) {
        for (int i = 0; i < state.slots.size(); i++) {
            if (state.slots.get(i).backingInvSlot == backingSlot) return i;
        }
        return -1;
    }

    @Nullable
    private static VirtualSlot findDefuserSlot(PlayerTacticalState state) {
        for (VirtualSlot vs : state.slots) {
            if ("DEF".equals(vs.tag) && vs.dynamic) return vs;
        }
        return null;
    }

    private static void insertBeforeDefuser(PlayerTacticalState state, VirtualSlot added) {
        for (int i = 0; i < state.slots.size(); i++) {
            if ("DEF".equals(state.slots.get(i).tag) && state.slots.get(i).dynamic) {
                state.slots.add(i, added);
                return;
            }
        }
        state.slots.add(added);
    }

    private static String nextExtraUtilityTag(PlayerTacticalState state) {
        int maxU = 4;
        for (VirtualSlot vs : state.slots) {
            if (vs.tag.startsWith("U") && vs.tag.length() >= 2) {
                try {
                    maxU = Math.max(maxU, Integer.parseInt(vs.tag.substring(1)));
                } catch (NumberFormatException ignored) {}
            }
        }
        return "U" + (maxU + 1);
    }

    private static Set<Integer> collectClaimedSlots(PlayerTacticalState state) {
        Set<Integer> set = new HashSet<>();
        for (VirtualSlot vs : state.slots) {
            if (vs.backingInvSlot >= 0) set.add(vs.backingInvSlot);
        }
        return set;
    }

    private static int findFreeReserveSlot(Inventory inv, Set<Integer> claimed) {
        for (int i = RESERVE_START; i < RESERVE_END; i++) {
            if (!claimed.contains(i) && inv.items.get(i).isEmpty()) return i;
        }
        return -1;
    }

    private static int findFirstNonEmptyVirtualIdx(PlayerTacticalState state, Inventory inv) {
        for (int i = 0; i < state.slots.size(); i++) {
            if (!state.slots.get(i).isEmpty(inv)) return i;
        }
        return 0;
    }

    private static String baseTagForSlot(int slot, String team) {
        return switch (slot) {
            case SLOT_PRIMARY -> "PRI";
            case SLOT_SECONDARY -> "SEC";
            case SLOT_UTIL_1 -> "U1";
            case SLOT_UTIL_2 -> "U2";
            case SLOT_UTIL_3 -> "U3";
            case SLOT_UTIL_4 -> "U4";
            case SLOT_ROLE_1 -> "ATK".equals(team) ? "DRN" : ("DEF".equals(team) ? "BAR" : "R1");
            case SLOT_ROLE_2 -> "ATK".equals(team) ? "CAM" : ("DEF".equals(team) ? "RNF" : "R2");
            case SLOT_DEF_CAMS -> "DEF".equals(team) ? "CAM" : "DEF";
            default -> "U+";
        };
    }

    private static int accentColorForSlot(int slot, String team) {
        return switch (slot) {
            case SLOT_PRIMARY -> 0xFFFFAA22;
            case SLOT_SECONDARY -> 0xFF33CCFF;
            case SLOT_UTIL_1, SLOT_UTIL_2, SLOT_UTIL_3, SLOT_UTIL_4 -> 0xFF44DD99;
            case SLOT_ROLE_1, SLOT_ROLE_2 -> "ATK".equals(team) ? 0xFFFF8833 : 0xFF5599FF;
            case SLOT_DEF_CAMS -> "DEF".equals(team) ? 0xFF33DDFF : 0xFFFFDD22;
            default -> 0xFF44DD99;
        };
    }

    private static boolean hasMatchingItem(Inventory inv, java.util.function.Predicate<ItemStack> pred) {
        for (int i = 0; i < inv.items.size(); i++) {
            ItemStack st = inv.items.get(i);
            if (!st.isEmpty() && pred.test(st)) return true;
        }
        return false;
    }

    private static void relocateMatchingItemToRoleSlot(
            Inventory inv,
            int targetRoleSlot,
            java.util.function.Predicate<ItemStack> pred
    ) {
        if (!inv.items.get(targetRoleSlot).isEmpty()) return;
        for (int i = SLOT_UTIL_1; i <= SLOT_ROLE_2; i++) {
            if (i == targetRoleSlot) continue;
            ItemStack st = inv.items.get(i);
            if (!st.isEmpty() && pred.test(st)) {
                inv.items.set(targetRoleSlot, st.copy());
                inv.items.set(i, ItemStack.EMPTY);
                return;
            }
        }
    }
}
