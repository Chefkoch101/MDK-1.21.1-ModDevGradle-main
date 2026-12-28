package com.example.breachable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Per-dimension store of Kinetic Stone Barriers.
 * Supports multiple stacked discs sharing the exact same BlockPos (e.g. horizontal discs stacked in one block)
 * and stores each disc's exact 3D center, face, and radius for surgical per-disc bit removal & hit targeting.
 */
public final class KineticBarrierData extends SavedData {
    private static final String DATA_NAME = "breachable_kinetic_barriers";

    public static final class BarrierGroup {
        public final int id;
        @Nullable public final UUID ownerUuid;
        public final BlockPos centerPos;
        public final Set<BlockPos> blocks;
        public int hitsRemaining;
        public final int maxHits;
        public final boolean hasGeometry;
        public final double centerX;
        public final double centerY;
        public final double centerZ;
        public final Direction face;
        public final double radius;

        public BarrierGroup(
                int id,
                @Nullable UUID ownerUuid,
                BlockPos centerPos,
                Set<BlockPos> blocks,
                int hitsRemaining,
                int maxHits,
                boolean hasGeometry,
                double centerX,
                double centerY,
                double centerZ,
                Direction face,
                double radius
        ) {
            this.id = id;
            this.ownerUuid = ownerUuid;
            this.centerPos = centerPos.immutable();
            this.blocks = new HashSet<>(blocks);
            this.hitsRemaining = hitsRemaining;
            this.maxHits = Math.max(1, maxHits);
            this.hasGeometry = hasGeometry;
            this.centerX = centerX;
            this.centerY = centerY;
            this.centerZ = centerZ;
            this.face = face != null ? face : Direction.UP;
            this.radius = Math.max(0.1, radius);
        }

        public Vec3 exactCenter() {
            return new Vec3(centerX, centerY, centerZ);
        }

        /** Distance from a 3D world point to this disc's finite flat slab volume (used to pick the exact hit disc). */
        public double distanceSqToDisc(Vec3 pt) {
            double halfThick = 2.0 / 16.0;
            double dx = pt.x - centerX;
            double dy = pt.y - centerY;
            double dz = pt.z - centerZ;

            double dn;
            double rPlane;
            if (face.getAxis() == Direction.Axis.X) {
                dn = Math.abs(dx);
                rPlane = Math.sqrt(dy * dy + dz * dz);
            } else if (face.getAxis() == Direction.Axis.Y) {
                dn = Math.abs(dy);
                rPlane = Math.sqrt(dx * dx + dz * dz);
            } else {
                dn = Math.abs(dz);
                rPlane = Math.sqrt(dx * dx + dy * dy);
            }

            double excessN = Math.max(0.0, dn - halfThick);
            double excessR = Math.max(0.0, rPlane - radius);
            // Small bias toward the disc's center plane so hits right on a shared seam pick the disc whose face was struck
            return excessN * excessN + excessR * excessR + (dn * dn) * 0.05;
        }
    }

    private int nextId = 1;
    private final Map<Integer, BarrierGroup> groups = new HashMap<>();
    private final Map<Long, List<Integer>> posToGroups = new HashMap<>();

    public KineticBarrierData() {}

