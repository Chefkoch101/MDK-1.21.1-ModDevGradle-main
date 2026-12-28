package com.example.breachable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.saveddata.SavedData;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Persistent storage for arenas (spawns, plant sites, modes) and custom kits (including TaCZ NBT). */
public class ArenaData extends SavedData {
    private static final String NAME = "breachable_arenas_and_kits";

    public record SpawnPoint(String name, double x, double y, double z, float yaw, float pitch) {
        public CompoundTag toTag() {
            CompoundTag t = new CompoundTag();
            t.putString("n", name);
            t.putDouble("x", x);
            t.putDouble("y", y);
            t.putDouble("z", z);
            t.putFloat("yw", yaw);
            t.putFloat("pt", pitch);
            return t;
        }

        public static SpawnPoint fromTag(CompoundTag t) {
            return new SpawnPoint(
                    t.getString("n"),
                    t.getDouble("x"),
                    t.getDouble("y"),
                    t.getDouble("z"),
                    t.getFloat("yw"),
                    t.getFloat("pt")
            );
        }
    }

    /** Persistent Arena Default Cam (map security camera) anchored to a wall/ceiling face. */
    public record DefaultCam(
            String name,
            BlockPos attachBlock,
            Direction face,
            double x,
            double y,
            double z,
            float yaw,
            float pitch
    ) {
        public CompoundTag toTag() {
            CompoundTag t = new CompoundTag();
            t.putString("n", name);
            t.putLong("b", attachBlock.asLong());
            t.putByte("f", (byte) face.get3DDataValue());
            t.putDouble("x", x);
            t.putDouble("y", y);
            t.putDouble("z", z);
            t.putFloat("yw", yaw);
            t.putFloat("pt", pitch);
            return t;
        }

        public static DefaultCam fromTag(CompoundTag t) {
            return new DefaultCam(
                    t.getString("n"),
                    BlockPos.of(t.getLong("b")),
                    Direction.from3DDataValue(t.getByte("f")),
                    t.getDouble("x"),
                    t.getDouble("y"),
                    t.getDouble("z"),
                    t.getFloat("yw"),
                    t.getFloat("pt")
            );
        }
    }

    public record PlantSite(String name, BlockPos center, double radius) {
        public boolean contains(double px, double py, double pz) {
            double dx = px - (center.getX() + 0.5);
            double dz = pz - (center.getZ() + 0.5);
            double dy = py - center.getY();
            // Strict same-floor vertical window so standing on a floor above or below never counts as inside the site!
            return (dx * dx + dz * dz) <= (radius * radius) && dy >= -1.25 && dy <= 2.6;
        }

        public CompoundTag toTag() {
            CompoundTag t = new CompoundTag();
            t.putString("n", name);
            t.putLong("p", center.asLong());
            t.putDouble("r", radius);
            return t;
        }

        public static PlantSite fromTag(CompoundTag t) {
            return new PlantSite(
                    t.getString("n"),
                    BlockPos.of(t.getLong("p")),
                    Math.max(1.5, t.getDouble("r"))
            );
        }
    }

    /**
     * R6-style Bomb Site Pair (e.g. "2F_Master_Gym"): bundles Site A + Site B plus optional custom Defender spawns.
     * If no custom Defender spawns are set on the pair, Defenders automatically spawn cleanly inside Site A / Site B!
     */
    public static final class SitePair {
        public final String name;
        @Nullable public PlantSite siteA;
        @Nullable public PlantSite siteB;
        public final List<SpawnPoint> defSpawns = new ArrayList<>();

        public SitePair(String name) {
            this.name = name;
        }

        public boolean isComplete() {
            return siteA != null || siteB != null;
        }

        public List<PlantSite> getSites() {
            List<PlantSite> out = new ArrayList<>(2);
            if (siteA != null) out.add(siteA);
            if (siteB != null) out.add(siteB);
            return out;
        }

