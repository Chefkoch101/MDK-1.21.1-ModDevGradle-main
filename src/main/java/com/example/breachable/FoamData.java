package com.example.breachable;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;
import org.jetbrains.annotations.Nullable;

/** Per-dimension store of blocks created or patched by the foam launcher. */
public class FoamData extends SavedData {
    private static final String NAME = "breachable_foam_blocks";
    private final LongOpenHashSet foamBlocks = new LongOpenHashSet();
    @Nullable
    private transient ServerLevel boundLevel;

    public FoamData() {}

    public static SavedData.Factory<FoamData> factory() {
        return new SavedData.Factory<>(FoamData::new, FoamData::load, null);
    }

    public static FoamData get(ServerLevel level) {
        FoamData data = level.getDataStorage().computeIfAbsent(factory(), NAME);
        data.boundLevel = level;
        return data;
    }

    public void addFoamBlock(BlockPos pos) {
        foamBlocks.add(pos.asLong());
        setDirty();
    }

    public boolean isFoamBlock(BlockPos pos) {
        if (!foamBlocks.contains(pos.asLong())) return false;
        if (boundLevel != null && boundLevel.isLoaded(pos) && boundLevel.getBlockState(pos).isAir()) {
            removeFoamBlock(pos);
            return false;
        }
        return true;
    }

    public boolean removeFoamBlock(BlockPos pos) {
        boolean removed = foamBlocks.remove(pos.asLong());
        if (removed) setDirty();
        return removed;
    }

    public void clearAll() {
        if (!foamBlocks.isEmpty()) {
            foamBlocks.clear();
            setDirty();
        }
    }

    public int getCount() {
        return foamBlocks.size();
    }

    private static FoamData load(CompoundTag tag, HolderLookup.Provider registries) {
        FoamData data = new FoamData();
        for (long packed : tag.getLongArray("foam")) {
            data.foamBlocks.add(packed);
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putLongArray("foam", foamBlocks.toLongArray());
        return tag;
    }
}