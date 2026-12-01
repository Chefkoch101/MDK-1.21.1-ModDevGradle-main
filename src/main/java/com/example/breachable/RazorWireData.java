package com.example.breachable;

import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.saveddata.SavedData;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/** Per-dimension store of placed razor wire blocks, melee damage, and owning team. */
public class RazorWireData extends SavedData {
    private static final String NAME = "breachable_razor_wire";

    public static final class WireEntry {
        float meleeDamage;
        final String teamName;

        public WireEntry(float meleeDamage, String teamName) {
            this.meleeDamage = meleeDamage;
            this.teamName = teamName != null ? teamName : "";
        }

        public float meleeDamage() { return meleeDamage; }
        public String teamName() { return teamName; }
    }

    private final Long2ObjectOpenHashMap<WireEntry> wires = new Long2ObjectOpenHashMap<>();
    @Nullable
    private transient ServerLevel boundLevel;

    public RazorWireData() {}

    public static SavedData.Factory<RazorWireData> factory() {
        return new SavedData.Factory<>(RazorWireData::new, RazorWireData::load, null);
    }

    public static RazorWireData get(ServerLevel level) {
        RazorWireData data = level.getDataStorage().computeIfAbsent(factory(), NAME);
        data.boundLevel = level;
        return data;
    }

    public void addWire(BlockPos pos, @Nullable String teamName) {
        BlockPos imm = pos.immutable();
        ResetData.recordStateIfAbsent(boundLevel, imm, Blocks.AIR.defaultBlockState(), null);
        wires.put(imm.asLong(), new WireEntry(0f, teamName != null ? teamName : ""));
        setDirty();
    }

    public boolean isWire(BlockPos pos) {
        long key = pos.asLong();
        if (!wires.containsKey(key)) return false;
        return isValidInWorld(pos, key);
    }

    @Nullable
    public WireEntry getAt(BlockPos pos) {
        long key = pos.asLong();
        WireEntry entry = wires.get(key);
        if (entry == null) return null;
        return isValidInWorld(pos, key) ? entry : null;
    }

    public float addMeleeDamage(BlockPos pos, float amount) {
        WireEntry entry = getAt(pos);
        if (entry == null) return Float.MAX_VALUE;
        entry.meleeDamage += amount;
        setDirty();
        return entry.meleeDamage;
    }

    public List<BlockPos> getAllWires() {
        List<BlockPos> result = new ArrayList<>();
        for (long packed : wires.keySet().toLongArray()) {
            BlockPos pos = BlockPos.of(packed);
            if (isValidInWorld(pos, packed)) {
                result.add(pos);
            }
        }
        return result;
    }

    private boolean isValidInWorld(BlockPos pos, long key) {
        if (boundLevel == null || !boundLevel.isLoaded(pos)) return true;
        if (boundLevel.getBlockState(pos).getBlock() instanceof RazorWireBlock) {
            return true;
        }
        wires.remove(key);
        setDirty();
        return false;
    }

    public boolean removeWire(BlockPos pos) {
        boolean removed = wires.remove(pos.asLong()) != null;
        if (removed) setDirty();
        return removed;
    }

    public void clearAll() {
        if (!wires.isEmpty()) {
            wires.clear();
            setDirty();
        }
    }

    public int getCount() {
        return wires.size();
    }

    private static RazorWireData load(CompoundTag tag, HolderLookup.Provider registries) {
        RazorWireData data = new RazorWireData();
        ListTag list = tag.getList("wires", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag c = list.getCompound(i);
            long packed = c.getLong("p");
            float dmg = c.getFloat("d");
            String team = c.getString("t");
            data.wires.put(packed, new WireEntry(dmg, team));
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        for (Long2ObjectMap.Entry<WireEntry> e : wires.long2ObjectEntrySet()) {
            CompoundTag c = new CompoundTag();
            c.putLong("p", e.getLongKey());
            c.putFloat("d", e.getValue().meleeDamage);
            if (!e.getValue().teamName.isEmpty()) {
                c.putString("t", e.getValue().teamName);
            }
            list.add(c);
        }
        tag.put("wires", list);
        return tag;
    }
}