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

public final class SnapTrapData extends SavedData {
    private static final String DATA_NAME = "breachable_snap_traps";

    public static final class TrapEntry {
        public final BlockPos pos;
        @Nullable public final UUID ownerUuid;
        public final String teamName;
        public boolean triggered;
        public float hp;

        public TrapEntry(BlockPos pos, @Nullable UUID ownerUuid, String teamName, boolean triggered, float hp) {
            this.pos = pos.immutable();
            this.ownerUuid = ownerUuid;
            this.teamName = teamName == null ? "" : teamName;
            this.triggered = triggered;
            this.hp = hp;
        }
    }

    private final Map<Long, TrapEntry> traps = new HashMap<>();

    public SnapTrapData() {}

    public static SnapTrapData get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(
                new SavedData.Factory<>(SnapTrapData::new, SnapTrapData::load, null),
                DATA_NAME
        );
    }

    public static SnapTrapData load(CompoundTag tag, HolderLookup.Provider registries) {
        SnapTrapData data = new SnapTrapData();
        ListTag list = tag.getList("traps", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag t = list.getCompound(i);
            BlockPos pos = new BlockPos(t.getInt("x"), t.getInt("y"), t.getInt("z"));
            UUID owner = t.hasUUID("owner") ? t.getUUID("owner") : null;
            String team = t.getString("team");
            boolean triggered = t.getBoolean("triggered");
            float hp = t.contains("hp") ? t.getFloat("hp") : 24.0F;
            data.traps.put(pos.asLong(), new TrapEntry(pos, owner, team, triggered, hp));
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        for (TrapEntry e : traps.values()) {
            CompoundTag t = new CompoundTag();
            t.putInt("x", e.pos.getX());
            t.putInt("y", e.pos.getY());
            t.putInt("z", e.pos.getZ());
            if (e.ownerUuid != null) t.putUUID("owner", e.ownerUuid);
            t.putString("team", e.teamName);
            t.putBoolean("triggered", e.triggered);
            t.putFloat("hp", e.hp);
            list.add(t);
        }
        tag.put("traps", list);
        return tag;
    }

    public void addTrap(BlockPos pos, @Nullable UUID ownerUuid, String teamName, float hp) {
        traps.put(pos.asLong(), new TrapEntry(pos, ownerUuid, teamName, false, hp));
        setDirty();
    }

    @Nullable
    public TrapEntry getTrap(BlockPos pos) {
        return traps.get(pos.asLong());
    }

    public boolean isTrap(BlockPos pos) {
        return traps.containsKey(pos.asLong());
    }

    @Nullable
    public TrapEntry removeTrap(BlockPos pos) {
        TrapEntry removed = traps.remove(pos.asLong());
        if (removed != null) setDirty();
        return removed;
    }

    public Collection<TrapEntry> getAll() {
        return new ArrayList<>(traps.values());
    }

    public int getCount() {
        return traps.size();
    }

    public void clearAll() {
        if (!traps.isEmpty()) {
            traps.clear();
            setDirty();
        }
    }
}
