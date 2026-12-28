package com.example.breachable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;
import org.jetbrains.annotations.Nullable;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public class SuryaGateData extends SavedData {
    private static final String DATA_NAME = "breachable_surya_gates";

    public static final class GateEntry {
        public final int id;
        @Nullable public UUID ownerUuid;
        public String teamName;
        public final boolean alongX;
        public final int fixedCoord;
        public final int minH, maxH;
        public final int minY, maxY;
        public long disabledUntilTick;
        public long empUntilTick;
        public boolean friendlyBypass;

        public GateEntry(
                int id, @Nullable UUID ownerUuid, String teamName,
                boolean alongX, int fixedCoord, int minH, int maxH, int minY, int maxY,
                long disabledUntilTick, long empUntilTick
        ) {
            this.id = id;
            this.ownerUuid = ownerUuid;
            this.teamName = teamName != null ? teamName : "";
            this.alongX = alongX;
            this.fixedCoord = fixedCoord;
            this.minH = minH;
            this.maxH = maxH;
            this.minY = minY;
            this.maxY = maxY;
            this.disabledUntilTick = disabledUntilTick;
            this.empUntilTick = empUntilTick;
            this.friendlyBypass = false;
        }

        public int minX() { return alongX ? minH : fixedCoord; }
        public int maxX() { return alongX ? maxH : fixedCoord; }
        public int minZ() { return alongX ? fixedCoord : minH; }
        public int maxZ() { return alongX ? fixedCoord : maxH; }

        public BlockPos projectorPos() {
            int midH = (minH + maxH) / 2;
            return alongX ? new BlockPos(midH, maxY, fixedCoord) : new BlockPos(fixedCoord, maxY, midH);
        }

        public void setOwnerAndTeam(@Nullable UUID newOwner, String newTeam) {
            this.ownerUuid = newOwner;
            this.teamName = newTeam != null ? newTeam : "";
        }

        public boolean contains(BlockPos pos) {
            return pos.getX() >= minX() && pos.getX() <= maxX()
                    && pos.getY() >= minY && pos.getY() <= maxY
                    && pos.getZ() >= minZ() && pos.getZ() <= maxZ();
        }
    }

    private final Map<Integer, GateEntry> gates = new HashMap<>();
    private int nextId = 1;

    public static SuryaGateData get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(
                new Factory<>(SuryaGateData::new, SuryaGateData::load),
                DATA_NAME
        );
    }

    public GateEntry addGate(
            @Nullable UUID ownerUuid, String teamName,
            boolean alongX, int fixedCoord, int minH, int maxH, int minY, int maxY
    ) {
        int id = nextId++;
        GateEntry entry = new GateEntry(id, ownerUuid, teamName, alongX, fixedCoord, minH, maxH, minY, maxY, 0L, 0L);
        gates.put(id, entry);
        setDirty();
        return entry;
    }

    public void markDirty() { setDirty(); }

    public boolean removeGate(int id) {
        if (gates.remove(id) != null) {
            setDirty();
            return true;
        }
        return false;
    }

    public Collection<GateEntry> getAll() {
        return gates.values();
    }

    @Nullable
    public GateEntry findAtOrNear(BlockPos pos) {
        for (GateEntry g : gates.values()) {
            if (g.contains(pos) || g.projectorPos().distManhattan(pos) <= 1) {
                return g;
            }
        }
        return null;
    }

    public boolean overlaps(List<BlockPos> blocks) {
        for (BlockPos p : blocks) {
            for (GateEntry g : gates.values()) {
                if (g.contains(p)) return true;
            }
        }
        return false;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putInt("NextId", nextId);
        ListTag list = new ListTag();
        for (GateEntry g : gates.values()) {
            CompoundTag ct = new CompoundTag();
            ct.putInt("Id", g.id);
            if (g.ownerUuid != null) ct.putUUID("Owner", g.ownerUuid);
            ct.putString("Team", g.teamName);
            ct.putBoolean("AlongX", g.alongX);
            ct.putInt("Fixed", g.fixedCoord);
            ct.putInt("MinH", g.minH);
            ct.putInt("MaxH", g.maxH);
            ct.putInt("MinY", g.minY);
            ct.putInt("MaxY", g.maxY);
            ct.putLong("DisabledUntil", g.disabledUntilTick);
            ct.putLong("EmpUntil", g.empUntilTick);
            list.add(ct);
        }
        tag.put("Gates", list);
        return tag;
    }

    public static SuryaGateData load(CompoundTag tag, HolderLookup.Provider registries) {
        SuryaGateData data = new SuryaGateData();
        data.nextId = Math.max(1, tag.getInt("NextId"));
        ListTag list = tag.getList("Gates", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag ct = list.getCompound(i);
            int id = ct.getInt("Id");
            UUID owner = ct.hasUUID("Owner") ? ct.getUUID("Owner") : null;
            GateEntry g = new GateEntry(
                    id, owner, ct.getString("Team"),
                    ct.getBoolean("AlongX"), ct.getInt("Fixed"),
                    ct.getInt("MinH"), ct.getInt("MaxH"),
                    ct.getInt("MinY"), ct.getInt("MaxY"),
                    ct.getLong("DisabledUntil"), ct.getLong("EmpUntil")
            );
            data.gates.put(id, g);
        }
        return data;
    }
}
