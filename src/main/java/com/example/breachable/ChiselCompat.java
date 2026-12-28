package com.example.breachable;

import mod.chiselsandbits.api.IChiselsAndBitsAPI;
import mod.chiselsandbits.api.blockinformation.BlockInformation;
import mod.chiselsandbits.api.multistate.accessor.IStateEntryInfo;
import mod.chiselsandbits.api.multistate.mutator.IMutatorFactory;
import mod.chiselsandbits.api.multistate.mutator.world.IWorldAreaMutator;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.HashSet;
import java.util.Optional;
import java.util.List;
import java.util.Set;

public final class ChiselCompat {
    private static final int BITS_PER_BLOCK = 4096;
    private static final int BARRICADE_BITS_PER_BLOCK = 512;
    private static final int JOIST_BITS_PER_BLOCK = 384;

    public record CarveResult(
            boolean carved,
            boolean piercedThrough,
            Vec3 exitPoint,
            boolean wasBarricade,
            boolean wasArmored
    ) {
        public static final CarveResult NOT_CARVED = new CarveResult(false, false, Vec3.ZERO, false, false);
    }

    private record ResolvedBlock(
            BreachConfig.BlockSpec spec,
            BlockState materialState,
            boolean isBarricade,
            boolean isArmored,
            boolean isReinforced,
            boolean isMira,
            boolean isShield,
            boolean isFoam,
            boolean isVerticalFloor
    ) {}

    private ChiselCompat() {}

    public static boolean isJoistBit(int ix, int iy, int iz, boolean alongX) {
        if (iy < 5 || iy > 10) return false;
        int perp = alongX ? iz : ix;
        return perp == 2 || perp == 3 || perp == 12 || perp == 13;
    }

    public static boolean isVerticalFloorContext(ServerLevel level, BlockPos pos, BlockState materialState) {
        if (!BreachConfig.isVerticalPlayFloorMaterial(materialState)) return false;
        if (!BreachConfig.VERTICAL_PLAY_REQUIRE_AIR_BELOW.get()) return true;
        BlockPos below = pos.below();
        BlockState belowState = level.getBlockState(below);
        return belowState.isAir() || belowState.getCollisionShape(level, below).isEmpty();
    }

    public static void placeFloorJoists(ServerLevel level, BlockPos pos) {
        ResetData.recordOriginal(level, pos);
        boolean alongX = BreachConfig.VERTICAL_PLAY_BEAMS_ALONG_X.get();
        IMutatorFactory factory = IChiselsAndBitsAPI.getInstance().getMutatorFactory();
        IWorldAreaMutator mutator = factory.in(level, pos);
        BlockInformation beamMat = new BlockInformation(Blocks.DARK_OAK_LOG.defaultBlockState(), Optional.empty());

        try (var ignored = mutator.batch()) {
            for (int ix = 0; ix < 16; ix++) {
                for (int iy = 0; iy < 16; iy++) {
                    for (int iz = 0; iz < 16; iz++) {
                        Vec3 local = new Vec3((ix + 0.5) / 16.0, (iy + 0.5) / 16.0, (iz + 0.5) / 16.0);
                        if (isJoistBit(ix, iy, iz, alongX)) {
                            mutator.overrideInAreaTarget(beamMat, local);
                        } else {
                            mutator.clearInAreaTarget(local);
                        }
                    }
                }
            }
        }
    }

    /** Spawns a flat, circular, bulletproof Chisels & Bits armored stone disc (Azami-style barrier). */
    public static Set<BlockPos> placeKineticBarrierDisc(
            ServerLevel level,
            Vec3 center,
            Direction face,
            double radiusBlocks
    ) {
        Set<BlockPos> modifiedBlocks = new HashSet<>();
        double halfThick = 2.0 / 16.0; // ~4 bits thick armored disc
        double scanRad = radiusBlocks + 0.25;

        int minX = Mth.floor(center.x - scanRad);
        int minY = Mth.floor(center.y - scanRad);
        int minZ = Mth.floor(center.z - scanRad);
        int maxX = Mth.floor(center.x + scanRad);
        int maxY = Mth.floor(center.y + scanRad);
        int maxZ = Mth.floor(center.z + scanRad);

        IMutatorFactory factory = IChiselsAndBitsAPI.getInstance().getMutatorFactory();
        BanditData banditData = BanditData.get(level);
        MuteData muteData = MuteData.get(level);
        MiraData miraData = MiraData.get(level);
        ShieldData shieldData = ShieldData.get(level);
        BreachChargeData chargeData = BreachChargeData.get(level);
        RazorWireData wireData = RazorWireData.get(level);
        EntryTrapData trapData = EntryTrapData.get(level);
        SnapTrapData snapData = SnapTrapData.get(level);

        BlockInformation coreMat = new BlockInformation(Blocks.DEEPSLATE_TILES.defaultBlockState(), Optional.empty());
        BlockInformation rimMat = new BlockInformation(Blocks.POLISHED_DEEPSLATE.defaultBlockState(), Optional.empty());
        BlockInformation seamMat = new BlockInformation(Blocks.SMOOTH_BASALT.defaultBlockState(), Optional.empty());
        BlockInformation accentMat = new BlockInformation(Blocks.CYAN_TERRACOTTA.defaultBlockState(), Optional.empty());

        Direction.Axis normalAxis = face.getAxis();

        for (int bx = minX; bx <= maxX; bx++) {
            for (int by = minY; by <= maxY; by++) {
                for (int bz = minZ; bz <= maxZ; bz++) {
                    BlockPos pos = new BlockPos(bx, by, bz);
                    BlockState state = level.getBlockState(pos);

                    boolean replaceable = state.canBeReplaced();
                    boolean chiseled = isChiseledBlock(state);
                    if (!replaceable && !chiseled) continue;

                    if (banditData.isBattery(pos)
                            || muteData.isJammer(pos)
                            || miraData.isMiraBlock(pos)
                            || shieldData.isShieldBlock(pos)
                            || chargeData.isChargeBlock(pos)
                            || wireData.isWire(pos)
                            || trapData.isTrap(pos)
                            || snapData.isTrap(pos)
                            || ReinforcementManager.isValidReinforcedBlock(level, pos)) {
                        continue;
                    }

                    // Quick AABB check against the thin disc plane
                    double blockNormalMin = switch (normalAxis) {
                        case X -> bx - center.x;
                        case Y -> by - center.y;
                        case Z -> bz - center.z;
                    };
                    double blockNormalMax = blockNormalMin + 1.0;
                    if (blockNormalMax < -halfThick || blockNormalMin > halfThick) continue;

                    ResetData.recordOriginal(level, pos);
                    if (replaceable && !state.isAir()) {
                        level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
                    }

                    IWorldAreaMutator mutator = factory.in(level, pos);
                    boolean placedAny = false;

                    try (var ignored = mutator.batch()) {
                        for (int ix = 0; ix < 16; ix++) {
                            double wx = bx + (ix + 0.5) / 16.0;
                            double dx = wx - center.x;
                            for (int iy = 0; iy < 16; iy++) {
                                double wy = by + (iy + 0.5) / 16.0;
                                double dy = wy - center.y;
                                for (int iz = 0; iz < 16; iz++) {
                                    double wz = bz + (iz + 0.5) / 16.0;
                                    double dz = wz - center.z;

                                    double dn;
                                    double rPlane;
                                    if (normalAxis == Direction.Axis.X) {
                                        dn = Math.abs(dx);
                                        rPlane = Math.sqrt(dy * dy + dz * dz);
                                    } else if (normalAxis == Direction.Axis.Y) {
                                        dn = Math.abs(dy);
                                        rPlane = Math.sqrt(dx * dx + dz * dz);
                                    } else {
                                        dn = Math.abs(dz);
                                        rPlane = Math.sqrt(dx * dx + dy * dy);
                                    }

                                    if (dn > halfThick || rPlane > radiusBlocks) continue;

                                    Vec3 local = new Vec3((ix + 0.5) / 16.0, (iy + 0.5) / 16.0, (iz + 0.5) / 16.0);
                                    if (chiseled) {
                                        Optional<IStateEntryInfo> existing = mutator.getInAreaTarget(local);
                                        if (existing.isPresent() && !existing.get().getBlockInformation().isAir()) {
                                            continue;
                                        }
                                    }

                                    BlockInformation mat;
                                    if (rPlane > radiusBlocks - 0.14) {
                                        mat = rimMat;
                                    } else if (Math.abs(rPlane - radiusBlocks * 0.55) < 0.065) {
                                        mat = accentMat;
                                    } else if (((ix + iy + iz) & 3) == 0) {
                                        mat = seamMat;
                                    } else {
                                        mat = coreMat;
                                    }
                                    mutator.overrideInAreaTarget(mat, local);
                                    placedAny = true;
                                }
                            }
                        }
                    }

                    if (placedAny) {
                        // Force full block + block-entity sync so client & server rebuild the exact same C&B collision shape!
                        BlockState updated = level.getBlockState(pos);
                        BlockEntity be = level.getBlockEntity(pos);
                        if (be != null) {
                            be.setChanged();
                        }
                        level.blockEntityChanged(pos);
                        level.sendBlockUpdated(pos, state, updated, 3);
                        modifiedBlocks.add(pos.immutable());
                    }
                }
            }
        }
        return modifiedBlocks;
    }

    /**
     * Surgically clears ONLY the C&B bits belonging to `removedGroup` inside a shared BlockPos,
     * leaving all bits belonging to any `survivingGroups` (e.g. a stacked disc underneath!) 100% intact.
     */
    public static void removeKineticBarrierDiscInBlock(
            ServerLevel level,
            BlockPos pos,
            KineticBarrierData.BarrierGroup removedGroup,
            List<KineticBarrierData.BarrierGroup> survivingGroups
    ) {
        BlockState state = level.getBlockState(pos);
        if (state.isAir()) return;
        if (!isChiseledBlock(state) || !removedGroup.hasGeometry) {
            if (survivingGroups.isEmpty()) {
                level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
            }
            return;
        }

        double halfThick = 2.0 / 16.0;
        double eps = 1.0E-4;
        IMutatorFactory factory = IChiselsAndBitsAPI.getInstance().getMutatorFactory();
        IWorldAreaMutator mutator = factory.in(level, pos);
        int bx = pos.getX();
        int by = pos.getY();
        int bz = pos.getZ();
        boolean clearedAny = false;

        try (var ignored = mutator.batch()) {
            for (int ix = 0; ix < 16; ix++) {
                double wx = bx + (ix + 0.5) / 16.0;
                for (int iy = 0; iy < 16; iy++) {
                    double wy = by + (iy + 0.5) / 16.0;
                    for (int iz = 0; iz < 16; iz++) {
                        double wz = bz + (iz + 0.5) / 16.0;

                        if (!isPointInKineticDisc(wx, wy, wz, removedGroup, halfThick + eps)) {
                            continue;
                        }
                        // Never erase a bit that also belongs to a surviving stacked disc!
                        boolean protectedBySurvivor = false;
                        for (KineticBarrierData.BarrierGroup surv : survivingGroups) {
                            if (surv.hasGeometry && isPointInKineticDisc(wx, wy, wz, surv, halfThick + eps)) {
                                protectedBySurvivor = true;
                                break;
                            }
                        }
                        if (protectedBySurvivor) continue;

                        Vec3 local = new Vec3((ix + 0.5) / 16.0, (iy + 0.5) / 16.0, (iz + 0.5) / 16.0);
                        Optional<IStateEntryInfo> existing = mutator.getInAreaTarget(local);
                        if (existing.isPresent() && !existing.get().getBlockInformation().isAir()) {
                            mutator.clearInAreaTarget(local);
                            clearedAny = true;
                        }
                    }
                }
            }
        }

        if (clearedAny) {
            long remaining = mutator.stream()
                    .filter(info -> !info.getBlockInformation().isAir())
                    .count();
            if (remaining <= 0L) {
                level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
            } else {
                BlockState updated = level.getBlockState(pos);
                BlockEntity be = level.getBlockEntity(pos);
                if (be != null) {
                    be.setChanged();
                }
                level.blockEntityChanged(pos);
                level.sendBlockUpdated(pos, state, updated, 3);
            }
        }
    }

