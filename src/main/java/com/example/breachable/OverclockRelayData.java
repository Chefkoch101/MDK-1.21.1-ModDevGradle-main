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

public final class OverclockRelayData extends SavedData {
    private static final String DATA_NAME = "breachable_overclock_relays";

    public static final class RelayEntry {
        public final BlockPos pos;
        @Nullable public UUID ownerUuid;
        public String teamName;
        public float hp;
        public long empDisabledUntilTick;

        public RelayEntry(BlockPos pos, @Nullable UUID ownerUuid, String teamName, float hp, long empDisabledUntilTick) {
            this.pos = pos.immutable();
            this.ownerUuid = ownerUuid;
            this.teamName = teamName == null ? "" : teamName;
            this.hp = hp;
            this.empDisabledUntilTick = empDisabledUntilTick;
        }
    }

    private final Map<Long, RelayEntry> relays = new HashMap<>();

    public OverclockRelayData() {}

    public static OverclockRelayData get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(
                new SavedData.Factory<>(OverclockRelayData::new, OverclockRelayData::load, null),
                DATA_NAME
        );
    }

    public static OverclockRelayData load(CompoundTag tag, HolderLookup.Provider registries) {
        OverclockRelayData data = new OverclockRelayData();
        ListTag list = tag.getList("relays", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag t = list.getCompound(i);
            BlockPos pos = new BlockPos(t.getInt("x"), t.getInt("y"), t.getInt("z"));
            UUID owner = t.hasUUID("owner") ? t.getUUID("owner") : null;
            String team = t.getString("team");
            float hp = t.contains("hp") ? t.getFloat("hp") : 22.0F;
            long empUntil = t.getLong("empUntil");
            data.relays.put(pos.asLong(), new RelayEntry(pos, owner, team, hp, empUntil));
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        for (RelayEntry e : relays.values()) {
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
        tag.put("relays", list);
        return tag;
    }

    public boolean isRelay(BlockPos pos) {
        return relays.containsKey(pos.asLong());
    }

    @Nullable
    public RelayEntry getAt(BlockPos pos) {
        return relays.get(pos.asLong());
    }

    public Collection<RelayEntry> getAll() {
        return new ArrayList<>(relays.values());
    }

    public int getCount() {
        return relays.size();
    }

    public void addRelay(BlockPos pos, @Nullable UUID ownerUuid, String teamName, float hp) {
        relays.put(pos.asLong(), new RelayEntry(pos, ownerUuid, teamName, hp, 0L));
        setDirty();
    }

    @Nullable
    public RelayEntry removeRelay(BlockPos pos) {
        RelayEntry removed = relays.remove(pos.asLong());
        if (removed != null) setDirty();
        return removed;
    }

    public void clearAll() {
        if (!relays.isEmpty()) {
            relays.clear();
            setDirty();
        }
    }
}