        /** Returns the pair's custom Defender spawns, or auto-generates clean spawns inside Site A / Site B. */
        public List<SpawnPoint> getEffectiveDefSpawns(List<SpawnPoint> fallbackArenaSpawns) {
            if (!defSpawns.isEmpty()) return defSpawns;
            List<SpawnPoint> auto = new ArrayList<>();
            if (siteA != null) {
                BlockPos c = siteA.center();
                auto.add(new SpawnPoint(name + "_A1", c.getX() + 0.5, c.getY(), c.getZ() + 0.5, 0.0f, 0.0f));
                auto.add(new SpawnPoint(name + "_A2", c.getX() + 1.4, c.getY(), c.getZ() + 0.5, 90.0f, 0.0f));
            }
            if (siteB != null) {
                BlockPos c = siteB.center();
                auto.add(new SpawnPoint(name + "_B1", c.getX() + 0.5, c.getY(), c.getZ() + 0.5, 180.0f, 0.0f));
                auto.add(new SpawnPoint(name + "_B2", c.getX() - 0.4, c.getY(), c.getZ() + 0.5, 270.0f, 0.0f));
            }
            return !auto.isEmpty() ? auto : fallbackArenaSpawns;
        }

        public CompoundTag toTag() {
            CompoundTag t = new CompoundTag();
            t.putString("n", name);
            if (siteA != null) t.put("a", siteA.toTag());
            if (siteB != null) t.put("b", siteB.toTag());
            if (!defSpawns.isEmpty()) {
                ListTag spList = new ListTag();
                for (SpawnPoint sp : defSpawns) spList.add(sp.toTag());
                t.put("def", spList);
            }
            return t;
        }

        public static SitePair fromTag(CompoundTag t) {
            SitePair p = new SitePair(t.getString("n"));
            if (t.contains("a", Tag.TAG_COMPOUND)) p.siteA = PlantSite.fromTag(t.getCompound("a"));
            if (t.contains("b", Tag.TAG_COMPOUND)) p.siteB = PlantSite.fromTag(t.getCompound("b"));
            if (t.contains("def", Tag.TAG_LIST)) {
                ListTag spList = t.getList("def", Tag.TAG_COMPOUND);
                for (int i = 0; i < spList.size(); i++) p.defSpawns.add(SpawnPoint.fromTag(spList.getCompound(i)));
            }
            return p;
        }
    }

    public static final class ArenaConfig {
        public final String name;
        public String gameMode = "BOMB"; // "BOMB" or "ELIMINATION"
        public String siteSystemMode = "PAIRS"; // "PAIRS" or "LEGACY"
        @Nullable
        public SpawnPoint lobbySpawn;
        public final List<SpawnPoint> atkSpawns = new ArrayList<>();
        public final List<SpawnPoint> defSpawns = new ArrayList<>();
        public final List<PlantSite> plantSites = new ArrayList<>();
        public final List<SitePair> sitePairs = new ArrayList<>();
        public final List<DefaultCam> defaultCams = new ArrayList<>();

        public boolean hasPlayableSitePairs() {
            for (SitePair p : sitePairs) {
                if (p.isComplete()) return true;
            }
            return false;
        }

        public List<SitePair> getPlayableSitePairs() {
            List<SitePair> out = new ArrayList<>();
            for (SitePair p : sitePairs) {
                if (p.isComplete()) out.add(p);
            }
            return out;
        }

        @Nullable
        public SitePair findSitePair(String pairName) {
            if (pairName == null || pairName.isEmpty()) return null;
            for (SitePair p : sitePairs) {
                if (p.name.equalsIgnoreCase(pairName)) return p;
            }
            return null;
        }

        public static String normalizeSiteSystemMode(@Nullable String raw) {
            return "LEGACY".equalsIgnoreCase(raw) ? "LEGACY" : "PAIRS";
        }

        public ArenaConfig(String name) {
            this.name = name;
        }