    public static KineticBarrierData get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(
                new SavedData.Factory<>(KineticBarrierData::new, KineticBarrierData::load, null),
                DATA_NAME
        );
    }

    public static KineticBarrierData load(CompoundTag tag, HolderLookup.Provider registries) {
        KineticBarrierData data = new KineticBarrierData();
        data.nextId = Math.max(1, tag.getInt("nextId"));
        ListTag list = tag.getList("groups", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag g = list.getCompound(i);
            int id = g.getInt("id");
            UUID owner = g.hasUUID("owner") ? g.getUUID("owner") : null;
            BlockPos center = new BlockPos(g.getInt("cx"), g.getInt("cy"), g.getInt("cz"));
            int hits = g.getInt("hits");
            int maxHits = Math.max(1, g.getInt("maxHits"));
            boolean hasGeom = g.getBoolean("hasGeom");
            double gx = hasGeom ? g.getDouble("gx") : (center.getX() + 0.5);
            double gy = hasGeom ? g.getDouble("gy") : (center.getY() + 0.5);
            double gz = hasGeom ? g.getDouble("gz") : (center.getZ() + 0.5);
            Direction face = hasGeom ? Direction.from3DDataValue(g.getByte("face")) : Direction.UP;
            double radius = hasGeom ? g.getDouble("rad") : 1.15;

            Set<BlockPos> blocks = new HashSet<>();
            ListTag bl = g.getList("blocks", Tag.TAG_COMPOUND);
            for (int j = 0; j < bl.size(); j++) {
                CompoundTag b = bl.getCompound(j);
                BlockPos bp = new BlockPos(b.getInt("x"), b.getInt("y"), b.getInt("z"));
                blocks.add(bp);
                data.posToGroups.computeIfAbsent(bp.asLong(), k -> new ArrayList<>(2)).add(id);
            }
            data.groups.put(id, new BarrierGroup(id, owner, center, blocks, hits, maxHits, hasGeom, gx, gy, gz, face, radius));
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putInt("nextId", nextId);
        ListTag list = new ListTag();
        for (BarrierGroup g : groups.values()) {
            CompoundTag gt = new CompoundTag();
            gt.putInt("id", g.id);
            if (g.ownerUuid != null) gt.putUUID("owner", g.ownerUuid);
            gt.putInt("cx", g.centerPos.getX());
            gt.putInt("cy", g.centerPos.getY());
            gt.putInt("cz", g.centerPos.getZ());
            gt.putInt("hits", g.hitsRemaining);
            gt.putInt("maxHits", g.maxHits);
            gt.putBoolean("hasGeom", g.hasGeometry);
            if (g.hasGeometry) {
                gt.putDouble("gx", g.centerX);
                gt.putDouble("gy", g.centerY);
                gt.putDouble("gz", g.centerZ);
                gt.putByte("face", (byte) g.face.get3DDataValue());
                gt.putDouble("rad", g.radius);
            }
            ListTag bl = new ListTag();
            for (BlockPos bp : g.blocks) {
                CompoundTag bt = new CompoundTag();
                bt.putInt("x", bp.getX());
                bt.putInt("y", bp.getY());
                bt.putInt("z", bp.getZ());
                bl.add(bt);
            }
            gt.put("blocks", bl);
            list.add(gt);
        }
        tag.put("groups", list);
        return tag;
    }

    public BarrierGroup registerBarrier(
            @Nullable UUID ownerUuid,
            BlockPos centerPos,
            Set<BlockPos> blocks,
            int maxHits,
            boolean hasGeometry,
            Vec3 exactCenter,
            Direction face,
            double radius
    ) {
        int id = nextId++;
        BarrierGroup g = new BarrierGroup(
                id, ownerUuid, centerPos, blocks, maxHits, maxHits,
                hasGeometry, exactCenter.x, exactCenter.y, exactCenter.z, face, radius
        );
        groups.put(id, g);
        for (BlockPos bp : blocks) {
            List<Integer> list = posToGroups.computeIfAbsent(bp.asLong(), k -> new ArrayList<>(2));
            if (!list.contains(id)) {
                list.add(id);
            }
        }
        setDirty();
        return g;
    }

    public boolean isBarrierBlock(BlockPos pos) {
        List<Integer> ids = posToGroups.get(pos.asLong());
        return ids != null && !ids.isEmpty();
    }

    public List<BarrierGroup> getGroupsAt(BlockPos pos) {
        List<Integer> ids = posToGroups.get(pos.asLong());
        if (ids == null || ids.isEmpty()) return List.of();
        List<BarrierGroup> out = new ArrayList<>(ids.size());
        for (Integer id : ids) {
            BarrierGroup g = groups.get(id);
            if (g != null) out.add(g);
        }
        return out;
    }

    @Nullable
    public BarrierGroup getAt(BlockPos pos) {
        return getAtHit(pos, null);
    }

    /** Picks the exact BarrierGroup at `pos` whose disc plane is closest to `hitLoc` (for stacked discs!). */
    @Nullable
    public BarrierGroup getAtHit(BlockPos pos, @Nullable Vec3 hitLoc) {
        List<BarrierGroup> list = getGroupsAt(pos);
        if (list.isEmpty()) return null;
        if (list.size() == 1 || hitLoc == null) {
            // Default to most recently placed (topmost) disc when no hitLoc is provided
            return list.get(list.size() - 1);
        }
        BarrierGroup best = list.get(list.size() - 1);
        double bestScore = Double.MAX_VALUE;
        for (BarrierGroup g : list) {
            double score = g.hasGeometry ? g.distanceSqToDisc(hitLoc) : Vec3.atCenterOf(g.centerPos).distanceToSqr(hitLoc);
            if (score < bestScore) {
                bestScore = score;
                best = g;
            }
        }
        return best;
    }

    @Nullable
    public BarrierGroup removeGroup(int id) {
        BarrierGroup g = groups.remove(id);
        if (g != null) {
            for (BlockPos bp : g.blocks) {
                long key = bp.asLong();
                List<Integer> list = posToGroups.get(key);
                if (list != null) {
                    list.remove(Integer.valueOf(id));
                    if (list.isEmpty()) {
                        posToGroups.remove(key);
                    }
                }
            }
            setDirty();
        }
        return g;
    }

    public void removeBlock(BlockPos pos) {
        long key = pos.asLong();
        List<Integer> ids = posToGroups.remove(key);
        if (ids != null) {
            for (Integer id : ids) {
                BarrierGroup g = groups.get(id);
                if (g != null) {
                    g.blocks.remove(pos);
                    if (g.blocks.isEmpty()) {
                        groups.remove(id);
                    }
                }
            }
            setDirty();
        }
    }

    public Collection<BarrierGroup> getAll() {
        return new ArrayList<>(groups.values());
    }

    public int getCount() {
        return groups.size();
    }

    public void clearAll() {
        if (!groups.isEmpty() || !posToGroups.isEmpty()) {
            groups.clear();
            posToGroups.clear();
            setDirty();
        }
    }
}
