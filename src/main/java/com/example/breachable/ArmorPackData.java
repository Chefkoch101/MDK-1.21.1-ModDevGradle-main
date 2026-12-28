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

/** SavedData storing all placed Ballistic Armor Pack bags (remaining plates & bag HP). */
public final class ArmorPackData extends SavedData {
    private static final String DATA_NAME = "breachable_armor_packs";

    public static final class PackEntry {
        public final BlockPos pos;
        @Nullable public UUID ownerUuid;
        public String teamName;
        public int platesRemaining;
        public float hp;

        public PackEntry(BlockPos pos, @Nullable UUID ownerUuid, String teamName, int platesRemaining, float hp) {
            this.pos = pos.immutable();
            this.ownerUuid = ownerUuid;
            this.teamName = teamName == null ? "" : teamName;
            this.platesRemaining = Math.max(0, Math.min(5, platesRemaining));
            this.hp = hp;
        }
    }

    private final Map<Long, PackEntry> packs = new HashMap<>();

    public ArmorPackData() {}

    public static ArmorPackData get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(
                new SavedData.Factory<>(ArmorPackData::new, ArmorPackData::load, null),
                DATA_NAME
        );
    }

    public static ArmorPackData load(CompoundTag tag, HolderLookup.Provider registries) {
        ArmorPackData data = new ArmorPackData();
        ListTag list = tag.getList("packs", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag t = list.getCompound(i);
            BlockPos pos = new BlockPos(t.getInt("x"), t.getInt("y"), t.getInt("z"));
            UUID owner = t.hasUUID("owner") ? t.getUUID("owner") : null;
            String team = t.getString("team");
            int plates = t.contains("plates") ? t.getInt("plates") : 5;
            float hp = t.contains("hp") ? t.getFloat("hp") : 20.0F;
            data.packs.put(pos.asLong(), new PackEntry(pos, owner, team, plates, hp));
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        for (PackEntry e : packs.values()) {
            CompoundTag t = new CompoundTag();
            t.putInt("x", e.pos.getX());
            t.putInt("y", e.pos.getY());
            t.putInt("z", e.pos.getZ());
            if (e.ownerUuid != null) t.putUUID("owner", e.ownerUuid);
            t.putString("team", e.teamName);
            t.putInt("plates", e.platesRemaining);
            t.putFloat("hp", e.hp);
            list.add(t);
        }
        tag.put("packs", list);
        return tag;
    }

    public boolean isPack(BlockPos pos) {
        return packs.containsKey(pos.asLong());
    }

    @Nullable
    public PackEntry getAt(BlockPos pos) {
        return packs.get(pos.asLong());
    }

    public Collection<PackEntry> getAll() {
        return new ArrayList<>(packs.values());
    }

    public void addPack(BlockPos pos, @Nullable UUID ownerUuid, String teamName, int plates, float hp) {
        packs.put(pos.asLong(), new PackEntry(pos, ownerUuid, teamName, plates, hp));
        setDirty();
    }

    @Nullable
    public PackEntry removePack(BlockPos pos) {
        PackEntry removed = packs.remove(pos.asLong());
        if (removed != null) setDirty();
        return removed;
    }

    public void clearAll() {
        if (!packs.isEmpty()) {
            packs.clear();
            setDirty();
        }
    }
}