        public CompoundTag toTag() {
            CompoundTag t = new CompoundTag();
            t.putString("name", name);
            t.putString("mode", gameMode);
            t.putString("siteSystemMode", normalizeSiteSystemMode(siteSystemMode));
            if (lobbySpawn != null) t.put("lobby", lobbySpawn.toTag());

            ListTag atkList = new ListTag();
            for (SpawnPoint sp : atkSpawns) atkList.add(sp.toTag());
            t.put("atk", atkList);

            ListTag defList = new ListTag();
            for (SpawnPoint sp : defSpawns) defList.add(sp.toTag());
            t.put("def", defList);

            ListTag siteList = new ListTag();
            for (PlantSite site : plantSites) siteList.add(site.toTag());
            t.put("sites", siteList);
            if (!sitePairs.isEmpty()) {
                ListTag pairList = new ListTag();
                for (SitePair pair : sitePairs) pairList.add(pair.toTag());
                t.put("sitePairs", pairList);
            }
            if (!defaultCams.isEmpty()) {
                ListTag camList = new ListTag();
                for (DefaultCam cam : defaultCams) camList.add(cam.toTag());
                t.put("defaultCams", camList);
            }
            return t;
        }

        public static ArenaConfig fromTag(CompoundTag t) {
            ArenaConfig cfg = new ArenaConfig(t.getString("name"));
            String m = t.getString("mode");
            cfg.gameMode = m.equalsIgnoreCase("ELIMINATION") ? "ELIMINATION" : "BOMB";
            if (t.contains("lobby", Tag.TAG_COMPOUND)) {
                cfg.lobbySpawn = SpawnPoint.fromTag(t.getCompound("lobby"));
            }
            ListTag atkList = t.getList("atk", Tag.TAG_COMPOUND);
            for (int i = 0; i < atkList.size(); i++) cfg.atkSpawns.add(SpawnPoint.fromTag(atkList.getCompound(i)));

            ListTag defList = t.getList("def", Tag.TAG_COMPOUND);
            for (int i = 0; i < defList.size(); i++) cfg.defSpawns.add(SpawnPoint.fromTag(defList.getCompound(i)));

            ListTag siteList = t.getList("sites", Tag.TAG_COMPOUND);
            for (int i = 0; i < siteList.size(); i++) cfg.plantSites.add(PlantSite.fromTag(siteList.getCompound(i)));
            if (t.contains("sitePairs", Tag.TAG_LIST)) {
                ListTag pairList = t.getList("sitePairs", Tag.TAG_COMPOUND);
                for (int i = 0; i < pairList.size(); i++) cfg.sitePairs.add(SitePair.fromTag(pairList.getCompound(i)));
            }
            if (t.contains("defaultCams", Tag.TAG_LIST)) {
                ListTag camList = t.getList("defaultCams", Tag.TAG_COMPOUND);
                for (int i = 0; i < camList.size(); i++) cfg.defaultCams.add(DefaultCam.fromTag(camList.getCompound(i)));
            }
            if (t.contains("siteSystemMode", Tag.TAG_STRING)) {
                cfg.siteSystemMode = normalizeSiteSystemMode(t.getString("siteSystemMode"));
            } else {
                // Seamless backwards-compatible migration for existing saved arenas
                cfg.siteSystemMode = (!cfg.hasPlayableSitePairs() && !cfg.plantSites.isEmpty()) ? "LEGACY" : "PAIRS";
            }
            return cfg;
        }
    }

    public static final class KitDefinition {
        public final String name;
        public String team; // "ATK", "DEF", "ANY"
        public String description = "";
        public final List<CompoundTag> mainSlots = new ArrayList<>(); // 36 slots (slot index stored as "BreachSlot")
        public final List<CompoundTag> armorSlots = new ArrayList<>(); // 4 slots
        @Nullable
        public CompoundTag offhandItem;
        public final List<CompoundTag> primaryWeapons = new ArrayList<>();   // Up to 3 Primary weapon options (Option B)
        public final List<CompoundTag> secondaryWeapons = new ArrayList<>(); // Up to 2 Secondary weapon options (Option B)
        public final List<CompoundTag> secondaryGadgets = new ArrayList<>(); // Up to 2 Secondary Gadget choices (G1/G2, optional)

        public KitDefinition(String name, String team) {
            this.name = name;
            this.team = normalizeTeam(team);
        }

        public static String sanitizeDescription(@Nullable String raw) {
            if (raw == null) return "";
            String clean = raw.replace('\r', ' ').replace('\n', ' ').trim();
            return clean.length() > 160 ? clean.substring(0, 160) : clean;
        }

