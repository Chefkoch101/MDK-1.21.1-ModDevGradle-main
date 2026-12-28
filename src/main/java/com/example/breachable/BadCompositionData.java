package com.example.breachable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public final class BadCompositionData extends SavedData {
    private static final String DATA_NAME = "breachable_bad_compositions";

    public static final class ScoreEntry {
        public final BlockPos pos;
        public final Direction facing;
        @Nullable public UUID ownerUuid;
        public String teamName;
        public boolean completed;
        public long empDisabledUntilTick;

        public ScoreEntry(BlockPos pos, Direction facing, @Nullable UUID ownerUuid, String teamName, boolean completed, long empDisabledUntilTick) {
            this.pos = pos.immutable();
            this.facing = facing != null && facing.getAxis().isHorizontal() ? facing : Direction.NORTH;
            this.ownerUuid = ownerUuid;
            this.teamName = teamName == null ? "" : teamName;
            this.completed = completed;
            this.empDisabledUntilTick = empDisabledUntilTick;
        }
    }

    private final Map<Long, ScoreEntry> scores = new HashMap<>();

    public BadCompositionData() {}

    public static BadCompositionData get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(
                new SavedData.Factory<>(BadCompositionData::new, BadCompositionData::load, null),
                DATA_NAME
        );
    }

    public static BadCompositionData load(CompoundTag tag, HolderLookup.Provider registries) {
        BadCompositionData data = new BadCompositionData();
        ListTag list = tag.getList("scores", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag t = list.getCompound(i);
            BlockPos pos = new BlockPos(t.getInt("x"), t.getInt("y"), t.getInt("z"));
            Direction dir = Direction.from2DDataValue(t.getInt("facing"));
            UUID owner = t.hasUUID("owner") ? t.getUUID("owner") : null;
            String team = t.getString("team");
            boolean completed = t.getBoolean("completed");
            long empUntil = t.getLong("empUntil");
            data.scores.put(pos.asLong(), new ScoreEntry(pos, dir, owner, team, completed, empUntil));
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        for (ScoreEntry e : scores.values()) {
            CompoundTag t = new CompoundTag();
            t.putInt("x", e.pos.getX());
            t.putInt("y", e.pos.getY());
            t.putInt("z", e.pos.getZ());
            t.putInt("facing", e.facing.get2DDataValue());
            if (e.ownerUuid != null) t.putUUID("owner", e.ownerUuid);
            t.putString("team", e.teamName);
            t.putBoolean("completed", e.completed);
            t.putLong("empUntil", e.empDisabledUntilTick);
            list.add(t);
        }
        tag.put("scores", list);
        return tag;
    }

    public boolean isScore(BlockPos pos) {
        return scores.containsKey(pos.asLong());
    }

    @Nullable
    public ScoreEntry getAt(BlockPos pos) {
        return scores.get(pos.asLong());
    }

    public Collection<ScoreEntry> getAll() {
        return new ArrayList<>(scores.values());
    }

    public int getCount() {
        return scores.size();
    }

    public void addScore(BlockPos pos, Direction facing, @Nullable UUID ownerUuid, String teamName) {
        scores.put(pos.asLong(), new ScoreEntry(pos, facing, ownerUuid, teamName, false, 0L));
        setDirty();
    }

    @Nullable
    public ScoreEntry removeScore(BlockPos pos) {
        ScoreEntry removed = scores.remove(pos.asLong());
        if (removed != null) setDirty();
        return removed;
    }

    public void clearAll() {
        if (!scores.isEmpty()) {
            scores.clear();
            setDirty();
        }
    }
}
