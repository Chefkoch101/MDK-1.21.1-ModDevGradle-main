package com.example.breachable;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import net.neoforged.neoforge.client.settings.KeyConflictContext;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;

/**
 * Client-side Unlimited R6 Tactical Inventory HUD & Input Controller:
 * - Renders ONLY the operator's active slots (theoretically unlimited count — 10, 12, 20+ slots supported cleanly!)
 * - Maps keys 1..9 to slots 1..9, key [0] to slot 10, key [F] to instant Defuser toggle, and mouse wheel across ALL slots
 * - Blocks default E Inventory Screen & F Offhand Swap during active combat rounds
 * - Auto-wraps into neat rows if an operator ever carries > 12 active slots simultaneously
 */
@EventBusSubscriber(modid = Breachable.MOD_ID, bus = EventBusSubscriber.Bus.GAME, value = Dist.CLIENT)
public final class TacticalInventoryClient {
    public static final KeyMapping KEY_MATCH_MENU = new KeyMapping(
            "key.breachable.match_menu",
            KeyConflictContext.IN_GAME,
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_M,
            "key.categories.breachable"
    );

    public static final KeyMapping KEY_SLOT_10 = new KeyMapping(
            "key.breachable.tactical_slot_10",
            KeyConflictContext.IN_GAME,
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_0,
            "key.categories.breachable"
    );

    public static final KeyMapping KEY_DEFUSER_SLOT = new KeyMapping(
            "key.breachable.tactical_defuser",
            KeyConflictContext.IN_GAME,
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_F,
            "key.categories.breachable"
    );

    private static int clientSelectedVirtualIdx = 0;
    private static int lastNonDefuserVirtualIdx = 0;
    private static long lastAppliedRevision = -1L;
    private static long pendingSwitchUntilMs = 0L;
    private static long lastSlotSwitchMs = 0L;

    private TacticalInventoryClient() {}

