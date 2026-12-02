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
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.saveddata.SavedData;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/** Per-dimension store of placed one-way armored mirrors. */
public class MiraData extends SavedData {
    private static final String NAME = "breachable_mira_windows";

    public static final class MiraWindow {
        private final int id;
        private final Direction frontFace;
        private final BlockPos canisterPos;
        private boolean popped;
        private final List<BlockPos> blocks;

        public MiraWindow(int id, Direction frontFace, BlockPos canisterPos, boolean popped, List<BlockPos> blocks) {
            this.id = id;
            this.frontFace = frontFace;
            this.canisterPos = canisterPos.immutable();
            this.popped = popped;
            this.blocks = new ArrayList<>(blocks);
        }

        public int id() { return id; }
        public Direction frontFace() { return frontFace; }
        public BlockPos canisterPos() { return canisterPos; }
        public boolean popped() { return popped; }
        public List<BlockPos> blocks() { return blocks; }
    }

    private int nextId = 1;
    private final Int2ObjectOpenHashMap<MiraWindow> windows = new Int2ObjectOpenHashMap<>();
    private final Long2IntOpenHashMap posToWindow = new Long2IntOpenHashMap();
    @Nullable
    private transient ServerLevel boundLevel;

    public MiraData() {
        posToWindow.defaultReturnValue(-1);
    }

    public static SavedData.Factory<MiraData> factory() {
        return new SavedData.Factory<>(MiraData::new, MiraData::load, null);
    }

    public static MiraData get(ServerLevel level) {
        MiraData data = level.getDataStorage().computeIfAbsent(factory(), NAME);
        data.boundLevel = level;
        return data;
    }

    public MiraWindow registerWindow(Direction frontFace, BlockPos canisterPos, List<BlockPos> positions) {
        int id = nextId++;
        List<BlockPos> list = new ArrayList<>(positions.size());
        for (BlockPos p : positions) {
            BlockPos imm = p.immutable();
            ResetData.recordOriginal(boundLevel, imm);
            list.add(imm);
            posToWindow.put(imm.asLong(), id);
        }
        MiraWindow win = new MiraWindow(id, frontFace, canisterPos, false, list);
        windows.put(id, win);
        setDirty();
        return win;
    }

    public boolean isMiraBlock(BlockPos pos) {
        if (posToWindow.get(pos.asLong()) < 0) return false;
        return isValidInWorld(pos);
    }

    @Nullable
    public MiraWindow getAt(BlockPos pos) {
        int id = posToWindow.get(pos.asLong());
        if (id < 0) return null;
        if (!isValidInWorld(pos)) return null;
        return windows.get(id);
    }

    @Nullable
    public MiraWindow getById(int id) {
        return windows.get(id);
    }

    private boolean isValidInWorld(BlockPos pos) {
        if (boundLevel == null || !boundLevel.isLoaded(pos)) return true;
        BlockState state = boundLevel.getBlockState(pos);
        if (BuiltInRegistries.BLOCK.getKey(state.getBlock()).getNamespace().equals("chiselsandbits")) {
            return true;
        }
        removeBlock(pos);
        return false;
    }

    public void markPopped(int id) {
        MiraWindow w = windows.get(id);
        if (w != null) {
            w.popped = true;
            setDirty();
        }
    }

    public void removeBlock(BlockPos pos) {
        int id = posToWindow.remove(pos.asLong());
        if (id < 0) return;
        MiraWindow w = windows.get(id);
        if (w != null) {
            w.blocks.remove(pos);
            if (w.blocks.isEmpty()) {
                windows.remove(id);
            }
        }
        setDirty();
    }

    public List<BlockPos> removeWindow(int id) {
        MiraWindow w = windows.remove(id);
        if (w == null) return List.of();
        for (BlockPos p : w.blocks) {
            posToWindow.remove(p.asLong());
        }
        setDirty();
        return new ArrayList<>(w.blocks);
    }

    public void clearAll() {
        if (!windows.isEmpty() || !posToWindow.isEmpty()) {
            windows.clear();
            posToWindow.clear();
            setDirty();
        }
    }

    public List<MiraWindow> getAllWindows() {
        return new ArrayList<>(windows.values());
    }

    public int getWindowCount() {
        return windows.size();
    }

    private static MiraData load(CompoundTag tag, HolderLookup.Provider registries) {
        MiraData data = new MiraData();
        data.nextId = Math.max(1, tag.getInt("nextId"));
        ListTag list = tag.getList("windows", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag c = list.getCompound(i);
            int id = c.getInt("id");
            Direction face = Direction.from3DDataValue(c.getInt("face"));
            BlockPos canisterPos = BlockPos.of(c.getLong("canister"));
            boolean popped = c.getBoolean("popped");
            long[] raw = c.getLongArray("blocks");
            List<BlockPos> blocks = new ArrayList<>(raw.length);
            for (long packed : raw) {
                BlockPos p = BlockPos.of(packed);
                blocks.add(p);
                data.posToWindow.put(packed, id);
            }
            if (!blocks.isEmpty()) {
                data.windows.put(id, new MiraWindow(id, face, canisterPos, popped, blocks));
                if (id >= data.nextId) data.nextId = id + 1;
            }
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putInt("nextId", nextId);
        ListTag list = new ListTag();
        for (MiraWindow w : windows.values()) {
            CompoundTag c = new CompoundTag();
            c.putInt("id", w.id);
            c.putInt("face", w.frontFace.get3DDataValue());
            c.putLong("canister", w.canisterPos.asLong());
            c.putBoolean("popped", w.popped);
            long[] packed = new long[w.blocks.size()];
            for (int i = 0; i < w.blocks.size(); i++) {
                packed[i] = w.blocks.get(i).asLong();
            }
            c.putLongArray("blocks", packed);
            list.add(c);
        }
        tag.put("windows", list);
        return tag;
    }
}