    private static boolean isPointInKineticDisc(
            double wx, double wy, double wz,
            KineticBarrierData.BarrierGroup g,
            double halfThick
    ) {
        double dx = wx - g.centerX;
        double dy = wy - g.centerY;
        double dz = wz - g.centerZ;
        double dn;
        double rPlane;
        if (g.face.getAxis() == Direction.Axis.X) {
            dn = Math.abs(dx);
            rPlane = Math.sqrt(dy * dy + dz * dz);
        } else if (g.face.getAxis() == Direction.Axis.Y) {
            dn = Math.abs(dy);
            rPlane = Math.sqrt(dx * dx + dz * dz);
        } else {
            dn = Math.abs(dz);
            rPlane = Math.sqrt(dx * dx + dy * dy);
        }
        return dn <= halfThick && rPlane <= (g.radius + 1.0E-4);
    }

    /** Spawns an organic foam blob that also patches holes in chiseled walls. */
    public static void placeFoamCluster(ServerLevel level, Vec3 center, double radiusBlocks) {
        double jaggedWorld = 3.0 / 16.0;
        double maxDist = radiusBlocks + jaggedWorld;

        int minX = Mth.floor(center.x - maxDist);
        int minY = Mth.floor(center.y - maxDist);
        int minZ = Mth.floor(center.z - maxDist);
        int maxX = Mth.floor(center.x + maxDist);
        int maxY = Mth.floor(center.y + maxDist);
        int maxZ = Mth.floor(center.z + maxDist);

        IMutatorFactory factory = IChiselsAndBitsAPI.getInstance().getMutatorFactory();
        FoamData foamData = FoamData.get(level);
        BanditData banditData = BanditData.get(level);
        MuteData muteData = MuteData.get(level);
        MiraData miraData = MiraData.get(level);
        ShieldData shieldData = ShieldData.get(level);
        BreachChargeData chargeData = BreachChargeData.get(level);
        RazorWireData wireData = RazorWireData.get(level);
        EntryTrapData trapData = EntryTrapData.get(level);

        BlockInformation foamCore = new BlockInformation(Blocks.SMOOTH_SANDSTONE.defaultBlockState(), Optional.empty());
        BlockInformation foamCrust = new BlockInformation(Blocks.YELLOW_TERRACOTTA.defaultBlockState(), Optional.empty());

        for (int bx = minX; bx <= maxX; bx++) {
            for (int by = minY; by <= maxY; by++) {
                for (int bz = minZ; bz <= maxZ; bz++) {
                    BlockPos pos = new BlockPos(bx, by, bz);
                    BlockState state = level.getBlockState(pos);

                    boolean replaceable = state.canBeReplaced();
                    boolean chiseled = isChiseledBlock(state);
                    if (!replaceable && !chiseled) continue;

                    if (banditData.isBattery(pos)
                            || muteData.isJammer(pos)
                            || miraData.isMiraBlock(pos)
                            || shieldData.isShieldBlock(pos)
                            || chargeData.isChargeBlock(pos)
                            || wireData.isWire(pos)
                            || trapData.isTrap(pos)
                            || ReinforcementManager.isValidReinforcedBlock(level, pos)) {
                        continue;
                    }

                    if (replaceable && FoamManager.intersectsLivingEntity(level, pos)) continue;

                    double nx = Mth.clamp(center.x, bx, bx + 1.0);
                    double ny = Mth.clamp(center.y, by, by + 1.0);
                    double nz = Mth.clamp(center.z, bz, bz + 1.0);
                    if (center.distanceTo(new Vec3(nx, ny, nz)) > maxDist) continue;

                    ResetData.recordOriginal(level, pos);
                    if (replaceable && !state.isAir()) {
                        level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
                    }

                    IWorldAreaMutator mutator = factory.in(level, pos);
                    boolean placedAny = false;

                    try (var ignored = mutator.batch()) {
                        for (int ix = 0; ix < 16; ix++) {
                            double wx = bx + (ix + 0.5) / 16.0;
                            double dx = wx - center.x;
                            double dxSq = dx * dx;
                            if (dxSq > maxDist * maxDist) continue;

                            for (int iy = 0; iy < 16; iy++) {
                                double wy = by + (iy + 0.5) / 16.0;
                                double dy = wy - center.y;
                                double dxySq = dxSq + dy * dy;
                                if (dxySq > maxDist * maxDist) continue;

                                for (int iz = 0; iz < 16; iz++) {
                                    double wz = bz + (iz + 0.5) / 16.0;
                                    double dz = wz - center.z;
                                    double dist = Math.sqrt(dxySq + dz * dz);

                                    double jitter = chunkJitter(
                                            (bx * 16 + ix) >> 2,
                                            (by * 16 + iy) >> 2,
                                            (bz * 16 + iz) >> 2
                                    ) * jaggedWorld;

                                    double localLimit = radiusBlocks + jitter;
                                    if (dist > localLimit) continue;

                                    Vec3 local = new Vec3((ix + 0.5) / 16.0, (iy + 0.5) / 16.0, (iz + 0.5) / 16.0);
                                    if (chiseled) {
                                        Optional<IStateEntryInfo> existing = mutator.getInAreaTarget(local);
                                        if (existing.isPresent() && !existing.get().getBlockInformation().isAir()) {
                                            continue;
                                        }
                                    }

                                    boolean crust = (dist > localLimit - 0.14)
                                            || chunkJitter(bx * 16 + ix, by * 16 + iy, bz * 16 + iz) > 0.55;
                                    mutator.overrideInAreaTarget(crust ? foamCrust : foamCore, local);
                                    placedAny = true;
                                }
                            }
                        }
                    }

                    if (placedAny) {
                        foamData.addFoamBlock(pos);
                    }
                }
            }
        }
    }

    /** Mounted soft breach charge model data. */
    public static void placeBreachChargeModel(ServerLevel level, BlockPos pos, Direction attachedFace) {
        IMutatorFactory factory = IChiselsAndBitsAPI.getInstance().getMutatorFactory();
        IWorldAreaMutator mutator = factory.in(level, pos);

        BlockInformation body = new BlockInformation(Blocks.BLACK_CONCRETE.defaultBlockState(), Optional.empty());
        BlockInformation trim = new BlockInformation(Blocks.GRAY_CONCRETE.defaultBlockState(), Optional.empty());
        BlockInformation warn = new BlockInformation(Blocks.YELLOW_CONCRETE.defaultBlockState(), Optional.empty());
        BlockInformation led = new BlockInformation(Blocks.REDSTONE_BLOCK.defaultBlockState(), Optional.empty());

        try (var ignored = mutator.batch()) {
            for (int ix = 0; ix < 16; ix++) {
                for (int iy = 0; iy < 16; iy++) {
                    for (int iz = 0; iz < 16; iz++) {
                        int distFromWall;
                        int u;
                        int v;
                        switch (attachedFace) {
                            case NORTH -> { distFromWall = 15 - iz; u = ix; v = iy; }
                            case SOUTH -> { distFromWall = iz; u = ix; v = iy; }
                            case WEST -> { distFromWall = 15 - ix; u = iz; v = iy; }
                            case EAST -> { distFromWall = ix; u = iz; v = iy; }
                            case DOWN -> { distFromWall = 15 - iy; u = ix; v = iz; }
                            default -> { distFromWall = iy; u = ix; v = iz; }
                        }

                        if (distFromWall > 2) continue;

                        BlockInformation mat = null;
                        if (distFromWall <= 1 && u >= 2 && u <= 13 && v >= 2 && v <= 13) {
                            boolean onBorder = (u == 2 || u == 13 || v == 2 || v == 13);
                            boolean onWarn = (u == 3 || u == 12) && (v >= 4 && v <= 11);
                            if (onBorder) mat = trim;
                            else if (onWarn) mat = warn;
                            else mat = body;
                        } else if (distFromWall == 2 && u >= 6 && u <= 9 && v >= 6 && v <= 9) {
                            boolean isLed = (u >= 7 && u <= 8 && v >= 7 && v <= 8);
                            mat = isLed ? led : trim;
                        }

                        if (mat != null) {
                            mutator.overrideInAreaTarget(
                                    mat,
                                    new Vec3((ix + 0.5) / 16.0, (iy + 0.5) / 16.0, (iz + 0.5) / 16.0)
                            );
                        }
                    }
                }
            }
        }
    }

    /** Sleek 2-voxel-thin R6-style Exothermic Thermite mat mounted flush on wall or hatch with red igniter LED. */
    public static void placeThermiteChargeModel(ServerLevel level, BlockPos pos, Direction attachedFace) {
        IMutatorFactory factory = IChiselsAndBitsAPI.getInstance().getMutatorFactory();
        IWorldAreaMutator mutator = factory.in(level, pos);

        BlockInformation body = new BlockInformation(Blocks.BLACK_CONCRETE.defaultBlockState(), Optional.empty());
        BlockInformation trim = new BlockInformation(Blocks.DEEPSLATE_TILES.defaultBlockState(), Optional.empty());
        BlockInformation clamp = new BlockInformation(Blocks.IRON_BLOCK.defaultBlockState(), Optional.empty());
        BlockInformation stripe = new BlockInformation(Blocks.ORANGE_CONCRETE.defaultBlockState(), Optional.empty());
        BlockInformation led = new BlockInformation(Blocks.REDSTONE_BLOCK.defaultBlockState(), Optional.empty());

        try (var ignored = mutator.batch()) {
            for (int ix = 0; ix < 16; ix++) {
                for (int iy = 0; iy < 16; iy++) {
                    for (int iz = 0; iz < 16; iz++) {
                        int distFromWall;
                        int u;
                        int v;
                        switch (attachedFace) {
                            case NORTH -> { distFromWall = 15 - iz; u = ix; v = iy; }
                            case SOUTH -> { distFromWall = iz; u = ix; v = iy; }
                            case WEST -> { distFromWall = 15 - ix; u = iz; v = iy; }
                            case EAST -> { distFromWall = ix; u = iz; v = iy; }
                            case DOWN -> { distFromWall = 15 - iy; u = ix; v = iz; }
                            default -> { distFromWall = iy; u = ix; v = iz; }
                        }

                        if (distFromWall > 2) continue;

                        BlockInformation mat = null;
                        if (distFromWall <= 1 && u >= 1 && u <= 14 && v >= 1 && v <= 14) {
                            boolean isClamp = (v == 1 || v == 14) && (u >= 3 && u <= 12);
                            boolean isBorder = (u == 1 || u == 14 || v == 1 || v == 14);
                            boolean isXStripe = (Math.abs(u - v) <= 1 || Math.abs((15 - u) - v) <= 1) && u >= 3 && u <= 12 && v >= 3 && v <= 12;
                            if (isClamp) mat = clamp;
                            else if (isBorder) mat = trim;
                            else if (isXStripe && distFromWall == 1) mat = stripe;
                            else mat = body;
                        } else if (distFromWall == 2 && u >= 6 && u <= 9 && v >= 6 && v <= 9) {
                            boolean isLed = (u >= 7 && u <= 8 && v >= 7 && v <= 8);
                            mat = isLed ? led : clamp;
                        }

                        if (mat != null) {
                            mutator.overrideInAreaTarget(
                                    mat,
                                    new Vec3((ix + 0.5) / 16.0, (iy + 0.5) / 16.0, (iz + 0.5) / 16.0)
                            );
                        }
                    }
                }
            }
        }
    }