        public static String normalizeTeam(String raw) {
            if (raw == null) return "ANY";
            String up = raw.trim().toUpperCase();
            if (up.equals("ATK") || up.equals("T") || up.equals("ATTACK") || up.equals("ATTACKER")) return "ATK";
            if (up.equals("DEF") || up.equals("CT") || up.equals("DEFEND") || up.equals("DEFENDER")) return "DEF";
            return "ANY";
        }

        public boolean allowedFor(String side) {
            return team.equals("ANY") || team.equalsIgnoreCase(side);
        }

        public static KitDefinition captureFromPlayer(String name, String team, ServerPlayer player) {
            KitDefinition kit = new KitDefinition(name, team);
            HolderLookup.Provider reg = player.registryAccess();

            for (int i = 0; i < player.getInventory().items.size(); i++) {
                ItemStack st = player.getInventory().items.get(i);
                if (st.isEmpty()) continue;
                if (st.getItem() instanceof MatchTabletItem || st.getItem() instanceof DefuserItem) continue;
                CompoundTag itemTag = (CompoundTag) st.save(reg);
                itemTag.putInt("BreachSlot", i);
                kit.mainSlots.add(itemTag);
            }

            for (int i = 0; i < player.getInventory().armor.size(); i++) {
                ItemStack st = player.getInventory().armor.get(i);
                if (st.isEmpty()) continue;
                CompoundTag itemTag = (CompoundTag) st.save(reg);
                itemTag.putInt("BreachSlot", i);
                kit.armorSlots.add(itemTag);
            }

            ItemStack off = player.getInventory().offhand.get(0);
            if (!off.isEmpty() && !(off.getItem() instanceof MatchTabletItem) && !(off.getItem() instanceof DefuserItem)) {
                kit.offhandItem = (CompoundTag) off.save(reg);
            }
            return kit;
        }

        public void applyToPlayer(ServerPlayer player) {
            HolderLookup.Provider reg = player.registryAccess();
            player.getInventory().clearContent();

            for (CompoundTag tag : mainSlots) {
                int slot = tag.getInt("BreachSlot");
                CompoundTag clean = tag.copy();
                clean.remove("BreachSlot");
                ItemStack st = ItemStack.parseOptional(reg, clean);
                if (!st.isEmpty() && slot >= 0 && slot < player.getInventory().items.size()) {
                    player.getInventory().items.set(slot, st);
                }
            }

            for (CompoundTag tag : armorSlots) {
                int slot = tag.getInt("BreachSlot");
                CompoundTag clean = tag.copy();
                clean.remove("BreachSlot");
                ItemStack st = ItemStack.parseOptional(reg, clean);
                if (!st.isEmpty() && slot >= 0 && slot < player.getInventory().armor.size()) {
                    player.getInventory().armor.set(slot, st);
                }
            }

            if (offhandItem != null) {
                ItemStack off = ItemStack.parseOptional(reg, offhandItem.copy());
                if (!off.isEmpty()) {
                    player.getInventory().offhand.set(0, off);
                }
            }

            player.getInventory().setChanged();
            player.inventoryMenu.broadcastFullState();
        }

