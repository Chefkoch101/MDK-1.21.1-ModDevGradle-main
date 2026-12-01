package com.example.breachable;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.fml.ModList;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/** Per-dimension store of placed RF signal jammers. */
public class MuteData extends SavedData {
    private static final String NAME = "breachable_mute_jammers";
    private final LongOpenHashSet jammers = new LongOpenHashSet();
    @Nullable
    private transient ServerLevel boundLevel;

    public MuteData() {}

    public static SavedData.Factory<MuteData> factory() {
        return new SavedData.Factory<>(MuteData::new, MuteData::load, null);
    }

    public static MuteData get(ServerLevel level) {
        MuteData data = level.getDataStorage().computeIfAbsent(factory(), NAME);
        data.boundLevel = level;
        return data;
    }

    public void addJammer(BlockPos pos) {
        ResetData.recordStateIfAbsent(boundLevel, pos, Blocks.AIR.defaultBlockState(), null);
        jammers.add(pos.asLong());
        setDirty();
    }

    public boolean isJammer(BlockPos pos) {
        if (!jammers.contains(pos.asLong())) return false;
        if (boundLevel != null && boundLevel.isLoaded(pos)) {
            BlockState state = boundLevel.getBlockState(pos);
            boolean invalid = state.isAir()
                    || (BreachConfig.ENABLE_CHISEL_HOLES.get()
                    && ModList.get().isLoaded("chiselsandbits")
                    && !BuiltInRegistries.BLOCK.getKey(state.getBlock()).getNamespace().equals("chiselsandbits"));
            if (invalid) {
                removeJammer(pos);
                return false;
            }
        }
        return true;
    }

    public boolean removeJammer(BlockPos pos) {
        boolean removed = jammers.remove(pos.asLong());
        if (removed) setDirty();
        return removed;
    }

    public List<BlockPos> getAllJammers() {
        List<BlockPos> list = new ArrayList<>(jammers.size());
        for (long packed : jammers) {
            list.add(BlockPos.of(packed));
        }
        return list;
    }

    public void clearAll() {
        if (!jammers.isEmpty()) {
            jammers.clear();
            setDirty();
        }
    }

    public int getCount() {
        return jammers.size();
    }

    private static MuteData load(CompoundTag tag, HolderLookup.Provider registries) {
        MuteData data = new MuteData();
        for (long packed : tag.getLongArray("jammers")) {
            data.jammers.add(packed);
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putLongArray("jammers", jammers.toLongArray());
        return tag;
    }
}