    /** Deployable shield 2-block structure with armored glass view slits. */
    public static void placeDeployableShieldBlock(ServerLevel level, BlockPos pos, Direction facing, boolean isTop) {
        IMutatorFactory factory = IChiselsAndBitsAPI.getInstance().getMutatorFactory();
        IWorldAreaMutator mutator = factory.in(level, pos);

        BlockInformation armor = new BlockInformation(Blocks.DEEPSLATE_TILES.defaultBlockState(), Optional.empty());
        BlockInformation frame = new BlockInformation(Blocks.NETHERITE_BLOCK.defaultBlockState(), Optional.empty());
        BlockInformation steel = new BlockInformation(Blocks.GRAY_CONCRETE.defaultBlockState(), Optional.empty());
        BlockInformation slitGlass = new BlockInformation(Blocks.GRAY_STAINED_GLASS.defaultBlockState(), Optional.empty());

        boolean alongX = facing.getAxis() == Direction.Axis.Z;
        boolean frontPositive = facing.getAxisDirection() == Direction.AxisDirection.POSITIVE;

        int maxY = isTop ? 5 : 15;

        try (var ignored = mutator.batch()) {
            for (int iy = 0; iy <= maxY; iy++) {
                for (int ih = 0; ih < 16; ih++) {
                    for (int dRaw = 0; dRaw < 16; dRaw++) {
                        int d = frontPositive ? dRaw : (15 - dRaw);

                        boolean inMainPlate = (d >= 7 && d <= 9);
                        boolean inSideWing = (ih <= 1 || ih >= 14) && (d >= 4 && d <= 8);
                        boolean inFootStand = (!isTop && iy <= 1 && (ih == 2 || ih == 3 || ih == 12 || ih == 13) && d >= 3 && d <= 10);

                        if (!inMainPlate && !inSideWing && !inFootStand) continue;

                        BlockInformation mat;
                        if (isTop) {
                            boolean isSlitArea = (iy >= 1 && iy <= 3) && ((ih >= 3 && ih <= 6) || (ih >= 9 && ih <= 12));
                            if (isSlitArea && inMainPlate) {
                                if (d == 8) {
                                    mat = slitGlass;
                                } else {
                                    continue;
                                }
                            } else if (iy == 5 || ih <= 1 || ih >= 14 || ih == 7 || ih == 8) {
                                mat = frame;
                            } else {
                                mat = armor;
                            }
                        } else {
                            boolean onBorder = (ih <= 1 || ih >= 14 || iy == 0 || iy == 15);
                            boolean onRib = (iy == 7 || iy == 8 || ih == 7 || ih == 8);
                            if (inFootStand && !inMainPlate) {
                                mat = frame;
                            } else if (onBorder) {
                                mat = frame;
                            } else if (onRib) {
                                mat = steel;
                            } else {
                                mat = armor;
                            }
                        }

                        int ix = alongX ? ih : dRaw;
                        int iz = alongX ? dRaw : ih;
                        mutator.overrideInAreaTarget(
                                mat,
                                new Vec3((ix + 0.5) / 16.0, (iy + 0.5) / 16.0, (iz + 0.5) / 16.0)
                        );
                    }
                }
            }
        }
    }

    public static void placeMiraWindowBlock(
            ServerLevel level,
            BlockPos pos,
            Direction frontFace,
            Direction rightDir,
            boolean isLeftEdge,
            boolean isRightEdge,
            boolean hasCanister,
            boolean popped
    ) {
        IMutatorFactory factory = IChiselsAndBitsAPI.getInstance().getMutatorFactory();
        IWorldAreaMutator mutator = factory.in(level, pos);

        BlockInformation frame = new BlockInformation(Blocks.NETHERITE_BLOCK.defaultBlockState(), Optional.empty());
        BlockInformation darkFrame = new BlockInformation(Blocks.BLACK_CONCRETE.defaultBlockState(), Optional.empty());
        BlockInformation glass = new BlockInformation(Blocks.BLACK_STAINED_GLASS.defaultBlockState(), Optional.empty());
        BlockInformation redCanister = new BlockInformation(Blocks.RED_CONCRETE.defaultBlockState(), Optional.empty());
        BlockInformation cap = new BlockInformation(Blocks.IRON_BLOCK.defaultBlockState(), Optional.empty());

        boolean alongX = frontFace.getAxis() == Direction.Axis.Z;
        boolean frontPositive = frontFace.getAxisDirection() == Direction.AxisDirection.POSITIVE;
        boolean rightPositive = rightDir.getAxisDirection() == Direction.AxisDirection.POSITIVE;

        try (var ignored = mutator.batch()) {
            for (int ix = 0; ix < 16; ix++) {
                for (int iy = 0; iy < 16; iy++) {
                    for (int iz = 0; iz < 16; iz++) {
                        int depth = alongX ? iz : ix;
                        int hRaw = alongX ? ix : iz;
                        int h = rightPositive ? hRaw : (15 - hRaw);
                        int distFromFront = frontPositive ? (15 - depth) : depth;

                        boolean onTopOrBottom = (iy < 2 || iy >= 14);
                        boolean onSideEdge = (isLeftEdge && h < 2) || (isRightEdge && h >= 14);
                        boolean inFrame = onTopOrBottom || onSideEdge;

                        Vec3 local = new Vec3((ix + 0.5) / 16.0, (iy + 0.5) / 16.0, (iz + 0.5) / 16.0);

                        if (inFrame) {
                            BlockInformation mat = (distFromFront < 2 || distFromFront >= 14) ? frame : darkFrame;
                            mutator.overrideInAreaTarget(mat, local);
                        } else if (!popped && (depth == 7 || depth == 8)) {
                            mutator.overrideInAreaTarget(glass, local);
                        } else if (!popped && hasCanister && distFromFront >= 1 && distFromFront <= 4
                                && h >= 6 && h <= 9 && iy >= 2 && iy <= 7) {
                            BlockInformation mat = (iy == 7) ? cap : redCanister;
                            mutator.overrideInAreaTarget(mat, local);
                        } else {
                            mutator.clearInAreaTarget(local);
                        }
                    }
                }
            }
        }
    }

    public static void placeMuteJammerModel(ServerLevel level, BlockPos pos) {
        IMutatorFactory factory = IChiselsAndBitsAPI.getInstance().getMutatorFactory();
        IWorldAreaMutator mutator = factory.in(level, pos);

        BlockInformation base = new BlockInformation(Blocks.GRAY_CONCRETE.defaultBlockState(), Optional.empty());
        BlockInformation body = new BlockInformation(Blocks.BLACK_CONCRETE.defaultBlockState(), Optional.empty());
        BlockInformation antenna = new BlockInformation(Blocks.IRON_BLOCK.defaultBlockState(), Optional.empty());
        BlockInformation led = new BlockInformation(Blocks.REDSTONE_BLOCK.defaultBlockState(), Optional.empty());

        try (var ignored = mutator.batch()) {
            for (int ix = 3; ix <= 12; ix++) {
                for (int iy = 0; iy <= 4; iy++) {
                    for (int iz = 3; iz <= 12; iz++) {
                        BlockInformation mat = (iy == 0 || iy == 4) ? base : body;
                        mutator.overrideInAreaTarget(mat, new Vec3((ix + 0.5) / 16.0, (iy + 0.5) / 16.0, (iz + 0.5) / 16.0));
                    }
                }
            }
            for (int ix = 7; ix <= 8; ix++) {
                for (int iz = 7; iz <= 8; iz++) {
                    mutator.overrideInAreaTarget(led, new Vec3((ix + 0.5) / 16.0, 5.5 / 16.0, (iz + 0.5) / 16.0));
                }
            }
            int[][] corners = {{4, 4}, {11, 4}, {4, 11}, {11, 11}};
            for (int[] c : corners) {
                for (int iy = 5; iy <= 11; iy++) {
                    mutator.overrideInAreaTarget(antenna, new Vec3((c[0] + 0.5) / 16.0, (iy + 0.5) / 16.0, (c[1] + 0.5) / 16.0));
                }
            }
        }
    }

    public static void placeReinforcementSlat(
            ServerLevel level,
            BlockPos pos,
            Direction frontFace,
            int localYMin,
            int localYMax,
            int blockOffsetXBits,
            int blockOffsetYBits,
            int totalWidthBits,
            int totalHeightBits
    ) {
        IMutatorFactory factory = IChiselsAndBitsAPI.getInstance().getMutatorFactory();
        IWorldAreaMutator mutator = factory.in(level, pos);

        BlockInformation steel = new BlockInformation(Blocks.IRON_BLOCK.defaultBlockState(), Optional.empty());
        BlockInformation darkFrame = new BlockInformation(Blocks.DEEPSLATE_TILES.defaultBlockState(), Optional.empty());
        BlockInformation brace = new BlockInformation(Blocks.NETHERITE_BLOCK.defaultBlockState(), Optional.empty());

        boolean alongX = frontFace.getAxis() == Direction.Axis.Z;
        boolean frontPositive = frontFace.getAxisDirection() == Direction.AxisDirection.POSITIVE;

        try (var ignored = mutator.batch()) {
            for (int iy = localYMin; iy <= localYMax; iy++) {
                int globalY = blockOffsetYBits + iy;

                for (int ih = 0; ih < 16; ih++) {
                    int globalX = blockOffsetXBits + ih;

                    boolean onOuterRim = globalX < 2 || globalX >= totalWidthBits - 2
                            || globalY < 2 || globalY >= totalHeightBits - 2;
                    boolean onCrossBrace = (globalY % 16 == 7 || globalY % 16 == 8 || globalX % 16 == 7 || globalX % 16 == 8);
                    boolean isSpike = (globalX % 8 == 3 || globalX % 8 == 4) && (globalY % 8 == 3 || globalY % 8 == 4);

                    for (int depth = 0; depth < 16; depth++) {
                        int distFromFront = frontPositive ? (15 - depth) : depth;
                        BlockInformation mat;
                        if (distFromFront < 2) {
                            mat = onOuterRim ? brace : (onCrossBrace ? darkFrame : steel);
                        } else if (distFromFront >= 14) {
                            mat = isSpike ? brace : darkFrame;
                        } else {
                            mat = darkFrame;
                        }

                        int ix = alongX ? ih : depth;
                        int iz = alongX ? depth : ih;
                        mutator.overrideInAreaTarget(
                                mat,
                                new Vec3((ix + 0.5) / 16.0, (iy + 0.5) / 16.0, (iz + 0.5) / 16.0)
                        );
                    }
                }
            }
        }
    }