        /** Populates the 48-slot R6 Tactical Kit Editor container (auto-migrating legacy kits seamlessly). */
        public void populateContainer(SimpleContainer container, HolderLookup.Provider reg) {
            container.clearContent();
            for (CompoundTag tag : primaryWeapons) {
                int slot = tag.getInt("BreachSlot");
                CompoundTag clean = tag.copy();
                clean.remove("BreachSlot");
                ItemStack st = ItemStack.parseOptional(reg, clean);
                if (!st.isEmpty() && slot >= 0 && slot < KitEditorMenu.PRIMARY_COUNT) {
                    container.setItem(KitEditorMenu.SLOT_PRIMARY_START + slot, st);
                }
            }
            for (CompoundTag tag : secondaryWeapons) {
                int slot = tag.getInt("BreachSlot");
                CompoundTag clean = tag.copy();
                clean.remove("BreachSlot");
                ItemStack st = ItemStack.parseOptional(reg, clean);
                if (!st.isEmpty() && slot >= 0 && slot < KitEditorMenu.SECONDARY_COUNT) {
                    container.setItem(KitEditorMenu.SLOT_SECONDARY_START + slot, st);
                }
            }
            for (CompoundTag tag : secondaryGadgets) {
                int slot = tag.getInt("BreachSlot");
                CompoundTag clean = tag.copy();
                clean.remove("BreachSlot");
                ItemStack st = ItemStack.parseOptional(reg, clean);
                if (!st.isEmpty() && slot >= 0 && slot < KitEditorMenu.GADGET_COUNT) {
                    container.setItem(KitEditorMenu.SLOT_GADGET_START + slot, st);
                }
            }

            List<ItemStack> overflowReserve = new ArrayList<>();
            for (CompoundTag tag : mainSlots) {
                int slot = tag.getInt("BreachSlot");
                CompoundTag clean = tag.copy();
                clean.remove("BreachSlot");
                ItemStack st = ItemStack.parseOptional(reg, clean);
                if (st.isEmpty()) continue;

                // Seamless legacy migration: move legacy hotbar 0/1 guns into P1/S1 if pools are empty
                if (slot == 0 && primaryWeapons.isEmpty() && container.getItem(KitEditorMenu.SLOT_PRIMARY_START).isEmpty()) {
                    container.setItem(KitEditorMenu.SLOT_PRIMARY_START, st);
                } else if (slot == 1 && secondaryWeapons.isEmpty() && container.getItem(KitEditorMenu.SLOT_SECONDARY_START).isEmpty()) {
                    container.setItem(KitEditorMenu.SLOT_SECONDARY_START, st);
                } else if (slot >= 2 && slot <= 8) {
                    container.setItem(slot, st);
                } else if (slot >= 9 && slot < 18 && container.getItem(slot).isEmpty()) {
                    container.setItem(slot, st);
                } else if (slot >= 18 && slot < 36) {
                    overflowReserve.add(st);
                }
            }
            // Compact any legacy 18..35 items cleanly into visible reserve strip 9..17
            for (ItemStack extra : overflowReserve) {
                for (int r = 9; r < 18; r++) {
                    if (container.getItem(r).isEmpty()) {
                        container.setItem(r, extra);
                        break;
                    }
                }
            }

            for (CompoundTag tag : armorSlots) {
                int slot = tag.getInt("BreachSlot");
                CompoundTag clean = tag.copy();
                clean.remove("BreachSlot");
                ItemStack st = ItemStack.parseOptional(reg, clean);
                if (!st.isEmpty() && slot >= 0 && slot < 4) {
                    container.setItem(KitEditorMenu.SLOT_BOOTS + slot, st);
                }
            }
            if (offhandItem != null) {
                ItemStack off = ItemStack.parseOptional(reg, offhandItem.copy());
                if (!off.isEmpty()) {
                    container.setItem(KitEditorMenu.SLOT_OFFHAND, off);
                }
            }
        }

