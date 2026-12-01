package com.example.breachable;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

/** Per-dimension store of the damage already dealt to breachable blocks. */
public class BlockHealthData extends SavedData {
    private static final String NAME = "breachable_block_damage";

    private record Damage(float amount, String blockId) {}

    private final Long2ObjectOpenHashMap<Damage> damage = new Long2ObjectOpenHashMap<>();

    public static SavedData.Factory<BlockHealthData> factory() {
        return new SavedData.Factory<>(BlockHealthData::new, BlockHealthData::load, null);
    }

    public static BlockHealthData get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(factory(), NAME);
    }

    public float addDamage(BlockPos pos, float amount, String blockId) {
        long key = pos.asLong();
        Damage old = damage.get(key);
        float total = amount + (old != null && old.blockId().equals(blockId) ? old.amount() : 0f);
        damage.put(key, new Damage(total, blockId));
        setDirty();
        return total;
    }

    public void remove(BlockPos pos) {
        if (damage.remove(pos.asLong()) != null) setDirty();
    }

    public void clearAll() {
        if (!damage.isEmpty()) {
            damage.clear();
            setDirty();
        }
    }

    private static BlockHealthData load(CompoundTag tag, HolderLookup.Provider registries) {
        BlockHealthData data = new BlockHealthData();
        ListTag list = tag.getList("entries", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag e = list.getCompound(i);
            data.damage.put(e.getLong("pos"), new Damage(e.getFloat("dmg"), e.getString("block")));
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        for (Long2ObjectOpenHashMap.Entry<Damage> e : damage.long2ObjectEntrySet()) {
            CompoundTag c = new CompoundTag();
            c.putLong("pos", e.getLongKey());
            c.putFloat("dmg", e.getValue().amount());
            c.putString("block", e.getValue().blockId());
            list.add(c);
        }
        tag.put("entries", list);
        return tag;
    }
}