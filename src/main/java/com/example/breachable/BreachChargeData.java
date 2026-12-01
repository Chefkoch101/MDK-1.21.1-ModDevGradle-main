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
import java.util.UUID;

/** Per-dimension store of placed remote breach charges. */
public class BreachChargeData extends SavedData {
    private static final String NAME = "breachable_breach_charges";

    public record PlacedCharge(
            int id,
            @Nullable UUID ownerUuid,
            BlockPos anchorPos,
            BlockPos matPos,
            Direction attachedFace,
            Direction uDir,
            Direction vDir
    ) {}

    private int nextId = 1;
    private final Int2ObjectOpenHashMap<PlacedCharge> charges = new Int2ObjectOpenHashMap<>();
    private final Long2IntOpenHashMap matPosToId = new Long2IntOpenHashMap();
    @Nullable
    private transient ServerLevel boundLevel;

    public BreachChargeData() {
        matPosToId.defaultReturnValue(-1);
    }

    public static SavedData.Factory<BreachChargeData> factory() {
        return new SavedData.Factory<>(BreachChargeData::new, BreachChargeData::load, null);
    }

    public static BreachChargeData get(ServerLevel level) {
        BreachChargeData data = level.getDataStorage().computeIfAbsent(factory(), NAME);
        data.boundLevel = level;
        return data;
    }

    public PlacedCharge registerCharge(
            @Nullable UUID ownerUuid,
            BlockPos anchorPos,
            BlockPos matPos,
            Direction attachedFace,
            Direction uDir,
            Direction vDir
    ) {
        int id = nextId++;
        BlockPos immAnchor = anchorPos.immutable();
        BlockPos immMat = matPos.immutable();
        ResetData.recordStateIfAbsent(boundLevel, immMat, Blocks.AIR.defaultBlockState(), null);

        PlacedCharge charge = new PlacedCharge(id, ownerUuid, immAnchor, immMat, attachedFace, uDir, vDir);
        charges.put(id, charge);
        matPosToId.put(immMat.asLong(), id);
        setDirty();
        return charge;
    }

    public boolean isChargeBlock(BlockPos matPos) {
        int id = matPosToId.get(matPos.asLong());
        if (id < 0) return false;
        return isValidInWorld(matPos, id);
    }

    @Nullable
    public PlacedCharge getAt(BlockPos matPos) {
        int id = matPosToId.get(matPos.asLong());
        if (id < 0) return null;
        if (!isValidInWorld(matPos, id)) return null;
        return charges.get(id);
    }

    @Nullable
    public PlacedCharge getById(int id) {
        PlacedCharge c = charges.get(id);
        if (c == null) return null;
        return isValidInWorld(c.matPos(), id) ? c : null;
    }

    public List<PlacedCharge> getAllCharges() {
        List<PlacedCharge> result = new ArrayList<>();
        for (PlacedCharge c : new ArrayList<>(charges.values())) {
            if (isValidInWorld(c.matPos(), c.id())) {
                result.add(c);
            }
        }
        return result;
    }

    public List<PlacedCharge> getByOwner(UUID ownerUuid) {
        List<PlacedCharge> result = new ArrayList<>();
        for (PlacedCharge c : getAllCharges()) {
            if (ownerUuid.equals(c.ownerUuid())) {
                result.add(c);
            }
        }
        return result;
    }

    private boolean isValidInWorld(BlockPos matPos, int id) {
        if (boundLevel == null || !boundLevel.isLoaded(matPos)) return true;
        BlockState state = boundLevel.getBlockState(matPos);
        boolean invalid = state.isAir()
                || (BreachConfig.ENABLE_CHISEL_HOLES.get()
                && ModList.get().isLoaded("chiselsandbits")
                && !BuiltInRegistries.BLOCK.getKey(state.getBlock()).getNamespace().equals("chiselsandbits"));
        if (invalid) {
            removeCharge(id);
            return false;
        }
        return true;
    }

    @Nullable
    public PlacedCharge removeCharge(int id) {
        PlacedCharge removed = charges.remove(id);
        if (removed != null) {
            matPosToId.remove(removed.matPos().asLong());
            setDirty();
        }
        return removed;
    }

    public void removeAt(BlockPos matPos) {
        int id = matPosToId.get(matPos.asLong());
        if (id >= 0) {
            removeCharge(id);
        }
    }

    public void clearAll() {
        if (!charges.isEmpty() || !matPosToId.isEmpty()) {
            charges.clear();
            matPosToId.clear();
            setDirty();
        }
    }

    public int getCount() {
        return charges.size();
    }

    private static BreachChargeData load(CompoundTag tag, HolderLookup.Provider registries) {
        BreachChargeData data = new BreachChargeData();
        data.nextId = Math.max(1, tag.getInt("nextId"));
        ListTag list = tag.getList("charges", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag c = list.getCompound(i);
            int id = c.getInt("id");
            UUID owner = c.hasUUID("owner") ? c.getUUID("owner") : null;
            BlockPos anchor = BlockPos.of(c.getLong("anchor"));
            BlockPos mat = BlockPos.of(c.getLong("mat"));
            Direction face = Direction.from3DDataValue(c.getInt("face"));
            Direction uDir = Direction.from3DDataValue(c.getInt("uDir"));
            Direction vDir = Direction.from3DDataValue(c.getInt("vDir"));
            PlacedCharge pc = new PlacedCharge(id, owner, anchor, mat, face, uDir, vDir);
            data.charges.put(id, pc);
            data.matPosToId.put(mat.asLong(), id);
            if (id >= data.nextId) data.nextId = id + 1;
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putInt("nextId", nextId);
        ListTag list = new ListTag();
        for (PlacedCharge pc : charges.values()) {
            CompoundTag c = new CompoundTag();
            c.putInt("id", pc.id());
            if (pc.ownerUuid() != null) c.putUUID("owner", pc.ownerUuid());
            c.putLong("anchor", pc.anchorPos().asLong());
            c.putLong("mat", pc.matPos().asLong());
            c.putInt("face", pc.attachedFace().get3DDataValue());
            c.putInt("uDir", pc.uDir().get3DDataValue());
            c.putInt("vDir", pc.vDir().get3DDataValue());
            list.add(c);
        }
        tag.put("charges", list);
        return tag;
    }
}