        /** Saves the 48-slot R6 Tactical Kit Editor container cleanly into backwards-compatible NBT. */
        public static KitDefinition captureFromContainer(
                String name,
                String team,
                String description,
                SimpleContainer container,
                HolderLookup.Provider reg
        ) {
            KitDefinition kit = new KitDefinition(name, team);
            kit.description = sanitizeDescription(description);

            // Utility (2..5), Role (6..7), Defense Cam Controller Slot (8), and Hidden Reserve (9..17)
            for (int i = 2; i <= 8; i++) {
                ItemStack st = container.getItem(i);
                if (st.isEmpty()) continue;
                if (st.getItem() instanceof MatchTabletItem || st.getItem() instanceof DefuserItem) continue;
                CompoundTag itemTag = (CompoundTag) st.save(reg);
                itemTag.putInt("BreachSlot", i);
                kit.mainSlots.add(itemTag);
            }
            for (int i = 9; i < 18; i++) {
                ItemStack st = container.getItem(i);
                if (st.isEmpty()) continue;
                if (st.getItem() instanceof MatchTabletItem || st.getItem() instanceof DefuserItem) continue;
                CompoundTag itemTag = (CompoundTag) st.save(reg);
                itemTag.putInt("BreachSlot", i);
                kit.mainSlots.add(itemTag);
            }
            for (int i = 0; i < 4; i++) {
                ItemStack st = container.getItem(KitEditorMenu.SLOT_BOOTS + i);
                if (st.isEmpty()) continue;
                CompoundTag itemTag = (CompoundTag) st.save(reg);
                itemTag.putInt("BreachSlot", i);
                kit.armorSlots.add(itemTag);
            }
            ItemStack off = container.getItem(KitEditorMenu.SLOT_OFFHAND);
            if (!off.isEmpty() && !(off.getItem() instanceof MatchTabletItem) && !(off.getItem() instanceof DefuserItem)) {
                kit.offhandItem = (CompoundTag) off.save(reg);
            }
            for (int i = 0; i < KitEditorMenu.PRIMARY_COUNT; i++) {
                ItemStack st = container.getItem(KitEditorMenu.SLOT_PRIMARY_START + i);
                if (st.isEmpty()) continue;
                CompoundTag itemTag = (CompoundTag) st.save(reg);
                itemTag.putInt("BreachSlot", i);
                kit.primaryWeapons.add(itemTag);
            }
            for (int i = 0; i < KitEditorMenu.SECONDARY_COUNT; i++) {
                ItemStack st = container.getItem(KitEditorMenu.SLOT_SECONDARY_START + i);
                if (st.isEmpty()) continue;
                CompoundTag itemTag = (CompoundTag) st.save(reg);
                itemTag.putInt("BreachSlot", i);
                kit.secondaryWeapons.add(itemTag);
            }
            for (int i = 0; i < KitEditorMenu.GADGET_COUNT; i++) {
                ItemStack st = container.getItem(KitEditorMenu.SLOT_GADGET_START + i);
                if (st.isEmpty()) continue;
                CompoundTag itemTag = (CompoundTag) st.save(reg);
                itemTag.putInt("BreachSlot", i);
                kit.secondaryGadgets.add(itemTag);
            }
            return kit;
        }

        public CompoundTag toTag() {
            CompoundTag t = new CompoundTag();
            t.putString("name", name);
            t.putString("team", team);
            if (description != null && !description.isEmpty()) {
                t.putString("desc", description);
            }

            ListTag mList = new ListTag();
            for (CompoundTag c : mainSlots) mList.add(c.copy());
            t.put("main", mList);

            ListTag aList = new ListTag();
            for (CompoundTag c : armorSlots) aList.add(c.copy());
            t.put("armor", aList);

            if (offhandItem != null) t.put("off", offhandItem.copy());
            if (!primaryWeapons.isEmpty()) {
                ListTag pList = new ListTag();
                for (CompoundTag c : primaryWeapons) pList.add(c.copy());
                t.put("primaryWeapons", pList);
            }
            if (!secondaryWeapons.isEmpty()) {
                ListTag sList = new ListTag();
                for (CompoundTag c : secondaryWeapons) sList.add(c.copy());
                t.put("secondaryWeapons", sList);
            }
            if (!secondaryGadgets.isEmpty()) {
                ListTag gList = new ListTag();
                for (CompoundTag c : secondaryGadgets) gList.add(c.copy());
                t.put("secondaryGadgets", gList);
            }
            return t;
        }

        public static KitDefinition fromTag(CompoundTag t) {
            KitDefinition k = new KitDefinition(t.getString("name"), t.getString("team"));
            k.description = t.contains("desc", Tag.TAG_STRING) ? sanitizeDescription(t.getString("desc")) : "";
            ListTag mList = t.getList("main", Tag.TAG_COMPOUND);
            for (int i = 0; i < mList.size(); i++) k.mainSlots.add(mList.getCompound(i).copy());

            ListTag aList = t.getList("armor", Tag.TAG_COMPOUND);
            for (int i = 0; i < aList.size(); i++) k.armorSlots.add(aList.getCompound(i).copy());

            if (t.contains("off", Tag.TAG_COMPOUND)) {
                k.offhandItem = t.getCompound("off").copy();
            }
            if (t.contains("primaryWeapons", Tag.TAG_LIST)) {
                ListTag pList = t.getList("primaryWeapons", Tag.TAG_COMPOUND);
                for (int i = 0; i < pList.size(); i++) k.primaryWeapons.add(pList.getCompound(i).copy());
            }
            if (t.contains("secondaryWeapons", Tag.TAG_LIST)) {
                ListTag sList = t.getList("secondaryWeapons", Tag.TAG_COMPOUND);
                for (int i = 0; i < sList.size(); i++) k.secondaryWeapons.add(sList.getCompound(i).copy());
            }
            if (t.contains("secondaryGadgets", Tag.TAG_LIST)) {
                ListTag gList = t.getList("secondaryGadgets", Tag.TAG_COMPOUND);
                for (int i = 0; i < gList.size(); i++) k.secondaryGadgets.add(gList.getCompound(i).copy());
            }
            return k;
        }
    }

