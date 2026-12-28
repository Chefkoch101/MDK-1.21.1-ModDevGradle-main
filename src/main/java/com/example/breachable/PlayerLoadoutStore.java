package com.example.breachable;

import com.mojang.logging.LogUtils;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.neoforged.fml.loading.FMLPaths;
import org.slf4j.Logger;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Persistent per-player, per-operator loadout store at config/breachable/player_loadouts.nbt.
 * Remembers each player's chosen Primary/Secondary weapon index and per-gun TaCZ attachment overrides.
 */
public final class PlayerLoadoutStore {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Path STORE_PATH = FMLPaths.CONFIGDIR.get().resolve("breachable").resolve("player_loadouts.nbt");

    public static final class KitLoadout {
        public int primaryIndex = 0;
        public int secondaryIndex = 0;
        public int gadgetIndex = 0;
        // gunId -> (attachmentTypeName -> attachmentId or "NONE")
        public final Map<String, Map<String, String>> gunAttachments = new LinkedHashMap<>();

        public Map<String, String> getOrCreateGunMap(String gunId) {
            return gunAttachments.computeIfAbsent(gunId, k -> new LinkedHashMap<>());
        }

        public CompoundTag toTag() {
            CompoundTag t = new CompoundTag();
            t.putInt("primaryIndex", primaryIndex);
            t.putInt("secondaryIndex", secondaryIndex);
            t.putInt("gadgetIndex", gadgetIndex);
            CompoundTag guns = new CompoundTag();
            for (Map.Entry<String, Map<String, String>> ge : gunAttachments.entrySet()) {
                CompoundTag slots = new CompoundTag();
                for (Map.Entry<String, String> se : ge.getValue().entrySet()) {
                    slots.putString(se.getKey(), se.getValue());
                }
                guns.put(ge.getKey(), slots);
            }
            t.put("guns", guns);
            return t;
        }

        public static KitLoadout fromTag(CompoundTag t) {
            KitLoadout kl = new KitLoadout();
            kl.primaryIndex = Math.max(0, t.getInt("primaryIndex"));
            kl.secondaryIndex = Math.max(0, t.getInt("secondaryIndex"));
            kl.gadgetIndex = Math.max(0, t.getInt("gadgetIndex"));
            if (t.contains("guns", Tag.TAG_COMPOUND)) {
                CompoundTag guns = t.getCompound("guns");
                for (String gunId : guns.getAllKeys()) {
                    CompoundTag slots = guns.getCompound(gunId);
                    Map<String, String> map = new LinkedHashMap<>();
                    for (String slotKey : slots.getAllKeys()) {
                        map.put(slotKey, slots.getString(slotKey));
                    }
                    kl.gunAttachments.put(gunId, map);
                }
            }
            return kl;
        }
    }

    // playerUuidStr -> (kitName -> KitLoadout)
    private static final Map<String, Map<String, KitLoadout>> DATA = new LinkedHashMap<>();
    private static boolean loaded = false;

    private PlayerLoadoutStore() {}

    public static synchronized void ensureLoaded() {
        if (loaded) return;
        loaded = true;
        DATA.clear();
        if (!Files.exists(STORE_PATH)) return;
        try {
            CompoundTag root = NbtIo.readCompressed(STORE_PATH, NbtAccounter.unlimitedHeap());
            CompoundTag players = root.getCompound("players");
            for (String uid : players.getAllKeys()) {
                CompoundTag kitsTag = players.getCompound(uid);
                Map<String, KitLoadout> kitMap = new LinkedHashMap<>();
                for (String kitName : kitsTag.getAllKeys()) {
                    kitMap.put(kitName, KitLoadout.fromTag(kitsTag.getCompound(kitName)));
                }
                DATA.put(uid, kitMap);
            }
        } catch (Exception e) {
            LOGGER.warn("[Breachable] Failed loading player loadouts from {}: {}", STORE_PATH, e.getMessage());
        }
    }

    public static synchronized KitLoadout getOrCreate(UUID playerId, String kitName) {
        ensureLoaded();
        return DATA.computeIfAbsent(playerId.toString(), k -> new LinkedHashMap<>())
                .computeIfAbsent(kitName, k -> new KitLoadout());
    }

    public static synchronized void save() {
        ensureLoaded();
        try {
            Files.createDirectories(STORE_PATH.getParent());
            CompoundTag root = new CompoundTag();
            CompoundTag players = new CompoundTag();
            for (Map.Entry<String, Map<String, KitLoadout>> pe : DATA.entrySet()) {
                CompoundTag kitsTag = new CompoundTag();
                for (Map.Entry<String, KitLoadout> ke : pe.getValue().entrySet()) {
                    kitsTag.put(ke.getKey(), ke.getValue().toTag());
                }
                players.put(pe.getKey(), kitsTag);
            }
            root.put("players", players);
            NbtIo.writeCompressed(root, STORE_PATH);
        } catch (Exception e) {
            LOGGER.warn("[Breachable] Failed saving player loadouts to {}: {}", STORE_PATH, e.getMessage());
        }
    }
}