    public static void placeBanditBatteryModel(ServerLevel level, BlockPos pos, Direction wallDir) {
        IMutatorFactory factory = IChiselsAndBitsAPI.getInstance().getMutatorFactory();
        IWorldAreaMutator mutator = factory.in(level, pos);

        BlockInformation casing = new BlockInformation(Blocks.BLACK_CONCRETE.defaultBlockState(), Optional.empty());
        BlockInformation topCap = new BlockInformation(Blocks.GRAY_CONCRETE.defaultBlockState(), Optional.empty());
        BlockInformation redTerm = new BlockInformation(Blocks.RED_CONCRETE.defaultBlockState(), Optional.empty());
        BlockInformation blueTerm = new BlockInformation(Blocks.BLUE_CONCRETE.defaultBlockState(), Optional.empty());
        BlockInformation cable = new BlockInformation(Blocks.COPPER_BLOCK.defaultBlockState(), Optional.empty());

        try (var ignored = mutator.batch()) {
            for (int ix = 4; ix <= 11; ix++) {
                for (int iy = 0; iy <= 6; iy++) {
                    for (int iz = 4; iz <= 11; iz++) {
                        BlockInformation mat = (iy == 6) ? topCap : casing;
                        mutator.overrideInAreaTarget(mat, new Vec3((ix + 0.5) / 16.0, (iy + 0.5) / 16.0, (iz + 0.5) / 16.0));
                    }
                }
            }
            for (int iy = 7; iy <= 8; iy++) {
                mutator.overrideInAreaTarget(redTerm, new Vec3(5.5 / 16.0, (iy + 0.5) / 16.0, 6.5 / 16.0));
                mutator.overrideInAreaTarget(blueTerm, new Vec3(10.5 / 16.0, (iy + 0.5) / 16.0, 9.5 / 16.0));
            }
            for (int step = 0; step <= 4; step++) {
                int cx = 6 + wallDir.getStepX() * step;
                int cz = 7 + wallDir.getStepZ() * step;
                int cy = Math.max(1, 7 - step);
                if (cx >= 0 && cx < 16 && cz >= 0 && cz < 16) {
                    mutator.overrideInAreaTarget(cable, new Vec3((cx + 0.5) / 16.0, (cy + 0.5) / 16.0, (cz + 0.5) / 16.0));
                }
            }
        }
    }

    public static void placeBarricadeSlat(
            ServerLevel level,
            BlockPos pos,
            boolean alongX,
            boolean armored,
            int localYMin,
            int localYMax,
            int blockOffsetXBits,
            int blockOffsetYBits,
            int totalWidthBits,
            int totalHeightBits
    ) {
        BlockState existing = level.getBlockState(pos);
        if (!existing.canBeReplaced() && !isChiseledBlock(existing)) return;

        IMutatorFactory factory = IChiselsAndBitsAPI.getInstance().getMutatorFactory();
        IWorldAreaMutator mutator = factory.in(level, pos);

        BlockInformation mainMat = new BlockInformation(
                (armored ? Blocks.GRAY_CONCRETE : Blocks.OAK_PLANKS).defaultBlockState(),
                Optional.empty()
        );
        BlockInformation seamMat = new BlockInformation(
                (armored ? Blocks.BLACK_CONCRETE : Blocks.SPRUCE_PLANKS).defaultBlockState(),
                Optional.empty()
        );
        BlockInformation accentMat = new BlockInformation(
                (armored ? Blocks.DEEPSLATE_TILES : Blocks.YELLOW_CONCRETE).defaultBlockState(),
                Optional.empty()
        );
        BlockInformation castleStripe = new BlockInformation(
                Blocks.ORANGE_CONCRETE.defaultBlockState(),
                Optional.empty()
        );

        try (var ignored = mutator.batch()) {
            for (int iy = localYMin; iy <= localYMax; iy++) {
                int globalY = blockOffsetYBits + iy;
                double ny = (globalY + 0.5) / totalHeightBits;
                boolean isSeam = (globalY % 4 == 0);

                for (int ih = 0; ih < 16; ih++) {
                    int globalX = blockOffsetXBits + ih;
                    double nx = (globalX + 0.5) / totalWidthBits;

                    BlockInformation mat;
                    if (armored) {
                        boolean onBorder = globalX < 2 || globalX >= totalWidthBits - 2
                                || globalY < 2 || globalY >= totalHeightBits - 2;
                        boolean inEmblem = nx > 0.34 && nx < 0.66 && ny > 0.34 && ny < 0.66;
                        boolean onChevron = inEmblem && Math.abs(Math.abs(nx - 0.5) - Math.abs(ny - 0.5)) < 0.045;
                        if (onBorder) {
                            mat = seamMat;
                        } else if (onChevron) {
                            mat = castleStripe;
                        } else if (isSeam || (globalX % 8 == 0)) {
                            mat = accentMat;
                        } else {
                            mat = mainMat;
                        }
                    } else {
                        boolean inXBounds = nx > 0.14 && nx < 0.86 && ny > 0.14 && ny < 0.86;
                        boolean onYellowX = inXBounds && (Math.abs(nx - ny) < 0.085 || Math.abs((1.0 - nx) - ny) < 0.085);
                        mat = onYellowX ? accentMat : (isSeam ? seamMat : mainMat);
                    }

                    for (int depth = 7; depth <= 8; depth++) {
                        int ix = alongX ? ih : depth;
                        int iz = alongX ? depth : ih;
                        mutator.overrideInAreaTarget(
                                mat,
                                new Vec3((ix + 0.5) / 16.0, (iy + 0.5) / 16.0, (iz + 0.5) / 16.0)
                        );
                    }
                }
            }
        }
    }

    public static boolean punchBarricadeHole(
            ServerLevel level,
            BlockPos centerPos,
            Vec3 aimPoint,
            boolean alongX,
            float meleePower,
            @Nullable Entity owner
    ) {
        IMutatorFactory factory = IChiselsAndBitsAPI.getInstance().getMutatorFactory();
        BarricadeData data = BarricadeData.get(level);
        double baseRadiusBits = BreachConfig.MELEE_HOLE_RADIUS_BITS.get();
        double scaledBits = Mth.clamp(baseRadiusBits * Math.sqrt(Math.max(0.25, meleePower)), 0.5, 512.0);
        double radiusWorld = scaledBits / 16.0;
        double jitterWorld = 1.5 / 16.0;
        double collapseThreshold = BreachConfig.COLLAPSE_THRESHOLD.get();
        Set<Integer> affectedBarricades = new HashSet<>();

        int scan = Math.max(1, Mth.ceil(radiusWorld));
        for (int dh = -scan; dh <= scan; dh++) {
            for (int dy = -scan; dy <= scan; dy++) {
                BlockPos pos = alongX
                        ? centerPos.offset(dh, dy, 0)
                        : centerPos.offset(0, dy, dh);
                BarricadeData.BarricadeGroup group = data.getAt(pos);
                if (group == null) continue;

                BlockState state = level.getBlockState(pos);
                if (!isChiseledBlock(state)) continue;

                IWorldAreaMutator mutator = factory.in(level, pos);
                boolean modified = false;

                try (var ignored = mutator.batch()) {
                    for (int iy = 0; iy < 16; iy++) {
                        double wy = pos.getY() + (iy + 0.5) / 16.0;
                        double dY = wy - aimPoint.y;
                        if (Math.abs(dY) > radiusWorld + jitterWorld) continue;

                        for (int ih = 0; ih < 16; ih++) {
                            double wh = (alongX ? pos.getX() : pos.getZ()) + (ih + 0.5) / 16.0;
                            double dH = wh - (alongX ? aimPoint.x : aimPoint.z);
                            double dist = Math.sqrt(dH * dH + dY * dY);

                            double jitter = chunkJitter(
                                    ((alongX ? pos.getX() : pos.getZ()) * 16 + ih) >> 1,
                                    (pos.getY() * 16 + iy) >> 1,
                                    0
                            ) * jitterWorld;

                            if (dist <= radiusWorld + jitter) {
                                for (int depth = 6; depth <= 9; depth++) {
                                    int ix = alongX ? ih : depth;
                                    int iz = alongX ? depth : ih;
                                    mutator.clearInAreaTarget(new Vec3((ix + 0.5) / 16.0, (iy + 0.5) / 16.0, (iz + 0.5) / 16.0));
                                    modified = true;
                                }
                            }
                        }
                    }
                }

                if (modified) {
                    affectedBarricades.add(group.id());
                    long remaining = mutator.stream()
                            .filter(info -> !info.getBlockInformation().isAir())
                            .count();
                    if (remaining == 0 || (collapseThreshold > 0.0 && remaining < BARRICADE_BITS_PER_BLOCK * collapseThreshold)) {
                        data.removeBlock(pos);
                        level.destroyBlock(pos, false, owner);
                    }
                }
            }
        }

        return checkBarricadeCollapse(level, affectedBarricades);
    }

