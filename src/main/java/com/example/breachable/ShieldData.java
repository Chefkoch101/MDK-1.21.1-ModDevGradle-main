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
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.fml.ModList;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/** Per-dimension store of placed deployable shields. */
public class ShieldData extends SavedData {
    private static final String NAME = "breachable_deployable_shields";

    public record PlacedShield(int id, Direction facing, BlockPos bottomPos, BlockPos topPos) {}

    private int nextId = 1;
    private final Int2ObjectOpenHashMap<PlacedShield> shields = new Int2ObjectOpenHashMap<>();
    private final Long2IntOpenHashMap posToId = new Long2IntOpenHashMap();
    @Nullable
    private transient ServerLevel boundLevel;

    public ShieldData() {
        posToId.defaultReturnValue(-1);
    }

    public static SavedData.Factory<ShieldData> factory() {
        return new SavedData.Factory<>(ShieldData::new, ShieldData::load, null);
    }

    public static ShieldData get(ServerLevel level) {
        ShieldData data = level.getDataStorage().computeIfAbsent(factory(), NAME);
        data.boundLevel = level;
        return data;
    }

    public PlacedShield registerShield(Direction facing, BlockPos bottomPos) {
        int id = nextId++;
        BlockPos immBottom = bottomPos.immutable();
        BlockPos immTop = immBottom.above();

        ResetData.recordStateIfAbsent(boundLevel, immBottom, Blocks.AIR.defaultBlockState(), null);
        ResetData.recordStateIfAbsent(boundLevel, immTop, Blocks.AIR.defaultBlockState(), null);

        PlacedShield shield = new PlacedShield(id, facing, immBottom, immTop);
        shields.put(id, shield);
        posToId.put(immBottom.asLong(), id);
        posToId.put(immTop.asLong(), id);
        setDirty();
        return shield;
    }

    public boolean isShieldBlock(BlockPos pos) {
        int id = posToId.get(pos.asLong());
        if (id < 0) return false;
        return isValidInWorld(pos, id);
    }

    @Nullable
    public PlacedShield getAt(BlockPos pos) {
        int id = posToId.get(pos.asLong());
        if (id < 0) return null;
        if (!isValidInWorld(pos, id)) return null;
        return shields.get(id);
    }

    public List<PlacedShield> getAllShields() {
        List<PlacedShield> list = new ArrayList<>();
        for (PlacedShield s : new ArrayList<>(shields.values())) {
            if (isValidInWorld(s.bottomPos(), s.id())) {
                list.add(s);
            }
        }
        return list;
    }

    private boolean isValidInWorld(BlockPos pos, int id) {
        if (boundLevel == null || !boundLevel.isLoaded(pos)) return true;
        BlockState state = boundLevel.getBlockState(pos);
        boolean invalid = state.isAir()
                || (BreachConfig.ENABLE_CHISEL_HOLES.get()
                && ModList.get().isLoaded("chiselsandbits")
                && !BuiltInRegistries.BLOCK.getKey(state.getBlock()).getNamespace().equals("chiselsandbits"));
        if (invalid) {
            removeShield(id);
            return false;
        }
        return true;
    }

    @Nullable
    public PlacedShield removeShield(int id) {
        PlacedShield removed = shields.remove(id);
        if (removed != null) {
            posToId.remove(removed.bottomPos().asLong());
            posToId.remove(removed.topPos().asLong());
            setDirty();
        }
        return removed;
    }

    public void clearAll() {
        if (!shields.isEmpty() || !posToId.isEmpty()) {
            shields.clear();
            posToId.clear();
            setDirty();
        }
    }

    public int getCount() {
        return shields.size();
    }

    private static ShieldData load(CompoundTag tag, HolderLookup.Provider registries) {
        ShieldData data = new ShieldData();
        data.nextId = Math.max(1, tag.getInt("nextId"));
        ListTag list = tag.getList("shields", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag c = list.getCompound(i);
            int id = c.getInt("id");
            Direction facing = Direction.from3DDataValue(c.getInt("facing"));
            BlockPos bottom = BlockPos.of(c.getLong("bottom"));
            BlockPos top = bottom.above();
            PlacedShield s = new PlacedShield(id, facing, bottom, top);
            data.shields.put(id, s);
            data.posToId.put(bottom.asLong(), id);
            data.posToId.put(top.asLong(), id);
            if (id >= data.nextId) data.nextId = id + 1;
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putInt("nextId", nextId);
        ListTag list = new ListTag();
        for (PlacedShield s : shields.values()) {
            CompoundTag c = new CompoundTag();
            c.putInt("id", s.id());
            c.putInt("facing", s.facing().get3DDataValue());
            c.putLong("bottom", s.bottomPos().asLong());
            list.add(c);
        }
        tag.put("shields", list);
        return tag;
    }
}