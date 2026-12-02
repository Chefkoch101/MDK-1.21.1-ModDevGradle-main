package com.example.breachable;

import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.saveddata.SavedData;
import org.jetbrains.annotations.Nullable;

/** Snapshots original block states per dimension so /breach reset can restore the map. */
public class ResetData extends SavedData {
    private static final String NAME = "breachable_reset_snapshot";

    private record SavedBlock(BlockState state, @Nullable CompoundTag beTag) {}

    private final Long2ObjectOpenHashMap<SavedBlock> originals = new Long2ObjectOpenHashMap<>();

    public ResetData() {}

    public static SavedData.Factory<ResetData> factory() {
        return new SavedData.Factory<>(ResetData::new, ResetData::load, null);
    }

    public static ResetData get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(factory(), NAME);
    }

    public static void recordOriginal(@Nullable ServerLevel level, BlockPos pos) {
        if (level == null || !BreachConfig.ENABLE_AUTO_RESET_TRACKING.get()) return;
        get(level).recordCurrent(level, pos);
    }

    public static void recordStateIfAbsent(
            @Nullable ServerLevel level,
            BlockPos pos,
            BlockState state,
            @Nullable CompoundTag beTag
    ) {
        if (level == null || !BreachConfig.ENABLE_AUTO_RESET_TRACKING.get()) return;
        get(level).putIfAbsent(pos, state, beTag);
    }

    private void recordCurrent(ServerLevel level, BlockPos pos) {
        long key = pos.asLong();
        if (originals.containsKey(key)) return;
        if (originals.size() >= BreachConfig.RESET_MAX_TRACKED_BLOCKS.get()) return;

        BlockState state = level.getBlockState(pos);
        BlockEntity be = level.getBlockEntity(pos);
        CompoundTag beTag = be != null ? be.saveWithoutMetadata(level.registryAccess()) : null;
        originals.put(key, new SavedBlock(state, beTag));
        setDirty();
    }

    private void putIfAbsent(BlockPos pos, BlockState state, @Nullable CompoundTag beTag) {
        long key = pos.asLong();
        if (originals.containsKey(key)) return;
        if (originals.size() >= BreachConfig.RESET_MAX_TRACKED_BLOCKS.get()) return;

        originals.put(key, new SavedBlock(state, beTag != null ? beTag.copy() : null));
        setDirty();
    }

    public static void clearAllModData(ServerLevel level) {
        ThermiteManager.clearActiveCharges(level);
        BreachChargeManager.clearArmedCharges(level);
        BanditManager.clearEmpDisabled(level);
        MuteManager.clearEmpDisabled(level);
        EntryTrapManager.clearEmpDisabled(level);
        RazorWireManager.clearRuntimeCaches();
        PulseSensorManager.clearStates();
        TacticalScannerManager.clearStates();
        RappelManager.clearAll(level);
        DroneManager.clearAllDrones(level);
        SignalHackerManager.clearAll();
        ClusterChargeManager.clearAll(level);
        GasManager.clearAll(level);
        TwinShellManager.clearAll(level);
        SilentStepManager.clearAll(level);
        FootprintManager.clearAll(level);
        SquadManager.clearAll(level);
        MatchManager.clearRuntimeState(level);

        BarricadeData.get(level).clearAll();
        ReinforcementData.get(level).clearAll();
        MiraData.get(level).clearAll();
        MiraManager.syncAllToLevel(level);
        BanditData.get(level).clearAll();
        MuteData.get(level).clearAll();
        BreachChargeData.get(level).clearAll();
        ThermiteData.get(level).clearAll();
        ShieldData.get(level).clearAll();
        RazorWireData.get(level).clearAll();
        EntryTrapData.get(level).clearAll();
        FoamData.get(level).clearAll();
        BlockHealthData.get(level).clearAll();
    }

    public int restoreAll(ServerLevel level) {
        clearAllModData(level);

        int restored = 0;
        int flags = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

        for (Long2ObjectMap.Entry<SavedBlock> entry : originals.long2ObjectEntrySet()) {
            BlockPos pos = BlockPos.of(entry.getLongKey());
            SavedBlock saved = entry.getValue();

            level.destroyBlockProgress(pos.hashCode(), pos, -1);
            level.setBlock(pos, saved.state(), flags);

            if (saved.beTag() != null) {
                BlockEntity be = level.getBlockEntity(pos);
                if (be != null) {
                    be.loadWithComponents(saved.beTag().copy(), level.registryAccess());
                    be.setChanged();
                    level.sendBlockUpdated(pos, saved.state(), saved.state(), 3);
                }
            }
            restored++;
        }

        originals.clear();
        setDirty();
        return restored;
    }

    public void clearTrackedOnly() {
        if (!originals.isEmpty()) {
            originals.clear();
            setDirty();
        }
    }

    public int getTrackedCount() {
        return originals.size();
    }

    private static ResetData load(CompoundTag tag, HolderLookup.Provider registries) {
        ResetData data = new ResetData();
        var blockLookup = registries.lookupOrThrow(Registries.BLOCK);
        ListTag list = tag.getList("blocks", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag c = list.getCompound(i);
            long packed = c.getLong("p");
            BlockState state = NbtUtils.readBlockState(blockLookup, c.getCompound("s"));
            CompoundTag beTag = c.contains("be", Tag.TAG_COMPOUND) ? c.getCompound("be") : null;
            data.originals.put(packed, new SavedBlock(state, beTag));
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        for (Long2ObjectMap.Entry<SavedBlock> entry : originals.long2ObjectEntrySet()) {
            CompoundTag c = new CompoundTag();
            c.putLong("p", entry.getLongKey());
            c.put("s", NbtUtils.writeBlockState(entry.getValue().state()));
            if (entry.getValue().beTag() != null) {
                c.put("be", entry.getValue().beTag().copy());
            }
            list.add(c);
        }
        tag.put("blocks", list);
        return tag;
    }
}