    public static CarveResult tryCarveHole(
            ServerLevel level,
            BlockHitResult hit,
            BlockState hitState,
            Vec3 bulletVelocity,
            float baseDamage,
            @Nullable ResourceLocation ammoId,
            float ammoPenetration,
            @Nullable Entity owner
    ) {
        BlockPos hitPos = hit.getBlockPos();
        IMutatorFactory factory = IChiselsAndBitsAPI.getInstance().getMutatorFactory();
        BarricadeData barricadeData = BarricadeData.get(level);
        ReinforcementData reinforcementData = ReinforcementData.get(level);
        FoamData foamData = FoamData.get(level);
        boolean beamsAlongX = BreachConfig.VERTICAL_PLAY_BEAMS_ALONG_X.get();
        BlockInformation beamMat = new BlockInformation(Blocks.DARK_OAK_LOG.defaultBlockState(), Optional.empty());

        Vec3 dir = bulletVelocity.lengthSqr() > 1e-6
                ? bulletVelocity.normalize()
                : Vec3.atLowerCornerOf(hit.getDirection().getOpposite().getNormal());

        ResolvedBlock hitResolved = resolveBlock(level, factory, hitPos, hitState, hit.getLocation(), dir);
        if (hitResolved == null) return CarveResult.NOT_CARVED;

        if (hitResolved.isMira() || hitResolved.isShield() || ammoPenetration < hitResolved.spec().hardness()) {
            return CarveResult.NOT_CARVED;
        }

        if (!isChiseledBlock(hitState) && !hitState.isCollisionShapeFullBlock(level, hitPos)) {
            return CarveResult.NOT_CARVED;
        }

        float specialty = BreachConfig.getCaliberBlockMultiplier(
                ammoId,
                hitResolved.materialState(),
                hitResolved.isBarricade(),
                hitResolved.isArmored()
        );
        float effectiveDamage = baseDamage * specialty;
        if (effectiveDamage <= 0f) return CarveResult.NOT_CARVED;

        float maxHp = hitResolved.spec().hp();
        float ratio = Mth.clamp(effectiveDamage / maxHp, 0.05f, 1.5f);
        double minR = BreachConfig.MIN_HOLE_RADIUS.get();
        double maxR = BreachConfig.MAX_HOLE_RADIUS.get();
        double radiusBits = Mth.clamp(minR + (maxR - minR) * ratio, minR, maxR);
        double depthBits = Mth.clamp(Math.ceil(BreachConfig.CARVE_DEPTH_BITS.get() * ratio), 2.0, BreachConfig.CARVE_DEPTH_BITS.get());

        double rWorld = radiusBits / 16.0;
        double depthWorld = depthBits / 16.0;

        Vec3 entry = hit.getLocation();
        Vec3 exit = entry.add(dir.scale(depthWorld));

        int minX = Mth.floor(Math.min(entry.x, exit.x) - rWorld);
        int minY = Mth.floor(Math.min(entry.y, exit.y) - rWorld);
        int minZ = Mth.floor(Math.min(entry.z, exit.z) - rWorld);
        int maxX = Mth.floor(Math.max(entry.x, exit.x) + rWorld);
        int maxY = Mth.floor(Math.max(entry.y, exit.y) + rWorld);
        int maxZ = Mth.floor(Math.max(entry.z, exit.z) + rWorld);

        boolean carvedAny = false;
        double rSq = rWorld * rWorld;
        Set<Integer> affectedBarricades = new HashSet<>();

        for (int bx = minX; bx <= maxX; bx++) {
            for (int by = minY; by <= maxY; by++) {
                for (int bz = minZ; bz <= maxZ; bz++) {
                    BlockPos pos = new BlockPos(bx, by, bz);
                    BlockState state = level.getBlockState(pos);
                    if (state.isAir()) continue;

                    ResolvedBlock target = resolveBlock(level, factory, pos, state, entry, dir);
                    if (target == null || target.isMira() || target.isShield() || ammoPenetration < target.spec().hardness()) continue;
                    if (!isChiseledBlock(state) && !state.isCollisionShapeFullBlock(level, pos)) continue;

                    ResetData.recordOriginal(level, pos);
                    IWorldAreaMutator mutator = factory.in(level, pos);
                    boolean blockModified = false;

                    try (var ignored = mutator.batch()) {
                        for (int ix = 0; ix < 16; ix++) {
                            double wx = bx + (ix + 0.5) / 16.0;
                            if (wx < Math.min(entry.x, exit.x) - rWorld || wx > Math.max(entry.x, exit.x) + rWorld) continue;

                            for (int iy = 0; iy < 16; iy++) {
                                double wy = by + (iy + 0.5) / 16.0;
                                if (wy < Math.min(entry.y, exit.y) - rWorld || wy > Math.max(entry.y, exit.y) + rWorld) continue;

                                for (int iz = 0; iz < 16; iz++) {
                                    double wz = bz + (iz + 0.5) / 16.0;
                                    if (wz < Math.min(entry.z, exit.z) - rWorld || wz > Math.max(entry.z, exit.z) + rWorld) continue;

                                    Vec3 bitWorld = new Vec3(wx, wy, wz);
                                    Vec3 ap = bitWorld.subtract(entry);
                                    double t = Mth.clamp(ap.dot(dir), 0.0, depthWorld);
                                    Vec3 closest = entry.add(dir.scale(t));

                                    if (bitWorld.distanceToSqr(closest) <= rSq) {
                                        Vec3 localBit = new Vec3((ix + 0.5) / 16.0, (iy + 0.5) / 16.0, (iz + 0.5) / 16.0);
                                        if (target.isVerticalFloor() && isJoistBit(ix, iy, iz, beamsAlongX)) {
                                            mutator.overrideInAreaTarget(beamMat, localBit);
                                            continue;
                                        }
                                        mutator.clearInAreaTarget(localBit);
                                        blockModified = true;
                                        carvedAny = true;
                                    }
                                }
                            }
                        }
                    }

                    if (blockModified) {
                        if (target.isBarricade()) {
                            BarricadeData.BarricadeGroup g = barricadeData.getAt(pos);
                            if (g != null) affectedBarricades.add(g.id());
                        }
                        double threshold = BreachConfig.COLLAPSE_THRESHOLD.get();
                        long remaining = mutator.stream()
                                .filter(info -> !info.getBlockInformation().isAir())
                                .count();

                        if (target.isVerticalFloor()) {
                            if (remaining <= JOIST_BITS_PER_BLOCK + (BITS_PER_BLOCK - JOIST_BITS_PER_BLOCK) * threshold) {
                                placeFloorJoists(level, pos);
                            }
                        } else {
                            int maxBits = target.isBarricade() ? BARRICADE_BITS_PER_BLOCK : BITS_PER_BLOCK;
                            if (remaining == 0 || (threshold > 0.0 && remaining < maxBits * threshold)) {
                                if (target.isBarricade()) barricadeData.removeBlock(pos);
                                if (target.isReinforced()) reinforcementData.removeBlock(pos);
                                if (target.isFoam()) foamData.removeFoamBlock(pos);
                                boolean noDrop = target.isBarricade() || target.isReinforced() || target.isFoam();
                                level.destroyBlock(pos, !noDrop && BreachConfig.DROP_BLOCKS.get(), owner);
                            }
                        }
                    }
                }
            }
        }

        if (!carvedAny) {
            return CarveResult.NOT_CARVED;
        }

        BlockState mat = hitResolved.materialState();
        level.sendParticles(
                new BlockParticleOption(ParticleTypes.BLOCK, mat),
                entry.x, entry.y, entry.z,
                8, 0.08, 0.08, 0.08, 0.12
        );
        level.playSound(
                null,
                hitPos,
                mat.getSoundType(level, hitPos, owner).getBreakSound(),
                SoundSource.BLOCKS,
                0.65f,
                0.9f + level.random.nextFloat() * 0.2f
        );
        if (!affectedBarricades.isEmpty()) {
            checkBarricadeCollapse(level, affectedBarricades);
        }

        Vec3 checkExit = hitResolved.isBarricade()
                ? entry.add(dir.scale(0.28))
                : exit.add(dir.scale(0.08));
        boolean pierced = isPointClear(level, factory, checkExit);

        return new CarveResult(true, pierced, checkExit, hitResolved.isBarricade(), hitResolved.isArmored());
    }

    public static void carveThermiteRim(
            ServerLevel level,
            BlockPos pos,
            Direction towardHole,
            double depthBits,
            float thermitePen,
            boolean allowUnconfigured,
            @Nullable Entity owner
    ) {
        BlockState state = level.getBlockState(pos);
        if (state.isAir() || state.getDestroySpeed(level, pos) < 0f) return;

        IMutatorFactory factory = IChiselsAndBitsAPI.getInstance().getMutatorFactory();
        ResolvedBlock resolved = resolveBlock(level, factory, pos, state, Vec3.atCenterOf(pos), Vec3.atLowerCornerOf(towardHole.getNormal()));
        if (resolved != null) {
            if (resolved.isMira() || resolved.isShield() || thermitePen < resolved.spec().hardness()) return;
        } else if (!allowUnconfigured) {
            return;
        }

        if (!isChiseledBlock(state) && !state.isCollisionShapeFullBlock(level, pos)) return;

        ResetData.recordOriginal(level, pos);
        boolean isVerticalFloor = resolved != null && resolved.isVerticalFloor();
        boolean beamsAlongX = BreachConfig.VERTICAL_PLAY_BEAMS_ALONG_X.get();
        BlockInformation beamMat = new BlockInformation(Blocks.DARK_OAK_LOG.defaultBlockState(), Optional.empty());

        IWorldAreaMutator mutator = factory.in(level, pos);
        boolean modified = false;

        try (var ignored = mutator.batch()) {
            for (int ix = 0; ix < 16; ix++) {
                for (int iy = 0; iy < 16; iy++) {
                    for (int iz = 0; iz < 16; iz++) {
                        int distFromHoleFace = switch (towardHole) {
                            case EAST -> 15 - ix;
                            case WEST -> ix;
                            case UP -> 15 - iy;
                            case DOWN -> iy;
                            case SOUTH -> 15 - iz;
                            case NORTH -> iz;
                        };
                        double jitter = chunkJitter((pos.getX() * 16 + ix) >> 1, (pos.getY() * 16 + iy) >> 1, (pos.getZ() * 16 + iz) >> 1) * 1.6;
                        if (distFromHoleFace < depthBits + jitter) {
                            Vec3 local = new Vec3((ix + 0.5) / 16.0, (iy + 0.5) / 16.0, (iz + 0.5) / 16.0);
                            if (isVerticalFloor && isJoistBit(ix, iy, iz, beamsAlongX)) {
                                mutator.overrideInAreaTarget(beamMat, local);
                                continue;
                            }
                            mutator.clearInAreaTarget(local);
                            modified = true;
                        }
                    }
                }
            }
        }

        if (modified) {
            double threshold = BreachConfig.COLLAPSE_THRESHOLD.get();
            long remaining = mutator.stream()
                    .filter(info -> !info.getBlockInformation().isAir())
                    .count();
            if (isVerticalFloor) {
                if (remaining <= JOIST_BITS_PER_BLOCK + (BITS_PER_BLOCK - JOIST_BITS_PER_BLOCK) * threshold) {
                    placeFloorJoists(level, pos);
                }
            } else if (remaining == 0 || (threshold > 0.0 && remaining < BITS_PER_BLOCK * threshold)) {
                boolean wasReinforced = ReinforcementManager.isValidReinforcedBlock(level, pos);
                boolean wasFoam = FoamData.get(level).isFoamBlock(pos);
                if (wasReinforced) ReinforcementData.get(level).removeBlock(pos);
                if (wasFoam) FoamData.get(level).removeFoamBlock(pos);
                level.destroyBlock(pos, !(wasReinforced || wasFoam) && BreachConfig.DROP_BLOCKS.get(), owner);
            }
        }
    }


