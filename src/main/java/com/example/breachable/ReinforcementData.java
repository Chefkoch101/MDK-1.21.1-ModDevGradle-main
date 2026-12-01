package com.example.breachable;

import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.saveddata.SavedData;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Per-dimension store of reinforced wall panels and their original underlying blocks. */
public class ReinforcementData extends SavedData {
    private static final String NAME = "breachable_reinforcements";

    public static final class ReinforcementGroup {
        private final int id;
        private final Direction frontFace;
        private final Set<BlockPos> blocks;
        private final Map<BlockPos, ResourceLocation> originalBlocks;

        public ReinforcementGroup(int id, Direction frontFace, Set<BlockPos> blocks, Map<BlockPos, ResourceLocation> originalBlocks) {
            this.id = id;
            this.frontFace = frontFace;
            this.blocks = blocks;
            this.originalBlocks = originalBlocks;
        }

        public int id() { return id; }
        public Direction frontFace() { return frontFace; }
        public Set<BlockPos> blocks() { return blocks; }

        public BlockState getOriginalState(BlockPos pos) {
            ResourceLocation id = originalBlocks.get(pos);
            if (id != null && BuiltInRegistries.BLOCK.containsKey(id)) {
                Block b = BuiltInRegistries.BLOCK.get(id);
                if (b != Blocks.AIR) return b.defaultBlockState();
            }
            return Blocks.STONE.defaultBlockState();
        }
    }

    private int nextId = 1;
    private final Int2ObjectOpenHashMap<ReinforcementGroup> groups = new Int2ObjectOpenHashMap<>();
    private final Long2IntOpenHashMap posToGroup = new Long2IntOpenHashMap();
    @Nullable
    private transient ServerLevel boundLevel;

    public ReinforcementData() {
        posToGroup.defaultReturnValue(-1);
    }

    public static SavedData.Factory<ReinforcementData> factory() {
        return new SavedData.Factory<>(ReinforcementData::new, ReinforcementData::load, null);
    }

    public static ReinforcementData get(ServerLevel level) {
        ReinforcementData data = level.getDataStorage().computeIfAbsent(factory(), NAME);
        data.boundLevel = level;
        return data;
    }

    public ReinforcementGroup registerReinforcement(Map<BlockPos, BlockState> originalStates, Direction frontFace) {
        int id = nextId++;
        Set<BlockPos> set = new HashSet<>();
        Map<BlockPos, ResourceLocation> origMap = new HashMap<>();
        for (Map.Entry<BlockPos, BlockState> entry : originalStates.entrySet()) {
            BlockPos imm = entry.getKey().immutable();
            ResetData.recordStateIfAbsent(boundLevel, imm, entry.getValue(), null);
            set.add(imm);
            posToGroup.put(imm.asLong(), id);
            ResourceLocation blockId = BuiltInRegistries.BLOCK.getKey(entry.getValue().getBlock());
            if (!blockId.getNamespace().equals("chiselsandbits")) {
                origMap.put(imm, blockId);
            }
        }
        ReinforcementGroup group = new ReinforcementGroup(id, frontFace, set, origMap);
        groups.put(id, group);
        setDirty();
        return group;
    }

    public boolean isReinforced(BlockPos pos) {
        return posToGroup.get(pos.asLong()) >= 0;
    }

    @Nullable
    public ReinforcementGroup getAt(BlockPos pos) {
        int id = posToGroup.get(pos.asLong());
        return id >= 0 ? groups.get(id) : null;
    }

    @Nullable
    public ReinforcementGroup getById(int id) {
        return groups.get(id);
    }

    public void removeBlock(BlockPos pos) {
        long key = pos.asLong();
        int id = posToGroup.remove(key);
        if (id < 0) return;
        ReinforcementGroup group = groups.get(id);
        if (group != null) {
            group.blocks.remove(pos);
            group.originalBlocks.remove(pos);
            if (group.blocks.isEmpty()) {
                groups.remove(id);
            }
        }
        setDirty();
    }

    public List<BlockPos> removeGroup(int id) {
        ReinforcementGroup group = groups.remove(id);
        if (group == null) return List.of();
        for (BlockPos p : group.blocks) {
            posToGroup.remove(p.asLong());
        }
        setDirty();
        return new ArrayList<>(group.blocks);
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

    private static ReinforcementData load(CompoundTag tag, HolderLookup.Provider registries) {
        ReinforcementData data = new ReinforcementData();
        data.nextId = Math.max(1, tag.getInt("nextId"));
        ListTag list = tag.getList("groups", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag c = list.getCompound(i);
            int id = c.getInt("id");
            Direction face = Direction.from3DDataValue(c.getInt("face"));
            long[] raw = c.getLongArray("blocks");
            Set<BlockPos> set = new HashSet<>(raw.length);
            for (long packed : raw) {
                BlockPos pos = BlockPos.of(packed);
                set.add(pos);
                data.posToGroup.put(packed, id);
            }
            Map<BlockPos, ResourceLocation> origMap = new HashMap<>();
            ListTag origList = c.getList("orig", Tag.TAG_COMPOUND);
            for (int j = 0; j < origList.size(); j++) {
                CompoundTag o = origList.getCompound(j);
                BlockPos p = BlockPos.of(o.getLong("p"));
                ResourceLocation bid = ResourceLocation.tryParse(o.getString("b"));
                if (bid != null) origMap.put(p, bid);
            }
            if (!set.isEmpty()) {
                data.groups.put(id, new ReinforcementGroup(id, face, set, origMap));
                if (id >= data.nextId) data.nextId = id + 1;
            }
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putInt("nextId", nextId);
        ListTag list = new ListTag();
        for (ReinforcementGroup group : groups.values()) {
            CompoundTag c = new CompoundTag();
            c.putInt("id", group.id);
            c.putInt("face", group.frontFace.get3DDataValue());
            long[] packed = new long[group.blocks.size()];
            int idx = 0;
            for (BlockPos p : group.blocks) {
                packed[idx++] = p.asLong();
            }
            c.putLongArray("blocks", packed);

            ListTag origList = new ListTag();
            for (Map.Entry<BlockPos, ResourceLocation> e : group.originalBlocks.entrySet()) {
                CompoundTag o = new CompoundTag();
                o.putLong("p", e.getKey().asLong());
                o.putString("b", e.getValue().toString());
                origList.add(o);
            }
            c.put("orig", origList);
            list.add(c);
        }
        tag.put("groups", list);
        return tag;
    }
}