    private final Map<String, ArenaConfig> arenas = new LinkedHashMap<>();
    private final Map<String, KitDefinition> kits = new LinkedHashMap<>();
    private String selectedArena = "";
    private transient boolean globalSynced = false;

    public ArenaData() {}

    public static SavedData.Factory<ArenaData> factory() {
        return new SavedData.Factory<>(ArenaData::new, ArenaData::load, null);
    }

    public static ArenaData get(ServerLevel level) {
        ArenaData data = level.getDataStorage().computeIfAbsent(factory(), NAME);
        if (!data.globalSynced && BreachConfig.ENABLE_GLOBAL_KITS.get()) {
            data.globalSynced = true;
            GlobalKitStore.syncWithWorld(data);
        }
        return data;
    }

    public Map<String, ArenaConfig> getArenas() { return arenas; }
    public Map<String, KitDefinition> getKits() { return kits; }

    public String getSelectedArenaName() {
        if (!selectedArena.isEmpty() && arenas.containsKey(selectedArena)) {
            return selectedArena;
        }
        if (!arenas.isEmpty()) {
            selectedArena = arenas.keySet().iterator().next();
            setDirty();
            return selectedArena;
        }
        return "";
    }

    @Nullable
    public ArenaConfig getSelectedArena() {
        String name = getSelectedArenaName();
        return name.isEmpty() ? null : arenas.get(name);
    }

    public void selectArena(String name) {
        if (arenas.containsKey(name)) {
            selectedArena = name;
            setDirty();
        }
    }

    public ArenaConfig getOrCreateArena(String rawName) {
        String clean = sanitizeId(rawName);
        ArenaConfig existing = arenas.get(clean);
        if (existing != null) return existing;
        ArenaConfig created = new ArenaConfig(clean);
        arenas.put(clean, created);
        if (selectedArena.isEmpty()) selectedArena = clean;
        setDirty();
        return created;
    }

    public boolean deleteArena(String name) {
        boolean removed = arenas.remove(name) != null;
        if (removed) {
            if (selectedArena.equals(name)) {
                selectedArena = arenas.isEmpty() ? "" : arenas.keySet().iterator().next();
            }
            setDirty();
        }
        return removed;
    }

    public void saveKit(KitDefinition kit) {
        kits.put(kit.name, kit);
        GlobalKitStore.onKitSaved(kit);
        setDirty();
    }

    /** Replaces an existing kit while preserving its position in the kit list (also supports in-place rename). */
    public boolean replaceKitPreservingOrder(String oldName, KitDefinition updated) {
        if (!oldName.equals(updated.name) && kits.containsKey(updated.name)) {
            return false;
        }
        if (!kits.containsKey(oldName)) {
            kits.put(updated.name, updated);
            GlobalKitStore.onKitSaved(updated);
            setDirty();
            return true;
        }
        Map<String, KitDefinition> rebuilt = new LinkedHashMap<>();
        for (Map.Entry<String, KitDefinition> e : kits.entrySet()) {
            if (e.getKey().equals(oldName)) {
                rebuilt.put(updated.name, updated);
            } else {
                rebuilt.put(e.getKey(), e.getValue());
            }
        }
        kits.clear();
        kits.putAll(rebuilt);
        GlobalKitStore.onKitReplaced(oldName, updated);
        setDirty();
        return true;
    }

    public boolean deleteKit(String name) {
        boolean removed = kits.remove(name) != null;
        if (removed) {
            GlobalKitStore.onKitDeleted(name);
            setDirty();
        }
        return removed;
    }