    /**
     * Schneidet für den Schweißbrenner (Maverick) ein präzises C&B-Loch in normale Wände,
     * Barrikaden und verstärkte Wände, ohne ganze Blöcke zu löschen.
     */
    public static boolean carveTorchBeam(
            ServerLevel level,
            Vec3 entry,
            Vec3 dir,
            double radiusBits,
            double depthBits,
            boolean allowReinforced,
            boolean allowBarricade,
            boolean allowCastle,
            @Nullable Entity owner
    ) {
        double rWorld = Mth.clamp(radiusBits, 0.5, 512.0) / 16.0;
        double depthWorld = Mth.clamp(depthBits, 0.5, 512.0) / 16.0;
        Vec3 normDir = dir.lengthSqr() > 1e-6 ? dir.normalize() : new Vec3(0, 0, 1);
        Vec3 exit = entry.add(normDir.scale(depthWorld));

        int minX = Mth.floor(Math.min(entry.x, exit.x) - rWorld);
        int minY = Mth.floor(Math.min(entry.y, exit.y) - rWorld);
        int minZ = Mth.floor(Math.min(entry.z, exit.z) - rWorld);
        int maxX = Mth.floor(Math.max(entry.x, exit.x) + rWorld);
        int maxY = Mth.floor(Math.max(entry.y, exit.y) + rWorld);
        int maxZ = Mth.floor(Math.max(entry.z, exit.z) + rWorld);

        IMutatorFactory factory = IChiselsAndBitsAPI.getInstance().getMutatorFactory();
        BarricadeData barricadeData = BarricadeData.get(level);
        FoamData foamData = FoamData.get(level);
        double rSq = rWorld * rWorld;
        boolean carvedAny = false;
        Set<Integer> affectedBarricades = new HashSet<>();

        for (int bx = minX; bx <= maxX; bx++) {
            for (int by = minY; by <= maxY; by++) {
                for (int bz = minZ; bz <= maxZ; bz++) {
                    BlockPos pos = new BlockPos(bx, by, bz);
                    BlockState state = level.getBlockState(pos);
                    if (state.isAir() || state.getDestroySpeed(level, pos) < 0f) continue;

                    if (MiraData.get(level).isMiraBlock(pos) || ShieldData.get(level).isShieldBlock(pos)) continue;

                    BarricadeData.BarricadeGroup barGroup = barricadeData.getAt(pos);
                    boolean isBarricade = barGroup != null;
                    if (isBarricade) {
                        if (barGroup.armored() && !allowCastle) continue;
                        if (!barGroup.armored() && !allowBarricade) continue;
                    }

                    boolean isReinforced = ReinforcementManager.isValidReinforcedBlock(level, pos);
                    if (isReinforced && !allowReinforced) continue;

                    boolean isChiseled = isChiseledBlock(state);
                    if (!isChiseled && !state.isCollisionShapeFullBlock(level, pos)) continue;

                    ResetData.recordOriginal(level, pos);
                    IWorldAreaMutator mutator = factory.in(level, pos);
                    boolean blockModified = false;

                    try (var ignored = mutator.batch()) {
                        for (int ix = 0; ix < 16; ix++) {
                            double wx = bx + (ix + 0.5) / 16.0;
                            if (wx < Math.min(entry.x, exit.x) - rWorld || wx > Math.max(entry.x, exit.x) + rWorld) continue;

                            for (int iy = 0; iy < 16; iy++) {
                                double wy = by + (iy + 0.5) / 16.0;
                                if (wy < Math.min(entry.y, exit.y) - rWorld || wy > Math.max(entry.y, exit.y) + rWorld) continue;

                                for (int iz = 0; iz < 16; iz++) {
                                    double wz = bz + (iz + 0.5) / 16.0;
                                    if (wz < Math.min(entry.z, exit.z) - rWorld || wz > Math.max(entry.z, exit.z) + rWorld) continue;

                                    Vec3 bitWorld = new Vec3(wx, wy, wz);
                                    Vec3 ap = bitWorld.subtract(entry);
                                    double t = Mth.clamp(ap.dot(normDir), 0.0, depthWorld);
                                    Vec3 closest = entry.add(normDir.scale(t));

                                    if (bitWorld.distanceToSqr(closest) <= rSq) {
                                        Vec3 localBit = new Vec3((ix + 0.5) / 16.0, (iy + 0.5) / 16.0, (iz + 0.5) / 16.0);
                                        if (isChiseled) {
                                            Optional<IStateEntryInfo> existing = mutator.getInAreaTarget(localBit);
                                            if (existing.isEmpty() || existing.get().getBlockInformation().isAir()) continue;
                                        }
                                        mutator.clearInAreaTarget(localBit);
                                        blockModified = true;
                                        carvedAny = true;
                                    }
                                }
                            }
                        }
                    }

                    if (blockModified) {
                        if (isBarricade) affectedBarricades.add(barGroup.id());
                        if (!isReinforced) {
                            double threshold = BreachConfig.COLLAPSE_THRESHOLD.get();
                            long remaining = mutator.stream()
                                    .filter(info -> !info.getBlockInformation().isAir())
                                    .count();
                            int maxBits = isBarricade ? BARRICADE_BITS_PER_BLOCK : BITS_PER_BLOCK;
                            if (remaining == 0 || (threshold > 0.0 && remaining < maxBits * threshold)) {
                                if (isBarricade) barricadeData.removeBlock(pos);
                                boolean isFoam = foamData.isFoamBlock(pos);
                                if (isFoam) foamData.removeFoamBlock(pos);
                                boolean noDrop = isBarricade || isFoam;
                                level.destroyBlock(pos, !noDrop && BreachConfig.DROP_BLOCKS.get(), owner);
                            }
                        }
                    }
                }
            }
        }

        if (!affectedBarricades.isEmpty()) {
            checkBarricadeCollapse(level, affectedBarricades);
        }
        return carvedAny;
    }

    /**
     * Checks whether the Siphon Breacher Whip can cut through a specific block (works for both full blocks
     * and already-chiseled Chisels & Bits blocks!). Reinforced Walls, Mira Windows & Deployable Shields are ALWAYS immune.
     */
    public static boolean canWhipBreachBlock(
            ServerLevel level,
            BlockPos pos,
            Vec3 samplePoint,
            Vec3 dir,
            double maxHardness,
            boolean allowBarricade,
            boolean allowCastle,
            boolean allowUnconfigured
    ) {
        BlockState state = level.getBlockState(pos);
        if (state.isAir()) return true;
        if (state.getDestroySpeed(level, pos) < 0f) return false;

        // Reinforced Walls, Mira Windows & Deployable Shields ALWAYS block the Siphon Breacher!
        if (ReinforcementManager.isValidReinforcedBlock(level, pos)) return false;
        if (MiraData.get(level).isMiraBlock(pos) || ShieldData.get(level).isShieldBlock(pos)) return false;

        BarricadeData.BarricadeGroup barGroup = BarricadeData.get(level).getAt(pos);
        if (barGroup != null) {
            return barGroup.armored() ? allowCastle : allowBarricade;
        }

        if (KineticBarrierData.get(level).isBarrierBlock(pos)) {
            return KineticBarrierManager.getBarrierSpec().hardness() <= maxHardness;
        }

        if (FoamData.get(level).isFoamBlock(pos)) {
            return FoamManager.getFoamSpec().hardness() <= maxHardness;
        }

        IMutatorFactory factory = IChiselsAndBitsAPI.getInstance().getMutatorFactory();
        Vec3 normDir = dir.lengthSqr() > 1e-6 ? dir.normalize() : new Vec3(0, 0, 1);
        ResolvedBlock resolved = resolveBlock(level, factory, pos, state, samplePoint, normDir);
        if (resolved != null && resolved.spec() != null) {
            if (resolved.isReinforced() || resolved.isMira() || resolved.isShield()) return false;
            return resolved.spec().hardness() <= maxHardness;
        }

        if (!allowUnconfigured) return false;
        return state.getDestroySpeed(level, pos) <= (float) maxHardness;
    }

    /**
     * Carves a continuous shoot-through circular Chisels & Bits hole directly along the Siphon Breacher Whip beam
     * through all breachable soft blocks in its path (never touches Reinforced Walls, Mira, Shields or hard walls!).
     */
    public static boolean carveSiphonWhipBeam(
            ServerLevel level,
            Vec3 start,
            Vec3 end,
            double radiusBits,
            double maxHardness,
            boolean allowBarricade,
            boolean allowCastle,
            boolean allowUnconfigured,
            @Nullable Entity owner
    ) {
        Vec3 delta = end.subtract(start);
        double totalLen = delta.length();
        if (totalLen < 0.05) return false;
        Vec3 normDir = delta.scale(1.0 / totalLen);
        double rWorld = Mth.clamp(radiusBits, 2.0, 12.0) / 16.0;
        double rSq = rWorld * rWorld;

        // Collect only candidate blocks close to the actual 3D ray segment (fast & zero full-AABB scan!)
        Set<BlockPos> candidates = new HashSet<>();
        int steps = Math.max(2, (int) Math.ceil(totalLen / 0.22));
        for (int s = 0; s <= steps; s++) {
            double t = (s / (double) steps) * totalLen;
            Vec3 pt = start.add(normDir.scale(t));
            int bx0 = Mth.floor(pt.x - rWorld);
            int by0 = Mth.floor(pt.y - rWorld);
            int bz0 = Mth.floor(pt.z - rWorld);
            int bx1 = Mth.floor(pt.x + rWorld);
            int by1 = Mth.floor(pt.y + rWorld);
            int bz1 = Mth.floor(pt.z + rWorld);
            for (int bx = bx0; bx <= bx1; bx++) {
                for (int by = by0; by <= by1; by++) {
                    for (int bz = bz0; bz <= bz1; bz++) {
                        candidates.add(new BlockPos(bx, by, bz));
                    }
                }
            }
        }

        IMutatorFactory factory = IChiselsAndBitsAPI.getInstance().getMutatorFactory();
        BarricadeData barricadeData = BarricadeData.get(level);
        FoamData foamData = FoamData.get(level);
        boolean carvedAny = false;
        Set<Integer> affectedBarricades = new HashSet<>();

        for (BlockPos pos : candidates) {
            BlockState state = level.getBlockState(pos);
            if (state.isAir() || state.getDestroySpeed(level, pos) < 0f) continue;

            boolean isChiseled = isChiseledBlock(state);
            if (!isChiseled && !state.isCollisionShapeFullBlock(level, pos)) continue;

            Vec3 blockCenter = Vec3.atCenterOf(pos);
            if (!canWhipBreachBlock(level, pos, blockCenter, normDir, maxHardness, allowBarricade, allowCastle, allowUnconfigured)) {
                continue;
            }

            BarricadeData.BarricadeGroup barGroup = barricadeData.getAt(pos);
            boolean isBarricade = barGroup != null;

            ResetData.recordOriginal(level, pos);
            IWorldAreaMutator mutator = factory.in(level, pos);
            boolean blockModified = false;

            int bx = pos.getX(), by = pos.getY(), bz = pos.getZ();
            try (var ignored = mutator.batch()) {
                for (int ix = 0; ix < 16; ix++) {
                    double wx = bx + (ix + 0.5) / 16.0;
                    for (int iy = 0; iy < 16; iy++) {
                        double wy = by + (iy + 0.5) / 16.0;
                        for (int iz = 0; iz < 16; iz++) {
                            double wz = bz + (iz + 0.5) / 16.0;
                            Vec3 bitWorld = new Vec3(wx, wy, wz);
                            Vec3 ap = bitWorld.subtract(start);
                            double proj = Mth.clamp(ap.dot(normDir), 0.0, totalLen);
                            Vec3 closest = start.add(normDir.scale(proj));
                            if (bitWorld.distanceToSqr(closest) <= rSq) {
                                Vec3 localBit = new Vec3((ix + 0.5) / 16.0, (iy + 0.5) / 16.0, (iz + 0.5) / 16.0);
                                if (isChiseled) {
                                    Optional<IStateEntryInfo> existing = mutator.getInAreaTarget(localBit);
                                    if (existing.isEmpty() || existing.get().getBlockInformation().isAir()) continue;
                                }
                                mutator.clearInAreaTarget(localBit);
                                blockModified = true;
                                carvedAny = true;
                            }
                        }
                    }
                }
            }

            if (blockModified) {
                if (isBarricade) affectedBarricades.add(barGroup.id());
                double threshold = BreachConfig.COLLAPSE_THRESHOLD.get();
                long remaining = mutator.stream()
                        .filter(info -> !info.getBlockInformation().isAir())
                        .count();
                int maxBits = isBarricade ? BARRICADE_BITS_PER_BLOCK : BITS_PER_BLOCK;
                if (remaining == 0 || (threshold > 0.0 && remaining < maxBits * threshold)) {
                    if (isBarricade) barricadeData.removeBlock(pos);
                    boolean isFoam = foamData.isFoamBlock(pos);
                    if (isFoam) foamData.removeFoamBlock(pos);
                    boolean noDrop = isBarricade || isFoam;
                    level.destroyBlock(pos, !noDrop && BreachConfig.DROP_BLOCKS.get(), owner);
                }
            }
        }

        if (!affectedBarricades.isEmpty()) {
            checkBarricadeCollapse(level, affectedBarricades);
        }
        return carvedAny;
    }

