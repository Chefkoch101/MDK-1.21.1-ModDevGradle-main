package com.example.breachable;

import com.mojang.logging.LogUtils;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.neoforged.fml.loading.FMLPaths;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Cross-world global kit storage located at config/breachable/global_kits.nbt.
 * Automatically discovers kits in any loaded world's breachable_arenas_and_kits.dat,
 * migrates/adds missing ones into the global store, and syncs global kits back into every world.
 */
public final class GlobalKitStore {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Path STORE_PATH = FMLPaths.CONFIGDIR.get().resolve("breachable").resolve("global_kits.nbt");

    private static final Map<String, ArenaData.KitDefinition> GLOBAL_KITS = new LinkedHashMap<>();
    private static final Set<String> DELETED_KITS = new HashSet<>();
    private static boolean loadedFromDisk = false;

    private GlobalKitStore() {}

    public static synchronized void ensureLoaded() {
        if (loadedFromDisk) return;
        loadedFromDisk = true;
        GLOBAL_KITS.clear();
        DELETED_KITS.clear();

        if (!Files.exists(STORE_PATH)) return;
        try {
            CompoundTag root = NbtIo.readCompressed(STORE_PATH, NbtAccounter.unlimitedHeap());
            ListTag kitList = root.getList("kits", Tag.TAG_COMPOUND);
            for (int i = 0; i < kitList.size(); i++) {
                ArenaData.KitDefinition kit = ArenaData.KitDefinition.fromTag(kitList.getCompound(i));
                if (!kit.name.isEmpty()) {
                    GLOBAL_KITS.put(kit.name, kit);
                }
            }
            ListTag delList = root.getList("deleted", Tag.TAG_STRING);
            for (int i = 0; i < delList.size(); i++) {
                String name = delList.getString(i);
                if (!name.isEmpty()) DELETED_KITS.add(name);
            }
            LOGGER.info("[Breachable] Loaded {} global kit(s) from {}", GLOBAL_KITS.size(), STORE_PATH);
        } catch (Exception e) {
            LOGGER.error("[Breachable] Failed to read global kits from {}: {}", STORE_PATH, e.getMessage());
        }
    }

    private static synchronized void writeToDisk() {
        try {
            Files.createDirectories(STORE_PATH.getParent());
            CompoundTag root = new CompoundTag();
            root.putInt("version", 1);

            ListTag kitList = new ListTag();
            for (ArenaData.KitDefinition kit : GLOBAL_KITS.values()) {
                kitList.add(kit.toTag());
            }
            root.put("kits", kitList);

            ListTag delList = new ListTag();
            for (String del : DELETED_KITS) {
                delList.add(StringTag.valueOf(del));
            }
            root.put("deleted", delList);

            NbtIo.writeCompressed(root, STORE_PATH);
        } catch (Exception e) {
            LOGGER.error("[Breachable] Failed to save global kits to {}: {}", STORE_PATH, e.getMessage());
        }
    }

    /**
     * Two-way merge between a world's ArenaData and config/breachable/global_kits.nbt:
     * 1) Any kit found in the world that isn't in global config (and wasn't explicitly deleted) is migrated to global config.
     * 2) All global kits are mirrored into the world's ArenaData so every map shares the same roster.
     */
    public static synchronized void syncWithWorld(ArenaData worldData) {
        if (!BreachConfig.ENABLE_GLOBAL_KITS.get()) return;
        ensureLoaded();

        boolean globalDirty = false;
        boolean worldDirty = false;
        List<String> migratedNames = new ArrayList<>();

        for (ArenaData.KitDefinition worldKit : worldData.getKits().values()) {
            if (worldKit.name.isEmpty()) continue;
            if (!GLOBAL_KITS.containsKey(worldKit.name) && !DELETED_KITS.contains(worldKit.name)) {
                GLOBAL_KITS.put(worldKit.name, ArenaData.KitDefinition.fromTag(worldKit.toTag()));
                migratedNames.add(worldKit.name);
                globalDirty = true;
            }
        }

        if (globalDirty) {
            writeToDisk();
            LOGGER.info("[Breachable] Migrated {} existing world kit(s) into global config: {}",
                    migratedNames.size(), String.join(", ", migratedNames));
        }

        Map<String, ArenaData.KitDefinition> worldMap = worldData.getKits();
        if (worldMap.size() != GLOBAL_KITS.size() || !worldMap.keySet().equals(GLOBAL_KITS.keySet())) {
            worldDirty = true;
        }
        worldMap.clear();
        for (ArenaData.KitDefinition gk : GLOBAL_KITS.values()) {
            worldMap.put(gk.name, ArenaData.KitDefinition.fromTag(gk.toTag()));
        }
        if (worldDirty) {
            worldData.markDirty();
        }
    }

    public static synchronized void onKitSaved(ArenaData.KitDefinition kit) {
        if (!BreachConfig.ENABLE_GLOBAL_KITS.get()) return;
        ensureLoaded();
        DELETED_KITS.remove(kit.name);
        GLOBAL_KITS.put(kit.name, ArenaData.KitDefinition.fromTag(kit.toTag()));
        writeToDisk();
    }

    public static synchronized void onKitReplaced(String oldName, ArenaData.KitDefinition updated) {
        if (!BreachConfig.ENABLE_GLOBAL_KITS.get()) return;
        ensureLoaded();
        DELETED_KITS.remove(updated.name);
        if (!oldName.equals(updated.name)) {
            DELETED_KITS.add(oldName);
        }
        if (!GLOBAL_KITS.containsKey(oldName)) {
            GLOBAL_KITS.put(updated.name, ArenaData.KitDefinition.fromTag(updated.toTag()));
        } else {
            Map<String, ArenaData.KitDefinition> rebuilt = new LinkedHashMap<>();
            for (Map.Entry<String, ArenaData.KitDefinition> e : GLOBAL_KITS.entrySet()) {
                if (e.getKey().equals(oldName)) {
                    rebuilt.put(updated.name, ArenaData.KitDefinition.fromTag(updated.toTag()));
                } else {
                    rebuilt.put(e.getKey(), e.getValue());
                }
            }
            GLOBAL_KITS.clear();
            GLOBAL_KITS.putAll(rebuilt);
        }
        writeToDisk();
    }

    public static synchronized void onKitDeleted(String name) {
        if (!BreachConfig.ENABLE_GLOBAL_KITS.get()) return;
        ensureLoaded();
        GLOBAL_KITS.remove(name);
        DELETED_KITS.add(name);
        writeToDisk();
    }

    public static synchronized void onKitDescriptionUpdated(ArenaData.KitDefinition kit) {
        if (!BreachConfig.ENABLE_GLOBAL_KITS.get()) return;
        ensureLoaded();
        ArenaData.KitDefinition existing = GLOBAL_KITS.get(kit.name);
        if (existing != null) {
            existing.description = kit.description;
        } else {
            GLOBAL_KITS.put(kit.name, ArenaData.KitDefinition.fromTag(kit.toTag()));
        }
        writeToDisk();
    }

    @Nullable
    public static synchronized ArenaData.KitDefinition getGlobalKit(String name) {
        ensureLoaded();
        return GLOBAL_KITS.get(name);
    }

    public static Path getStorePath() {
        return STORE_PATH;
    }
}
