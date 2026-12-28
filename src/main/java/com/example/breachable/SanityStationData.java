package com.example.breachable;

import net.minecraft.core.BlockPos;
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

public final class SanityStationData extends SavedData {
    private static final String DATA_NAME = "breachable_sanity_stations";

    public static final class StationEntry {
        public final BlockPos pos;
        @Nullable public UUID ownerUuid;
        public String teamName;
        public float hp;
        public long empDisabledUntilTick;

        public StationEntry(BlockPos pos, @Nullable UUID ownerUuid, String teamName, float hp, long empDisabledUntilTick) {
            this.pos = pos.immutable();
            this.ownerUuid = ownerUuid;
            this.teamName = teamName == null ? "" : teamName;
            this.hp = hp;
            this.empDisabledUntilTick = empDisabledUntilTick;
        }

        public void setOwnerAndTeam(@Nullable UUID newOwner, String newTeam) {
            this.ownerUuid = newOwner;
            this.teamName = newTeam != null ? newTeam : "";
        }
    }

    private final Map<Long, StationEntry> stations = new HashMap<>();

    public SanityStationData() {}

    public static SanityStationData get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(
                new SavedData.Factory<>(SanityStationData::new, SanityStationData::load, null),
                DATA_NAME
        );
    }

    public static SanityStationData load(CompoundTag tag, HolderLookup.Provider registries) {
        SanityStationData data = new SanityStationData();
        ListTag list = tag.getList("stations", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag t = list.getCompound(i);
            BlockPos pos = new BlockPos(t.getInt("x"), t.getInt("y"), t.getInt("z"));
            UUID owner = t.hasUUID("owner") ? t.getUUID("owner") : null;
            String team = t.getString("team");
            float hp = t.contains("hp") ? t.getFloat("hp") : 20.0F;
            long empUntil = t.getLong("empUntil");
            data.stations.put(pos.asLong(), new StationEntry(pos, owner, team, hp, empUntil));
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        for (StationEntry e : stations.values()) {
            CompoundTag t = new CompoundTag();
            t.putInt("x", e.pos.getX());
            t.putInt("y", e.pos.getY());
            t.putInt("z", e.pos.getZ());
            if (e.ownerUuid != null) t.putUUID("owner", e.ownerUuid);
            t.putString("team", e.teamName);
            t.putFloat("hp", e.hp);
            t.putLong("empUntil", e.empDisabledUntilTick);
            list.add(t);
        }
        tag.put("stations", list);
        return tag;
    }

    public void markDirty() { setDirty(); }

    public void addStation(BlockPos pos, @Nullable UUID ownerUuid, String teamName, float hp) {
        stations.put(pos.asLong(), new StationEntry(pos, ownerUuid, teamName, hp, 0L));
        setDirty();
    }

    @Nullable
    public StationEntry getStation(BlockPos pos) {
        return stations.get(pos.asLong());
    }

    public boolean isStation(BlockPos pos) {
        return stations.containsKey(pos.asLong());
    }

    @Nullable
    public StationEntry removeStation(BlockPos pos) {
        StationEntry removed = stations.remove(pos.asLong());
        if (removed != null) setDirty();
        return removed;
    }

    public Collection<StationEntry> getAll() {
        return new ArrayList<>(stations.values());
    }

    public int getCount() {
        return stations.size();
    }

    public void clearAll() {
        if (!stations.isEmpty()) {
            stations.clear();
            setDirty();
        }
    }
}
