package com.example.breachable;

import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.fml.ModList;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Per-dimension store of wooden and armored barricades (with stale-entry cleanup). */
public class BarricadeData extends SavedData {
    private static final String NAME = "breachable_barricades";

    public static final class BarricadeGroup {
        private final int id;
        private final boolean alongX;
        private final boolean armored;
        private final int initialBlockCount;
        private float meleeDamage;
        private final Set<BlockPos> blocks;

        public BarricadeGroup(int id, boolean alongX, boolean armored, float meleeDamage, int initialBlockCount, Set<BlockPos> blocks) {
            this.id = id;
            this.alongX = alongX;
            this.armored = armored;
            this.meleeDamage = meleeDamage;
            this.initialBlockCount = Math.max(1, initialBlockCount);
            this.blocks = blocks;
        }

        public int id() { return id; }
        public boolean alongX() { return alongX; }
        public boolean armored() { return armored; }
        public float meleeDamage() { return meleeDamage; }
        public int initialBlockCount() { return initialBlockCount; }
        public Set<BlockPos> blocks() { return blocks; }
    }

    private int nextId = 1;
    private final Int2ObjectOpenHashMap<BarricadeGroup> groups = new Int2ObjectOpenHashMap<>();
    private final Long2IntOpenHashMap posToGroup = new Long2IntOpenHashMap();
    @Nullable
    private transient ServerLevel boundLevel;

    public BarricadeData() {
        posToGroup.defaultReturnValue(-1);
    }

    public static SavedData.Factory<BarricadeData> factory() {
        return new SavedData.Factory<>(BarricadeData::new, BarricadeData::load, null);
    }

    public static BarricadeData get(ServerLevel level) {
        BarricadeData data = level.getDataStorage().computeIfAbsent(factory(), NAME);
        data.boundLevel = level;
        return data;
    }

    public BarricadeGroup registerBarricade(Collection<BlockPos> positions, boolean alongX, boolean armored) {
        int id = nextId++;
        Set<BlockPos> set = new HashSet<>();
        for (BlockPos p : positions) {
            BlockPos imm = p.immutable();
            ResetData.recordOriginal(boundLevel, imm);
            set.add(imm);
            posToGroup.put(imm.asLong(), id);
        }
        BarricadeGroup group = new BarricadeGroup(id, alongX, armored, 0f, set.size(), set);
        groups.put(id, group);
        setDirty();
        return group;
    }

    public boolean isBarricade(BlockPos pos) {
        int id = posToGroup.get(pos.asLong());
        if (id < 0) return false;
        return isValidInWorld(pos, id);
    }

    @Nullable
    public BarricadeGroup getAt(BlockPos pos) {
        int id = posToGroup.get(pos.asLong());
        if (id < 0) return null;
        if (!isValidInWorld(pos, id)) return null;
        return groups.get(id);
    }

    @Nullable
    public BarricadeGroup getById(int id) {
        return groups.get(id);
    }

    /** Prunes stale barricade entries left behind after /clone or WorldEdit operations. */
    private boolean isValidInWorld(BlockPos pos, int id) {
        if (BarricadeManager.isDeploying(id)) return true;
        if (boundLevel == null || !boundLevel.isLoaded(pos)) return true;

        BlockState state = boundLevel.getBlockState(pos);
        if (state.isAir()) {
            removeBlock(pos);
            return false;
        }
        if (BreachConfig.ENABLE_CHISEL_HOLES.get() && ModList.get().isLoaded("chiselsandbits")) {
            if (!BuiltInRegistries.BLOCK.getKey(state.getBlock()).getNamespace().equals("chiselsandbits")) {
                removeBlock(pos);
                return false;
            }
        }
        return true;
    }

    public float addMeleeDamage(int id, float amount) {
        BarricadeGroup group = groups.get(id);
        if (group == null) return 0f;
        group.meleeDamage += amount;
        setDirty();
        return group.meleeDamage;
    }

    public List<BlockPos> removeBarricade(int id) {
        BarricadeGroup group = groups.remove(id);
        if (group == null) return List.of();
        for (BlockPos p : group.blocks) {
            posToGroup.remove(p.asLong());
        }
        setDirty();
        return new ArrayList<>(group.blocks);
    }

    public void removeBlock(BlockPos pos) {
        long key = pos.asLong();
        int id = posToGroup.remove(key);
        if (id < 0) return;
        BarricadeGroup group = groups.get(id);
        if (group != null) {
            group.blocks.remove(pos);
            if (group.blocks.isEmpty()) {
                groups.remove(id);
            }
        }
        setDirty();
    }

    public void clearAll() {
        if (!groups.isEmpty() || !posToGroup.isEmpty()) {
            groups.clear();
            posToGroup.clear();
            setDirty();
        }
    }

    public int getGroupCount() {
        return groups.size();
    }

    private static BarricadeData load(CompoundTag tag, HolderLookup.Provider registries) {
        BarricadeData data = new BarricadeData();
        data.nextId = Math.max(1, tag.getInt("nextId"));
        ListTag list = tag.getList("groups", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag c = list.getCompound(i);
            int id = c.getInt("id");
            boolean alongX = c.getBoolean("alongX");
            boolean armored = c.getBoolean("armored");
            float meleeDamage = c.contains("meleeDamage") ? c.getFloat("meleeDamage") : c.getInt("hits");
            long[] raw = c.getLongArray("blocks");
            Set<BlockPos> set = new HashSet<>(raw.length);
            for (long packed : raw) {
                BlockPos pos = BlockPos.of(packed);
                set.add(pos);
                data.posToGroup.put(packed, id);
            }
            if (!set.isEmpty()) {
                int initialCount = c.contains("initialCount") ? Math.max(set.size(), c.getInt("initialCount")) : set.size();
                data.groups.put(id, new BarricadeGroup(id, alongX, armored, meleeDamage, initialCount, set));
                if (id >= data.nextId) data.nextId = id + 1;
            }
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putInt("nextId", nextId);
        ListTag list = new ListTag();
        for (BarricadeGroup group : groups.values()) {
            CompoundTag c = new CompoundTag();
            c.putInt("id", group.id);
            c.putBoolean("alongX", group.alongX);
            c.putBoolean("armored", group.armored);
            c.putFloat("meleeDamage", group.meleeDamage);
            c.putInt("initialCount", group.initialBlockCount);
            long[] packed = new long[group.blocks.size()];
            int idx = 0;
            for (BlockPos p : group.blocks) {
                packed[idx++] = p.asLong();
            }
            c.putLongArray("blocks", packed);
            list.add(c);
        }
        tag.put("groups", list);
        return tag;
    }
}