    @EventBusSubscriber(modid = Breachable.MOD_ID, bus = EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
    public static final class ModEvents {
        private ModEvents() {}

        @SubscribeEvent
        public static void onRegisterKeyMappings(RegisterKeyMappingsEvent event) {
            event.register(KEY_MATCH_MENU);
            event.register(KEY_SLOT_10);
            event.register(KEY_DEFUSER_SLOT);
        }
    }

    public static boolean isTacticalModeActive(Minecraft mc) {
        if (!Wave8Config.TACTICAL_INV_ENABLED.get()) return false;
        if (!TacticalInvClientState.isActive()) return false;
        LocalPlayer player = mc.player;
        if (player == null || player.isSpectator() || player.getAbilities().instabuild) return false;
        if (DroneClientController.isLocalPiloting()) return false;
        return true;
    }

    private static ItemStack resolveSlotStack(LocalPlayer player, TacticalInvSyncPayload.SlotEntry entry) {
        int b = entry.backingInvSlot();
        if (b >= 0 && b < player.getInventory().items.size()) {
            return player.getInventory().getItem(b);
        }
        return entry.overflowStack();
    }

    private static void selectVirtualSlot(LocalPlayer player, List<TacticalInvSyncPayload.SlotEntry> slots, int vIdx) {
        if (slots.isEmpty()) return;
        int clamped = Mth.clamp(vIdx, 0, slots.size() - 1);
        TacticalInvSyncPayload.SlotEntry target = slots.get(clamped);

        if (!"DEF".equals(target.tag())) {
            lastNonDefuserVirtualIdx = clamped;
        }
        clientSelectedVirtualIdx = clamped;
        long now = System.currentTimeMillis();
        pendingSwitchUntilMs = now + 420L;
        lastSlotSwitchMs = now;

        // Immediately snap Vanilla local hotbar index for instant 0ms feel
        int backing = target.backingInvSlot();
        if (backing >= 0 && backing <= TacticalInventoryManager.SLOT_OVERFLOW_HAND) {
            player.getInventory().selected = backing;
        } else {
            player.getInventory().selected = TacticalInventoryManager.SLOT_OVERFLOW_HAND;
        }

        PacketDistributor.sendToServer(new TacticalInvSelectPayload(clamped));
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onClientTickPre(ClientTickEvent.Pre event) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null) return;

        // Rebindable [M] Match Menu hotkey (works in Lobby, Choosing, and Rounds when no screen is open)
        if (mc.screen == null) {
            boolean openPressed = false;
            while (KEY_MATCH_MENU.consumeClick()) {
                openPressed = true;
            }
            if (openPressed) {
                PacketDistributor.sendToServer(new MatchActionPayload("OPEN_MENU", "", ""));
                return;
            }
        } else {
            while (KEY_MATCH_MENU.consumeClick()) {}
        }

        if (!isTacticalModeActive(mc) || mc.screen != null) {
            while (KEY_SLOT_10.consumeClick()) {}
            while (KEY_DEFUSER_SLOT.consumeClick()) {}
            return;
        }

        // 1. Block default E Inventory Screen during combat rounds
        if (Wave8Config.TACTICAL_INV_BLOCK_INVENTORY.get()) {
            while (mc.options.keyInventory.consumeClick()) {}
            KeyMapping.set(mc.options.keyInventory.getKey(), false);
        }

        // Consume our Defuser hotkey click BEFORE suppressing Vanilla F offhand swap so shared [F] always fires cleanly
        boolean defuserPressed = false;
        while (KEY_DEFUSER_SLOT.consumeClick()) {
            defuserPressed = true;
        }

        // 2. Block F Offhand Swap during combat rounds
        if (Wave8Config.TACTICAL_INV_BLOCK_OFFHAND_SWAP.get()) {
            while (mc.options.keySwapOffhand.consumeClick()) {}
            KeyMapping.set(mc.options.keySwapOffhand.getKey(), false);
        }

        List<TacticalInvSyncPayload.SlotEntry> slots = TacticalInvClientState.getSlots();
        if (slots.isEmpty()) return;

        long now = System.currentTimeMillis();
        long rev = TacticalInvClientState.getRevision();
        if (rev != lastAppliedRevision) {
            lastAppliedRevision = rev;
            int srvSel = Mth.clamp(TacticalInvClientState.getServerSelectedVirtualIndex(), 0, slots.size() - 1);
            if (srvSel == clientSelectedVirtualIdx) {
                // Server confirmed our switch -> release grace lock immediately
                pendingSwitchUntilMs = 0L;
            } else if (now >= pendingSwitchUntilMs || clientSelectedVirtualIdx >= slots.size()) {
                clientSelectedVirtualIdx = srvSel;
                int backing = slots.get(srvSel).backingInvSlot();
                if (backing >= 0 && backing <= TacticalInventoryManager.SLOT_OVERFLOW_HAND) {
                    player.getInventory().selected = backing;
                }
            }
        }

        // 3. Remap number keys 1..9 cleanly to visible virtual slots 0..8
        for (int k = 0; k < mc.options.keyHotbarSlots.length; k++) {
            boolean pressed = false;
            while (mc.options.keyHotbarSlots[k].consumeClick()) {
                pressed = true;
            }
            if (pressed && k < slots.size()) {
                selectVirtualSlot(player, slots, k);
            }
        }

        // 3b. Key [0] selects virtual slot #10 (index 9) directly
        boolean slot10Pressed = false;
        while (KEY_SLOT_10.consumeClick()) {
            slot10Pressed = true;
        }
        if (slot10Pressed && slots.size() > 9) {
            selectVirtualSlot(player, slots, 9);
        }

        // 3c. Key [F] instantly equips the Defuser (or toggles back to previous weapon!)
        if (defuserPressed) {
            int defIdx = findDefuserVirtualIdx(slots);
            if (defIdx >= 0) {
                if (clientSelectedVirtualIdx == defIdx) {
                    int back = Mth.clamp(lastNonDefuserVirtualIdx, 0, slots.size() - 1);
                    if (back == defIdx && slots.size() > 1) back = 0;
                    selectVirtualSlot(player, slots, back);
                } else {
                    selectVirtualSlot(player, slots, defIdx);
                }
            }
        }

        // 4. Keep local selection aligned with server-side switches (e.g. Deimos switching to secondary)
        clientSelectedVirtualIdx = Mth.clamp(clientSelectedVirtualIdx, 0, slots.size() - 1);
        if (now >= pendingSwitchUntilMs) {
            int curVanilla = player.getInventory().selected;
            int matchedVIdx = findVirtualIdxByBacking(slots, curVanilla);
            if (matchedVIdx >= 0 && matchedVIdx != clientSelectedVirtualIdx) {
                clientSelectedVirtualIdx = matchedVIdx;
                lastSlotSwitchMs = now;
            } else if (matchedVIdx < 0) {
                int fallback = findFirstNonEmptyVirtualIdx(player, slots);
                selectVirtualSlot(player, slots, fallback);
            }
        }
    }

    @SubscribeEvent
    public static void onClientTickPost(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (!isTacticalModeActive(mc)) return;
        if (Wave8Config.TACTICAL_INV_BLOCK_INVENTORY.get() && mc.screen instanceof InventoryScreen) {
            mc.setScreen(null);
        }
    }

