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

/** Per-dimension store of placed shock batteries. */
public class BanditData extends SavedData {
    private static final String NAME = "breachable_bandit_batteries";
    private final LongOpenHashSet batteries = new LongOpenHashSet();
    @Nullable
    private transient ServerLevel boundLevel;

    public BanditData() {}

    public static SavedData.Factory<BanditData> factory() {
        return new SavedData.Factory<>(BanditData::new, BanditData::load, null);
    }

    public static BanditData get(ServerLevel level) {
        BanditData data = level.getDataStorage().computeIfAbsent(factory(), NAME);
        data.boundLevel = level;
        return data;
    }

    public void addBattery(BlockPos pos) {
        ResetData.recordStateIfAbsent(boundLevel, pos, Blocks.AIR.defaultBlockState(), null);
        batteries.add(pos.asLong());
        setDirty();
    }

    public boolean isBattery(BlockPos pos) {
        if (!batteries.contains(pos.asLong())) return false;
        if (boundLevel != null && boundLevel.isLoaded(pos)) {
            BlockState state = boundLevel.getBlockState(pos);
            boolean invalid = state.isAir()
                    || (BreachConfig.ENABLE_CHISEL_HOLES.get()
                    && ModList.get().isLoaded("chiselsandbits")
                    && !BuiltInRegistries.BLOCK.getKey(state.getBlock()).getNamespace().equals("chiselsandbits"));
            if (invalid) {
                removeBattery(pos);
                return false;
            }
        }
        return true;
    }

    public boolean removeBattery(BlockPos pos) {
        boolean removed = batteries.remove(pos.asLong());
        if (removed) setDirty();
        return removed;
    }

    public List<BlockPos> getAllBatteries() {
        List<BlockPos> list = new ArrayList<>(batteries.size());
        for (long packed : batteries) {
            list.add(BlockPos.of(packed));
        }
        return list;
    }

    public void clearAll() {
        if (!batteries.isEmpty()) {
            batteries.clear();
            setDirty();
        }
    }

    public int getCount() {
        return batteries.size();
    }

    private static BanditData load(CompoundTag tag, HolderLookup.Provider registries) {
        BanditData data = new BanditData();
        for (long packed : tag.getLongArray("batteries")) {
            data.batteries.add(packed);
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putLongArray("batteries", batteries.toLongArray());
        return tag;
    }
}