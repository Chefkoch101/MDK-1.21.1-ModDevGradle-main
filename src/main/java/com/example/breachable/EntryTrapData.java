package com.example.breachable;

import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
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
import java.util.UUID;

/** Per-dimension store of placed doorway laser traps (mount state, facing, beam axis, team). */
public class EntryTrapData extends SavedData {
    private static final String NAME = "breachable_entry_traps";

    public static final class TrapEntry {
        final BlockPos pos;
        final Direction mountFace;
        final Direction beamDir;
        final int side;
        @Nullable
        UUID ownerUuid;
        String teamName;
        int mountTicksRemaining;
        int mountTotalTicks;
        int triggerTicksRemaining;

        public TrapEntry(
                BlockPos pos,
                Direction mountFace,
                Direction beamDir,
                int side,
                @Nullable UUID ownerUuid,
                String teamName,
                int mountTicksRemaining,
                int mountTotalTicks,
                int triggerTicksRemaining
        ) {
            this.pos = pos.immutable();
            this.mountFace = mountFace;
            this.beamDir = beamDir;
            this.side = side;
            this.ownerUuid = ownerUuid;
            this.teamName = teamName != null ? teamName : "";
            this.mountTicksRemaining = Math.max(0, mountTicksRemaining);
            this.mountTotalTicks = Math.max(1, mountTotalTicks);
            this.triggerTicksRemaining = triggerTicksRemaining;
        }

        public BlockPos pos() { return pos; }
        public Direction mountFace() { return mountFace; }
        public Direction beamDir() { return beamDir; }
        public int side() { return side; }
        public boolean isCornerMounted() { return beamDir != mountFace; }
        @Nullable public UUID ownerUuid() { return ownerUuid; }
        public String teamName() { return teamName; }
        public boolean isArmed() { return mountTicksRemaining <= 0; }
        public boolean isTriggered() { return triggerTicksRemaining >= 0; }

        public void setOwnerAndTeam(@Nullable UUID newOwner, String newTeam) {
            this.ownerUuid = newOwner;
            this.teamName = newTeam != null ? newTeam : "";
        }
    }

    private final Long2ObjectOpenHashMap<TrapEntry> traps = new Long2ObjectOpenHashMap<>();
    @Nullable
    private transient ServerLevel boundLevel;

    public EntryTrapData() {}

    public static SavedData.Factory<EntryTrapData> factory() {
        return new SavedData.Factory<>(EntryTrapData::new, EntryTrapData::load, null);
    }

    public static EntryTrapData get(ServerLevel level) {
        EntryTrapData data = level.getDataStorage().computeIfAbsent(factory(), NAME);
        data.boundLevel = level;
        return data;
    }

    public TrapEntry addTrap(
            BlockPos pos,
            Direction mountFace,
            Direction beamDir,
            int side,
            @Nullable UUID ownerUuid,
            @Nullable String teamName,
            int mountTicks
    ) {
        BlockPos imm = pos.immutable();
        ResetData.recordStateIfAbsent(boundLevel, imm, Blocks.AIR.defaultBlockState(), null);
        TrapEntry entry = new TrapEntry(
                imm,
                mountFace,
                beamDir,
                side,
                ownerUuid,
                teamName != null ? teamName : "",
                mountTicks,
                mountTicks,
                -1
        );
        traps.put(imm.asLong(), entry);
        setDirty();
        return entry;
    }

    public boolean isTrap(BlockPos pos) {
        long key = pos.asLong();
        if (!traps.containsKey(key)) return false;
        return isValidInWorld(pos, key);
    }

    @Nullable
    public TrapEntry getAt(BlockPos pos) {
        long key = pos.asLong();
        TrapEntry entry = traps.get(key);
        if (entry == null) return null;
        return isValidInWorld(pos, key) ? entry : null;
    }

    public List<TrapEntry> getAllTraps() {
        List<TrapEntry> list = new ArrayList<>();
        for (long packed : traps.keySet().toLongArray()) {
            BlockPos pos = BlockPos.of(packed);
            TrapEntry e = traps.get(packed);
            if (e != null && isValidInWorld(pos, packed)) {
                list.add(e);
            }
        }
        return list;
    }

    private boolean isValidInWorld(BlockPos pos, long key) {
        if (boundLevel == null || !boundLevel.isLoaded(pos)) return true;
        if (boundLevel.getBlockState(pos).getBlock() instanceof EntryTrapBlock) {
            return true;
        }
        traps.remove(key);
        setDirty();
        return false;
    }

    public boolean removeTrap(BlockPos pos) {
        boolean removed = traps.remove(pos.asLong()) != null;
        if (removed) setDirty();
        return removed;
    }

    public void markDirty() {
        setDirty();
    }

    public void clearAll() {
        if (!traps.isEmpty()) {
            traps.clear();
            setDirty();
        }
    }

    public int getCount() {
        return traps.size();
    }

    private static EntryTrapData load(CompoundTag tag, HolderLookup.Provider registries) {
        EntryTrapData data = new EntryTrapData();
        ListTag list = tag.getList("traps", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag c = list.getCompound(i);
            BlockPos pos = BlockPos.of(c.getLong("p"));
            Direction mountFace = Direction.from3DDataValue(c.getInt("f"));
            if (!mountFace.getAxis().isHorizontal()) mountFace = Direction.NORTH;
            Direction beamDir = c.contains("b") ? Direction.from3DDataValue(c.getInt("b")) : mountFace;
            if (!beamDir.getAxis().isHorizontal()) beamDir = mountFace;
            int side = Math.max(0, Math.min(2, c.getInt("s")));
            UUID owner = c.hasUUID("o") ? c.getUUID("o") : null;
            String team = c.getString("t");
            int mountRem = c.getInt("m");
            int mountTot = Math.max(1, c.getInt("mt"));
            data.traps.put(pos.asLong(), new TrapEntry(pos, mountFace, beamDir, side, owner, team, mountRem, mountTot, -1));
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        for (Long2ObjectMap.Entry<TrapEntry> e : traps.long2ObjectEntrySet()) {
            TrapEntry t = e.getValue();
            CompoundTag c = new CompoundTag();
            c.putLong("p", t.pos.asLong());
            c.putInt("f", t.mountFace.get3DDataValue());
            c.putInt("b", t.beamDir.get3DDataValue());
            c.putInt("s", t.side);
            if (t.ownerUuid != null) c.putUUID("o", t.ownerUuid);
            if (!t.teamName.isEmpty()) c.putString("t", t.teamName);
            c.putInt("m", t.mountTicksRemaining);
            c.putInt("mt", t.mountTotalTicks);
            list.add(c);
        }
        tag.put("traps", list);
        return tag;
    }
}