    /** Clean circular breach for the Impact Breach Grenade (rotation holes in soft walls/floors). */
    public static void applyImpactBreach(
            ServerLevel level,
            Vec3 center,
            double breachRadius,
            float blastPenetration,
            @Nullable Entity owner
    ) {
        if (breachRadius <= 0.1) return;

        double coreRadius = breachRadius * 0.62;
        double jaggedWorld = BreachConfig.EXPLOSION_JAGGEDNESS_BITS.get() / 16.0;
        double collapseThreshold = BreachConfig.COLLAPSE_THRESHOLD.get();
        boolean dropBlocks = BreachConfig.DROP_BLOCKS.get();
        boolean beamsAlongX = BreachConfig.VERTICAL_PLAY_BEAMS_ALONG_X.get();
        BlockInformation beamMat = new BlockInformation(Blocks.DARK_OAK_LOG.defaultBlockState(), Optional.empty());

        int scanR = Mth.ceil(breachRadius + jaggedWorld + 0.5);
        int cx = Mth.floor(center.x);
        int cy = Mth.floor(center.y);
        int cz = Mth.floor(center.z);

        IMutatorFactory factory = IChiselsAndBitsAPI.getInstance().getMutatorFactory();
        BlockHealthData healthData = BlockHealthData.get(level);
        BarricadeData barricadeData = BarricadeData.get(level);
        ReinforcementData reinforcementData = ReinforcementData.get(level);
        FoamData foamData = FoamData.get(level);
        Set<Integer> affectedBarricades = new HashSet<>();
        int particleBursts = 0;

        for (int bx = cx - scanR; bx <= cx + scanR; bx++) {
            for (int by = cy - scanR; by <= cy + scanR; by++) {
                for (int bz = cz - scanR; bz <= cz + scanR; bz++) {
                    BlockPos pos = new BlockPos(bx, by, bz);
                    BlockState state = level.getBlockState(pos);
                    if (state.isAir()) continue;

                    Vec3 blockCenter = new Vec3(bx + 0.5, by + 0.5, bz + 0.5);
                    Vec3 toBlock = blockCenter.subtract(center);
                    Vec3 dir = toBlock.lengthSqr() > 1e-6 ? toBlock.normalize() : new Vec3(0, 1, 0);

                    ResolvedBlock resolved = resolveBlock(level, factory, pos, state, blockCenter, dir);
                    if (resolved == null) continue;
                    if (resolved.isMira() || resolved.isShield() || blastPenetration < resolved.spec().hardness()) continue;

                    double nx = Mth.clamp(center.x, bx, bx + 1.0);
                    double ny = Mth.clamp(center.y, by, by + 1.0);
                    double nz = Mth.clamp(center.z, bz, bz + 1.0);
                    double minDist = center.distanceTo(new Vec3(nx, ny, nz));
                    if (minDist > breachRadius + jaggedWorld) continue;

                    double fx = (center.x - bx > 0.5) ? bx : bx + 1.0;
                    double fy = (center.y - by > 0.5) ? by : by + 1.0;
                    double fz = (center.z - bz > 0.5) ? bz : bz + 1.0;
                    double maxDist = center.distanceTo(new Vec3(fx, fy, fz));

                    ResetData.recordOriginal(level, pos);
                    boolean isFullOrChiseled = isChiseledBlock(state) || state.isCollisionShapeFullBlock(level, pos);

                    if (maxDist <= coreRadius || (!isFullOrChiseled && minDist <= breachRadius)) {
                        healthData.remove(pos);
                        level.destroyBlockProgress(pos.hashCode(), pos, -1);

                        if (resolved.isVerticalFloor()) {
                            placeFloorJoists(level, pos);
                        } else {
                            if (resolved.isBarricade()) {
                                BarricadeData.BarricadeGroup g = barricadeData.getAt(pos);
                                if (g != null) affectedBarricades.add(g.id());
                                barricadeData.removeBlock(pos);
                            }
                            if (resolved.isReinforced()) reinforcementData.removeBlock(pos);
                            if (resolved.isFoam()) foamData.removeFoamBlock(pos);
                            boolean noDrop = resolved.isBarricade() || resolved.isReinforced() || resolved.isFoam();
                            level.destroyBlock(pos, !noDrop && dropBlocks, owner);
                        }

                        if (particleBursts < 14) {
                            level.sendParticles(
                                    new BlockParticleOption(ParticleTypes.BLOCK, resolved.materialState()),
                                    blockCenter.x, blockCenter.y, blockCenter.z,
                                    10, 0.35, 0.35, 0.35, 0.22
                            );
                            particleBursts++;
                        }
                        continue;
                    }

                    IWorldAreaMutator mutator = factory.in(level, pos);
                    boolean modified = false;
                    double limit = breachRadius + jaggedWorld;

                    try (var ignored = mutator.batch()) {
                        for (int ix = 0; ix < 16; ix++) {
                            double wx = bx + (ix + 0.5) / 16.0;
                            double dx = wx - center.x;
                            double dxSq = dx * dx;
                            if (dxSq > limit * limit) continue;

                            for (int iy = 0; iy < 16; iy++) {
                                double wy = by + (iy + 0.5) / 16.0;
                                double dy = wy - center.y;
                                double dxySq = dxSq + dy * dy;
                                if (dxySq > limit * limit) continue;

                                for (int iz = 0; iz < 16; iz++) {
                                    double wz = bz + (iz + 0.5) / 16.0;
                                    double dz = wz - center.z;
                                    double dist = Math.sqrt(dxySq + dz * dz);

                                    double jitter = jaggedWorld > 0.0
                                            ? chunkJitter((bx * 16 + ix) >> 1, (by * 16 + iy) >> 1, (bz * 16 + iz) >> 1) * jaggedWorld
                                            : 0.0;

                                    if (dist <= breachRadius + jitter) {
                                        Vec3 local = new Vec3((ix + 0.5) / 16.0, (iy + 0.5) / 16.0, (iz + 0.5) / 16.0);
                                        if (resolved.isVerticalFloor() && isJoistBit(ix, iy, iz, beamsAlongX)) {
                                            mutator.overrideInAreaTarget(beamMat, local);
                                            continue;
                                        }
                                        mutator.clearInAreaTarget(local);
                                        modified = true;
                                    }
                                }
                            }
                        }
                    }

                    if (modified) {
                        if (resolved.isBarricade()) {
                            BarricadeData.BarricadeGroup g = barricadeData.getAt(pos);
                            if (g != null) affectedBarricades.add(g.id());
                        }
                        long remaining = mutator.stream()
                                .filter(info -> !info.getBlockInformation().isAir())
                                .count();

                        if (resolved.isVerticalFloor()) {
                            if (remaining <= JOIST_BITS_PER_BLOCK + (BITS_PER_BLOCK - JOIST_BITS_PER_BLOCK) * collapseThreshold) {
                                placeFloorJoists(level, pos);
                            }
                        } else {
                            int maxBits = resolved.isBarricade() ? BARRICADE_BITS_PER_BLOCK : BITS_PER_BLOCK;
                            if (remaining == 0 || (collapseThreshold > 0.0 && remaining < maxBits * collapseThreshold)) {
                                healthData.remove(pos);
                                if (resolved.isBarricade()) barricadeData.removeBlock(pos);
                                if (resolved.isReinforced()) reinforcementData.removeBlock(pos);
                                if (resolved.isFoam()) foamData.removeFoamBlock(pos);
                                boolean noDrop = resolved.isBarricade() || resolved.isReinforced() || resolved.isFoam();
                                level.destroyBlock(pos, !noDrop && dropBlocks, owner);
                            }
                        }

                        if (particleBursts < 14) {
                            level.sendParticles(
                                    new BlockParticleOption(ParticleTypes.BLOCK, resolved.materialState()),
                                    blockCenter.x, blockCenter.y, blockCenter.z,
                                    6, 0.25, 0.25, 0.25, 0.15
                            );
                            particleBursts++;
                        }
                    }
                }
            }
        }

        if (!affectedBarricades.isEmpty()) {
            checkBarricadeCollapse(level, affectedBarricades);
        }
    }

    public static Set<BlockPos> applyExplosionBreach(
            ServerLevel level,
            Vec3 center,
            float rawRadius,
            float blastPenetration,
            @Nullable Entity owner
    ) {
        double maxCap = BreachConfig.MAX_EXPLOSION_RADIUS.get();
        double baseRadius = Math.min(rawRadius * BreachConfig.EXPLOSION_RADIUS_MULTIPLIER.get(), maxCap);
        if (baseRadius <= 0.1) return Set.of();

        double coreRatio = BreachConfig.EXPLOSION_CORE_RATIO.get();
        double jaggedWorld = BreachConfig.EXPLOSION_JAGGEDNESS_BITS.get() / 16.0;
        double collapseThreshold = BreachConfig.COLLAPSE_THRESHOLD.get();
        boolean dropBlocks = BreachConfig.DROP_BLOCKS.get();
        boolean beamsAlongX = BreachConfig.VERTICAL_PLAY_BEAMS_ALONG_X.get();
        BlockInformation beamMat = new BlockInformation(Blocks.DARK_OAK_LOG.defaultBlockState(), Optional.empty());

        int scanR = Mth.ceil(Math.min(baseRadius * 1.35, maxCap) + jaggedWorld + 0.5);
        int cx = Mth.floor(center.x);
        int cy = Mth.floor(center.y);
        int cz = Mth.floor(center.z);

        IMutatorFactory factory = IChiselsAndBitsAPI.getInstance().getMutatorFactory();
        BlockHealthData healthData = BlockHealthData.get(level);
        BarricadeData barricadeData = BarricadeData.get(level);
        ReinforcementData reinforcementData = ReinforcementData.get(level);
        FoamData foamData = FoamData.get(level);
        Set<BlockPos> handled = new HashSet<>();
        Set<Integer> affectedBarricades = new HashSet<>();
        int particleBursts = 0;

        for (int bx = cx - scanR; bx <= cx + scanR; bx++) {
            for (int by = cy - scanR; by <= cy + scanR; by++) {
                for (int bz = cz - scanR; bz <= cz + scanR; bz++) {
                    BlockPos pos = new BlockPos(bx, by, bz);
                    BlockState state = level.getBlockState(pos);
                    if (state.isAir()) continue;

                    Vec3 blockCenter = new Vec3(bx + 0.5, by + 0.5, bz + 0.5);
                    if (blockCenter.distanceTo(center) > scanR + 1.0) continue;

                    Vec3 toBlock = blockCenter.subtract(center);
                    Vec3 dir = toBlock.lengthSqr() > 1e-6 ? toBlock.normalize() : new Vec3(0, 1, 0);
                    ResolvedBlock resolved = resolveBlock(level, factory, pos, state, blockCenter, dir);
                    if (resolved == null) continue;

                    if (resolved.isMira() || resolved.isShield() || blastPenetration < resolved.spec().hardness()) {
                        handled.add(pos);
                        continue;
                    }

                    double hpFactor = Mth.clamp(Math.sqrt(30.0 / resolved.spec().hp()), 0.45, 1.35);
                    double localRadius = Math.min(baseRadius * hpFactor, maxCap);
                    double localCore = localRadius * coreRatio;

                    double nx = Mth.clamp(center.x, bx, bx + 1.0);
                    double ny = Mth.clamp(center.y, by, by + 1.0);
                    double nz = Mth.clamp(center.z, bz, bz + 1.0);
                    double minDist = center.distanceTo(new Vec3(nx, ny, nz));
                    if (minDist > localRadius + jaggedWorld) continue;

                    double fx = (center.x - bx > 0.5) ? bx : bx + 1.0;
                    double fy = (center.y - by > 0.5) ? by : by + 1.0;
                    double fz = (center.z - bz > 0.5) ? bz : bz + 1.0;
                    double maxDist = center.distanceTo(new Vec3(fx, fy, fz));

                    handled.add(pos);
                    ResetData.recordOriginal(level, pos);
                    boolean isFullOrChiseled = isChiseledBlock(state) || state.isCollisionShapeFullBlock(level, pos);

                    if (maxDist <= localCore || (!isFullOrChiseled && minDist <= localRadius)) {
                        healthData.remove(pos);
                        level.destroyBlockProgress(pos.hashCode(), pos, -1);

                        if (resolved.isVerticalFloor()) {
                            placeFloorJoists(level, pos);
                        } else {
                            if (resolved.isBarricade()) {
                                BarricadeData.BarricadeGroup g = barricadeData.getAt(pos);
                                if (g != null) affectedBarricades.add(g.id());
                                barricadeData.removeBlock(pos);
                            }
                            if (resolved.isReinforced()) reinforcementData.removeBlock(pos);
                            if (resolved.isFoam()) foamData.removeFoamBlock(pos);
                            boolean noDrop = resolved.isBarricade() || resolved.isReinforced() || resolved.isFoam();
                            level.destroyBlock(pos, !noDrop && dropBlocks, owner);
                        }

                        if (particleBursts < 14) {
                            level.sendParticles(
                                    new BlockParticleOption(ParticleTypes.BLOCK, resolved.materialState()),
                                    blockCenter.x, blockCenter.y, blockCenter.z,
                                    10, 0.35, 0.35, 0.35, 0.2
                            );
                            particleBursts++;
                        }
                        continue;
                    }

                    IWorldAreaMutator mutator = factory.in(level, pos);
                    boolean modified = false;

                    try (var ignored = mutator.batch()) {
                        for (int ix = 0; ix < 16; ix++) {
                            double wx = bx + (ix + 0.5) / 16.0;
                            double dx = wx - center.x;
                            double dxSq = dx * dx;
                            double limit = localRadius + jaggedWorld;
                            if (dxSq > limit * limit) continue;

                            for (int iy = 0; iy < 16; iy++) {
                                double wy = by + (iy + 0.5) / 16.0;
                                double dy = wy - center.y;
                                double dxySq = dxSq + dy * dy;
                                if (dxySq > limit * limit) continue;

                                for (int iz = 0; iz < 16; iz++) {
                                    double wz = bz + (iz + 0.5) / 16.0;
                                    double dz = wz - center.z;
                                    double dist = Math.sqrt(dxySq + dz * dz);

                                    double jitter = jaggedWorld > 0.0
                                            ? chunkJitter((bx * 16 + ix) >> 1, (by * 16 + iy) >> 1, (bz * 16 + iz) >> 1) * jaggedWorld
                                            : 0.0;

                                    if (dist <= localRadius + jitter) {
                                        Vec3 local = new Vec3((ix + 0.5) / 16.0, (iy + 0.5) / 16.0, (iz + 0.5) / 16.0);
                                        if (resolved.isVerticalFloor() && isJoistBit(ix, iy, iz, beamsAlongX)) {
                                            mutator.overrideInAreaTarget(beamMat, local);
                                            continue;
                                        }
                                        mutator.clearInAreaTarget(local);
                                        modified = true;
                                    }
                                }
                            }
                        }
                    }

                    if (modified) {
                        if (resolved.isBarricade()) {
                            BarricadeData.BarricadeGroup g = barricadeData.getAt(pos);
                            if (g != null) affectedBarricades.add(g.id());
                        }
                        long remaining = mutator.stream()
                                .filter(info -> !info.getBlockInformation().isAir())
                                .count();

                        if (resolved.isVerticalFloor()) {
                            if (remaining <= JOIST_BITS_PER_BLOCK + (BITS_PER_BLOCK - JOIST_BITS_PER_BLOCK) * collapseThreshold) {
                                placeFloorJoists(level, pos);
                            }
                        } else {
                            int maxBits = resolved.isBarricade() ? BARRICADE_BITS_PER_BLOCK : BITS_PER_BLOCK;
                            if (remaining == 0 || (collapseThreshold > 0.0 && remaining < maxBits * collapseThreshold)) {
                                healthData.remove(pos);
                                if (resolved.isBarricade()) barricadeData.removeBlock(pos);
                                if (resolved.isReinforced()) reinforcementData.removeBlock(pos);
                                if (resolved.isFoam()) foamData.removeFoamBlock(pos);
                                boolean noDrop = resolved.isBarricade() || resolved.isReinforced() || resolved.isFoam();
                                level.destroyBlock(pos, !noDrop && dropBlocks, owner);
                            }
                        }

                        if (particleBursts < 14) {
                            level.sendParticles(
                                    new BlockParticleOption(ParticleTypes.BLOCK, resolved.materialState()),
                                    blockCenter.x, blockCenter.y, blockCenter.z,
                                    6, 0.25, 0.25, 0.25, 0.15
                            );
                            particleBursts++;
                        }
                    }
                }
            }
        }

        if (!affectedBarricades.isEmpty()) {
            checkBarricadeCollapse(level, affectedBarricades);
        }

        return handled;
    }