    /** Smoothly scrolls across ALL non-empty virtual tactical slots (works identically for 5, 10, or 25 slots!). */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onMouseScroll(InputEvent.MouseScrollingEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen != null || !isTacticalModeActive(mc)) return;
        LocalPlayer player = mc.player;
        if (player == null) return;

        double dy = event.getScrollDeltaY();
        if (Math.abs(dy) < 0.01) return;

        event.setCanceled(true);
        List<TacticalInvSyncPayload.SlotEntry> slots = TacticalInvClientState.getSlots();
        if (slots.isEmpty()) return;

        List<Integer> selectable = new ArrayList<>(slots.size());
        for (int i = 0; i < slots.size(); i++) {
            if (!resolveSlotStack(player, slots.get(i)).isEmpty()) {
                selectable.add(i);
            }
        }
        if (selectable.isEmpty()) {
            for (int i = 0; i < slots.size(); i++) selectable.add(i);
        }

        int curPos = selectable.indexOf(clientSelectedVirtualIdx);
        int dir = dy > 0 ? -1 : 1;
        int nextPos = curPos < 0 ? 0 : Math.floorMod(curPos + dir, selectable.size());
        selectVirtualSlot(player, slots, selectable.get(nextPos));
    }

    private static boolean isExternalHealthModLoaded() {
        ModList modList = ModList.get();
        for (String id : Wave8Config.TACTICAL_INV_HEALTH_MOD_IDS.get()) {
            if (id != null && !id.isBlank() && modList.isLoaded(id.trim())) {
                return true;
            }
        }
        return false;
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onRenderGuiLayerPre(RenderGuiLayerEvent.Pre event) {
        Minecraft mc = Minecraft.getInstance();
        if (!isTacticalModeActive(mc)) return;

        ResourceLocation name = event.getName();
        if (name.equals(VanillaGuiLayers.HOTBAR) || name.equals(VanillaGuiLayers.SELECTED_ITEM_NAME)) {
            event.setCanceled(true);
            return;
        }

        if (!Wave8Config.TACTICAL_INV_HIDE_VANILLA_STATUS.get()) return;

        if (name.equals(VanillaGuiLayers.PLAYER_HEALTH)
                || name.equals(VanillaGuiLayers.ARMOR_LEVEL)
                || name.equals(VanillaGuiLayers.FOOD_LEVEL)
                || name.equals(VanillaGuiLayers.EXPERIENCE_BAR)
                || name.equals(VanillaGuiLayers.EXPERIENCE_LEVEL)
                || name.equals(VanillaGuiLayers.AIR_LEVEL)
                || name.equals(VanillaGuiLayers.VEHICLE_HEALTH)
                || name.equals(VanillaGuiLayers.JUMP_METER)) {
            event.setCanceled(true);
            return;
        }

        String ns = name.getNamespace();
        if ("overflowingbars".equals(ns) || "appleskin".equals(ns)) {
            event.setCanceled(true);
            return;
        }
        String path = name.getPath();
        if (path.contains("toughness") && !"medsystem".equals(ns) && !"firstaid".equals(ns)) {
            event.setCanceled(true);
        }
    }

    /** Renders the compact R6 Tactical Hotbar for ANY number of active slots (auto-wrapping neatly if > 12). */
    @SubscribeEvent
    public static void onRenderGuiPost(RenderGuiEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.options.hideGui || !isTacticalModeActive(mc)) return;
        LocalPlayer player = mc.player;
        if (player == null) return;

        List<TacticalInvSyncPayload.SlotEntry> slots = TacticalInvClientState.getSlots();
        if (slots.isEmpty()) return;

        GuiGraphics gg = event.getGuiGraphics();
        Font font = mc.font;
        int sw = gg.guiWidth();
        int sh = gg.guiHeight();

        int count = slots.size();
        int maxPerRow = 12;
        int rows = (count + maxPerRow - 1) / maxPerRow;
        int cols = Math.min(count, maxPerRow);

        int slotSize = 20;
        int gap = 2;
        int padX = 3;
        int padTop = 2;
        int rowPitch = slotSize + 9;
        int innerW = cols * slotSize + (cols - 1) * gap;
        int boxW = innerW + padX * 2;
        int boxH = padTop + rows * rowPitch;

        float cfgScale = Mth.clamp(Wave8Config.TACTICAL_INV_HUD_SCALE.get().floatValue(), 0.45f, 1.25f);
        float maxFitScale = Math.max(0.40f, (sw - 16.0f) / Math.max(1.0f, (float) boxW));
        float scale = Math.min(cfgScale, maxFitScale);

        float scaledW = boxW * scale;
        float scaledH = boxH * scale;
        float originX = (sw - scaledW) * 0.5f;
        float originY = sh - scaledH - 4.0f;

        gg.pose().pushPose();
        gg.pose().translate(originX, originY, 0.0f);
        gg.pose().scale(scale, scale, 1.0f);

        gg.fill(0, 0, boxW, boxH, 0xB4090E16);
        gg.renderOutline(0, 0, boxW, boxH, 0x9926384E);

        int activeIdx = Mth.clamp(clientSelectedVirtualIdx, 0, count - 1);

        for (int i = 0; i < count; i++) {
            TacticalInvSyncPayload.SlotEntry entry = slots.get(i);
            ItemStack stack = resolveSlotStack(player, entry);
            boolean isSelected = (i == activeIdx);
            boolean empty = stack.isEmpty();
            boolean isDefuser = "DEF".equals(entry.tag());

            int row = i / maxPerRow;
            int col = i % maxPerRow;
            // Center last row neatly when wrapped into multiple rows
            int slotsInRow = (row == rows - 1) ? (count - row * maxPerRow) : maxPerRow;
            int rowOffsetX = ((cols - slotsInRow) * (slotSize + gap)) / 2;

            int sx = padX + rowOffsetX + col * (slotSize + gap);
            int sy = padTop + row * rowPitch;

            int accent = entry.accentColor();
            int bgCol = isSelected ? 0xE01A283A : (empty ? 0x80090D13 : 0xCC0D141F);
            int borderCol = isSelected ? (isDefuser ? 0xFFFFDD33 : 0xFF55EEFF)
                    : (empty ? 0x55243040 : 0xAA33465E);

            gg.fill(sx, sy, sx + slotSize, sy + slotSize, bgCol);
            gg.renderOutline(sx, sy, slotSize, slotSize, borderCol);
            gg.fill(sx + 1, sy + 1, sx + slotSize - 1, sy + 2, empty ? ((accent & 0x00FFFFFF) | 0x44000000) : accent);

            if (!empty) {
                gg.renderFakeItem(stack, sx + 2, sy + 3);
                gg.renderItemDecorations(font, stack, sx + 2, sy + 3);
            } else {
                gg.drawCenteredString(font, "§80", sx + slotSize / 2, sy + 6, 0x667788);
            }

            // Key badge (1..9, 0 for slot 10, F for Defuser beyond 10)
            String keyBadge = keyBadgeForIndex(i, isDefuser);
            if (!keyBadge.isEmpty()) {
                gg.pose().pushPose();
                gg.pose().translate(sx + 1.5f, sy + 2.5f, 300.0f);
                gg.pose().scale(0.60f, 0.60f, 1.0f);
                gg.drawString(font, keyBadge, 0, 0, isSelected ? 0xFFFFFF : 0x99AABB, true);
                gg.pose().popPose();
            }

            // Micro category label below slot (PRI, SEC, U1..Un, DRN/BAR, CAM/RNF, DEF)
            String tag = entry.tag();
            int tagW = font.width(tag);
            gg.pose().pushPose();
            gg.pose().translate(sx + (slotSize - tagW * 0.58f) / 2.0f, sy + slotSize + 1.8f, 0.0f);
            gg.pose().scale(0.58f, 0.58f, 1.0f);
            gg.drawString(font, tag, 0, 0, isSelected ? 0xFFFFFF : (empty ? 0x556677 : 0x99BBCC), false);
            gg.pose().popPose();
        }
        gg.pose().popPose();

        // Brief held-item display name right above the tactical bar after switching slots
        long sinceSwitch = System.currentTimeMillis() - lastSlotSwitchMs;
        if (sinceSwitch < 1800L) {
            ItemStack held = resolveSlotStack(player, slots.get(activeIdx));
            if (!held.isEmpty()) {
                float fade = sinceSwitch < 1200L ? 1.0f : Mth.clamp(1.0f - (sinceSwitch - 1200L) / 600.0f, 0.0f, 1.0f);
                int alpha = Math.max(8, Math.round(fade * 255)) << 24;
                String name = held.getHoverName().getString();
                if (name.length() > 38) name = name.substring(0, 38) + "...";
                gg.drawCenteredString(font, name, sw / 2, Math.round(originY) - 12, alpha | 0xE8F4FF);
            }
        }

        renderFallbackVitalsHud(gg, mc, player);
    }

    private static String keyBadgeForIndex(int idx, boolean isDefuser) {
        if (idx < 9) return String.valueOf(idx + 1);
        if (idx == 9) return "0";
        if (isDefuser) {
            String k = KEY_DEFUSER_SLOT.getTranslatedKeyMessage().getString().toUpperCase();
            return k.length() <= 2 ? k : "F";
        }
        return "";
    }

    private static int findDefuserVirtualIdx(List<TacticalInvSyncPayload.SlotEntry> slots) {
        for (int i = 0; i < slots.size(); i++) {
            if ("DEF".equals(slots.get(i).tag())) return i;
        }
        return -1;
    }

    private static int findVirtualIdxByBacking(List<TacticalInvSyncPayload.SlotEntry> slots, int backingSlot) {
        for (int i = 0; i < slots.size(); i++) {
            if (slots.get(i).backingInvSlot() == backingSlot) return i;
        }
        return -1;
    }

    private static int findFirstNonEmptyVirtualIdx(LocalPlayer player, List<TacticalInvSyncPayload.SlotEntry> slots) {
        for (int i = 0; i < slots.size(); i++) {
            if (!resolveSlotStack(player, slots.get(i)).isEmpty()) return i;
        }
        return 0;
    }

    private static void renderFallbackVitalsHud(GuiGraphics gg, Minecraft mc, LocalPlayer player) {
        if (!Wave8Config.TACTICAL_INV_HIDE_VANILLA_STATUS.get()
                || !Wave8Config.TACTICAL_INV_SHOW_FALLBACK_VITALS.get()
                || isExternalHealthModLoaded()) {
            return;
        }

        Font font = mc.font;
        int sh = gg.guiHeight();
        float scale = Mth.clamp(Wave8Config.TACTICAL_INV_HUD_SCALE.get().floatValue(), 0.55f, 1.20f);
        int boxW = 122;

        boolean showHunger = Wave8Config.TACTICAL_INV_SHOW_FALLBACK_HUNGER.get();
        int armor = player.getArmorValue();
        int toughness = Mth.floor(player.getAttributeValue(Attributes.ARMOR_TOUGHNESS));
        boolean hasArmor = armor > 0 || toughness > 0;

        int boxH = 25 + (hasArmor ? 12 : 0) + (showHunger ? 10 : 0);
        int x = 0;
        int y = 0;

        gg.pose().pushPose();
        gg.pose().translate(8.0f, sh - boxH * scale - 6.0f, 0.0f);
        gg.pose().scale(scale, scale, 1.0f);

        gg.fill(x, y, x + boxW, y + boxH, 0xCC10141B);
        gg.renderOutline(x, y, boxW, boxH, 0xFF3A4A5E);
        gg.fill(x, y, x + 2, y + boxH, 0xFF4CC9F0);

        float hp = player.getHealth();
        float maxHp = Math.max(1.0f, player.getMaxHealth());
        float absorb = player.getAbsorptionAmount();
        float hpRatio = Mth.clamp(hp / maxHp, 0.0f, 1.0f);
        int hpPct = Math.round(hpRatio * 100.0f);

        int hpColor = hpRatio > 0.5f ? 0xFFE6EEF8 : (hpRatio > 0.25f ? 0xFFFFB703 : 0xFFE63946);
        String hpText = absorb > 0.5f
                ? ("HP " + hpPct + " (+" + Math.round((absorb / maxHp) * 100.0f) + ")")
                : ("HP " + hpPct);

        int curY = y + 5;
        gg.drawString(font, hpText, x + 7, curY, hpColor, true);

        int barX = x + 7;
        int barW = boxW - 14;
        int barY = curY + 11;
        gg.fill(barX, barY, barX + barW, barY + 4, 0xFF232C38);
        gg.fill(barX, barY, barX + Math.round(barW * hpRatio), barY + 4, hpColor);
        curY = barY + 7;

        if (hasArmor) {
            String armorStr = toughness > 0
                    ? ("ARMOR " + armor + "  |  TGH " + toughness)
                    : ("ARMOR " + armor);
            gg.drawString(font, armorStr, x + 7, curY, 0xFF7DD3FC, false);
            curY += 12;
        }

        if (showHunger) {
            int food = player.getFoodData().getFoodLevel();
            float foodRatio = Mth.clamp(food / 20.0f, 0.0f, 1.0f);
            gg.fill(barX, curY + 2, barX + barW, curY + 5, 0xFF232C38);
            gg.fill(barX, curY + 2, barX + Math.round(barW * foodRatio), curY + 5, 0xFFE9A84C);
        }
        gg.pose().popPose();
    }

    @SubscribeEvent
    public static void onClientLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        TacticalInvClientState.clear();
        clientSelectedVirtualIdx = 0;
        lastNonDefuserVirtualIdx = 0;
        lastAppliedRevision = -1L;
        pendingSwitchUntilMs = 0L;
        lastSlotSwitchMs = 0L;
    }
}