    @Nullable
    public String renameKit(String oldName, String rawNewName) {
        KitDefinition oldKit = kits.get(oldName);
        if (oldKit == null) return null;
        String newName = sanitizeId(rawNewName);
        if (newName.equals(oldName)) return oldName;
        if (kits.containsKey(newName)) return null;

        KitDefinition renamed = new KitDefinition(newName, oldKit.team);
        renamed.description = oldKit.description;
        for (CompoundTag c : oldKit.mainSlots) renamed.mainSlots.add(c.copy());
        for (CompoundTag c : oldKit.armorSlots) renamed.armorSlots.add(c.copy());
        renamed.offhandItem = oldKit.offhandItem != null ? oldKit.offhandItem.copy() : null;

        Map<String, KitDefinition> rebuilt = new LinkedHashMap<>();
        for (Map.Entry<String, KitDefinition> e : kits.entrySet()) {
            if (e.getKey().equals(oldName)) {
                rebuilt.put(newName, renamed);
            } else {
                rebuilt.put(e.getKey(), e.getValue());
            }
        }
        kits.clear();
        kits.putAll(rebuilt);
        GlobalKitStore.onKitReplaced(oldName, renamed);
        setDirty();
        return newName;
    }

    @Nullable
    public String renameSpawn(ArenaConfig arena, boolean atk, int index, String rawNewName) {
        List<SpawnPoint> list = atk ? arena.atkSpawns : arena.defSpawns;
        if (index < 0 || index >= list.size()) return null;
        String newName = sanitizeId(rawNewName);
        SpawnPoint old = list.get(index);
        list.set(index, new SpawnPoint(newName, old.x(), old.y(), old.z(), old.yaw(), old.pitch()));
        setDirty();
        return newName;
    }

    public boolean deleteSpawn(ArenaConfig arena, boolean atk, int index) {
        List<SpawnPoint> list = atk ? arena.atkSpawns : arena.defSpawns;
        if (index < 0 || index >= list.size()) return false;
        list.remove(index);
        setDirty();
        return true;
    }

    @Nullable
    public String deleteSite(ArenaConfig arena, int index) {
        if (index < 0 || index >= arena.plantSites.size()) return null;
        PlantSite removed = arena.plantSites.remove(index);
        setDirty();
        return removed.name();
    }

    @Nullable
    public String deleteSiteByName(ArenaConfig arena, String name) {
        if (name == null || name.isEmpty()) return null;
        for (int i = 0; i < arena.plantSites.size(); i++) {
            if (arena.plantSites.get(i).name().equalsIgnoreCase(name)) {
                PlantSite removed = arena.plantSites.remove(i);
                setDirty();
                return removed.name();
            }
        }
        return null;
    }

    public void markDirty() {
        setDirty();
    }

    public static String sanitizeId(String raw) {
        String s = raw == null ? "" : raw.trim().replaceAll("[^a-zA-Z0-9äöüÄÖÜß_\\- ]", "");
        if (s.isEmpty()) s = "arena_1";
        return s.length() > 24 ? s.substring(0, 24) : s;
    }

    private static ArenaData load(CompoundTag tag, HolderLookup.Provider registries) {
        ArenaData data = new ArenaData();
        data.selectedArena = tag.getString("selected");

        ListTag arenaList = tag.getList("arenas", Tag.TAG_COMPOUND);
        for (int i = 0; i < arenaList.size(); i++) {
            ArenaConfig cfg = ArenaConfig.fromTag(arenaList.getCompound(i));
            if (!cfg.name.isEmpty()) {
                data.arenas.put(cfg.name, cfg);
            }
        }

        ListTag kitList = tag.getList("kits", Tag.TAG_COMPOUND);
        for (int i = 0; i < kitList.size(); i++) {
            KitDefinition kit = KitDefinition.fromTag(kitList.getCompound(i));
            if (!kit.name.isEmpty()) {
                data.kits.put(kit.name, kit);
            }
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putString("selected", selectedArena);

        ListTag arenaList = new ListTag();
        for (ArenaConfig cfg : arenas.values()) arenaList.add(cfg.toTag());
        tag.put("arenas", arenaList);

        ListTag kitList = new ListTag();
        for (KitDefinition kit : kits.values()) kitList.add(kit.toTag());
        tag.put("kits", kitList);
        return tag;
    }
}