    private static boolean isPointClear(ServerLevel level, IMutatorFactory factory, Vec3 point) {
        BlockPos pos = BlockPos.containing(point);
        BlockState state = level.getBlockState(pos);
        if (state.isAir() || state.getCollisionShape(level, pos).isEmpty()) return true;
        if (isChiseledBlock(state)) {
            Vec3 local = new Vec3(
                    Mth.clamp(point.x - pos.getX(), 0.001, 0.999),
                    Mth.clamp(point.y - pos.getY(), 0.001, 0.999),
                    Mth.clamp(point.z - pos.getZ(), 0.001, 0.999)
            );
            Optional<IStateEntryInfo> info = factory.in(level, pos).getInAreaTarget(local);
            return info.isEmpty() || info.get().getBlockInformation().isAir();
        }
        return false;
    }

    private static boolean checkBarricadeCollapse(ServerLevel level, Set<Integer> barricadeIds) {
        BarricadeData data = BarricadeData.get(level);
        IMutatorFactory factory = IChiselsAndBitsAPI.getInstance().getMutatorFactory();
        boolean collapsedAny = false;

        for (int id : barricadeIds) {
            if (BarricadeManager.isDeploying(id)) continue;
            BarricadeData.BarricadeGroup group = data.getById(id);
            if (group == null) continue;

            double collapseFraction = group.armored()
                    ? BreachConfig.CASTLE_COLLAPSE_FRACTION.get()
                    : BreachConfig.BARRICADE_COLLAPSE_FRACTION.get();
            if (collapseFraction >= 1.0) continue;

            long totalInitialBits = (long) Math.max(1, group.initialBlockCount()) * BARRICADE_BITS_PER_BLOCK;
            long remainingBits = 0;

            for (BlockPos bp : group.blocks()) {
                BlockState bs = level.getBlockState(bp);
                if (bs.isAir()) continue;
                if (isChiseledBlock(bs)) {
                    long count = factory.in(level, bp).stream()
                            .filter(info -> !info.getBlockInformation().isAir())
                            .count();
                    remainingBits += Math.min(count, BARRICADE_BITS_PER_BLOCK);
                } else {
                    remainingBits += BARRICADE_BITS_PER_BLOCK;
                }
            }

            double destroyedFraction = 1.0 - ((double) remainingBits / totalInitialBits);
            if (destroyedFraction >= collapseFraction) {
                BarricadeManager.shatterBarricade(level, data, id, false);
                collapsedAny = true;
            }
        }

        return collapsedAny;
    }

    private static double chunkJitter(int x, int y, int z) {
        int h = x * 374761393 + y * 668265263 + z * 2147483647;
        h = (h ^ (h >>> 13)) * 1274126177;
        h ^= (h >>> 16);
        return ((h & 0xFFFF) / 32767.5) - 1.0;
    }

    private static boolean isChiseledBlock(BlockState state) {
        return BuiltInRegistries.BLOCK.getKey(state.getBlock()).getNamespace().equals("chiselsandbits");
    }

    private static ResolvedBlock resolveBlock(
            ServerLevel level,
            IMutatorFactory factory,
            BlockPos pos,
            BlockState state,
            Vec3 hitLocation,
            Vec3 dir
    ) {
        if (MiraData.get(level).isMiraBlock(pos)) {
            return new ResolvedBlock(
                    MiraManager.getMiraSpec(),
                    Blocks.BLACK_STAINED_GLASS.defaultBlockState(),
                    false, false, false, true, false, false, false
            );
        }

        if (ShieldData.get(level).isShieldBlock(pos)) {
            return new ResolvedBlock(
                    ShieldManager.getShieldSpec(),
                    Blocks.IRON_BLOCK.defaultBlockState(),
                    false, false, false, false, true, false, false
            );
        }

        if (KineticBarrierData.get(level).isBarrierBlock(pos)) {
            return new ResolvedBlock(
                    KineticBarrierManager.getBarrierSpec(),
                    Blocks.DEEPSLATE_TILES.defaultBlockState(),
                    false, false, false, false, true, false, false
            );
        }

        BarricadeData.BarricadeGroup group = BarricadeData.get(level).getAt(pos);
        if (group != null) {
            return new ResolvedBlock(
                    BarricadeManager.getBarricadeSpec(group.armored()),
                    BarricadeManager.getParticleState(group.armored()),
                    true, group.armored(), false, false, false, false, false
            );
        }

        if (ReinforcementManager.isValidReinforcedBlock(level, pos)) {
            return new ResolvedBlock(
                    ReinforcementManager.getReinforcementSpec(),
                    Blocks.IRON_BLOCK.defaultBlockState(),
                    false, false, true, false, false, false, false
            );
        }

        boolean isFoamPos = FoamData.get(level).isFoamBlock(pos);

        BreachConfig.BlockSpec directSpec = BreachConfig.getBlockSpec(state);
        if (directSpec != null) {
            boolean vFloor = isVerticalFloorContext(level, pos, state);
            return new ResolvedBlock(directSpec, state, false, false, false, false, false, false, vFloor);
        }

        if (!isChiseledBlock(state)) {
            if (isFoamPos) {
                return new ResolvedBlock(
                        FoamManager.getFoamSpec(),
                        state,
                        false, false, false, false, false, true, false
                );
            }
            return null;
        }

        IWorldAreaMutator mutator = factory.in(level, pos);
        Vec3 inward = hitLocation.add(dir.scale(0.01));
        Vec3 local = new Vec3(
                Mth.clamp(inward.x - pos.getX(), 0.001, 0.999),
                Mth.clamp(inward.y - pos.getY(), 0.001, 0.999),
                Mth.clamp(inward.z - pos.getZ(), 0.001, 0.999)
        );

        Optional<IStateEntryInfo> targetBit = mutator.getInAreaTarget(local);
        if (targetBit.isPresent() && !targetBit.get().getBlockInformation().isAir()) {
            BlockState bitState = targetBit.get().getBlockInformation().blockState();
            if (isFoamPos && FoamManager.isFoamMaterial(bitState)) {
                return new ResolvedBlock(
                        FoamManager.getFoamSpec(),
                        bitState,
                        false, false, false, false, false, true, false
                );
            }
            BreachConfig.BlockSpec bitSpec = BreachConfig.getBlockSpec(bitState);
            if (bitSpec != null) {
                boolean vFloor = isVerticalFloorContext(level, pos, bitState);
                return new ResolvedBlock(bitSpec, bitState, false, false, false, false, false, false, vFloor);
            }
        }

        return mutator.stream()
                .filter(info -> !info.getBlockInformation().isAir())
                .map(info -> {
                    BlockState bs = info.getBlockInformation().blockState();
                    if (isFoamPos && FoamManager.isFoamMaterial(bs)) {
                        return new ResolvedBlock(
                                FoamManager.getFoamSpec(),
                                bs,
                                false, false, false, false, false, true, false
                        );
                    }
                    BreachConfig.BlockSpec spec = BreachConfig.getBlockSpec(bs);
                    if (spec == null) return null;
                    boolean vFloor = isVerticalFloorContext(level, pos, bs);
                    return new ResolvedBlock(spec, bs, false, false, false, false, false, false, vFloor);
                })
                .filter(r -> r != null)
                .findFirst()
                .orElse(null);
    }
}
