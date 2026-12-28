package com.example.breachable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.StainedGlassBlock;
import net.minecraft.world.level.block.StainedGlassPaneBlock;
import net.minecraft.world.level.block.TransparentBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.MapColor;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Generates compact 64x64 top-down bird's-eye and interior floorplan snapshots of an arena.
 * Auto-detects indoor roofs so defenders inside buildings immediately see rooms and doorways instead of the roof.
 */
public final class ArenaMapGenerator {
    public static final int GRID_SIZE = 64;

    private ArenaMapGenerator() {}

    public static ArenaMapPayload generate(
            ServerLevel level,
            @Nullable ArenaData.ArenaConfig arena,
            ServerPlayer viewer,
            String requestedMode,
            @Nullable Integer requestedSliceY,
            String viewerTeam
    ) {
        List<ArenaMapPayload.MapPin> atkPins = new ArrayList<>();
        List<ArenaMapPayload.MapPin> defPins = new ArrayList<>();
        List<ArenaMapPayload.SitePin> sitePins = new ArrayList<>();

        double minX = Double.POSITIVE_INFINITY;
        double maxX = Double.NEGATIVE_INFINITY;
        double minZ = Double.POSITIVE_INFINITY;
        double maxZ = Double.NEGATIVE_INFINITY;
        List<Integer> refYs = new ArrayList<>();

        if (arena != null) {
            for (int i = 0; i < arena.atkSpawns.size(); i++) {
                ArenaData.SpawnPoint sp = arena.atkSpawns.get(i);
                atkPins.add(new ArenaMapPayload.MapPin(i, sp.name(), sp.x(), sp.y(), sp.z()));
                minX = Math.min(minX, sp.x());
                maxX = Math.max(maxX, sp.x());
                minZ = Math.min(minZ, sp.z());
                maxZ = Math.max(maxZ, sp.z());
                if ("ATK".equals(viewerTeam)) refYs.add(Mth.floor(sp.y()));
            }
            for (int i = 0; i < arena.defSpawns.size(); i++) {
                ArenaData.SpawnPoint sp = arena.defSpawns.get(i);
                defPins.add(new ArenaMapPayload.MapPin(i, sp.name(), sp.x(), sp.y(), sp.z()));
                minX = Math.min(minX, sp.x());
                maxX = Math.max(maxX, sp.x());
                minZ = Math.min(minZ, sp.z());
                maxZ = Math.max(maxZ, sp.z());
                if ("DEF".equals(viewerTeam)) refYs.add(Mth.floor(sp.y()));
            }
            List<ArenaData.PlantSite> mapSites = new ArrayList<>();
            if (MatchManager.usesSitePairs(arena) && arena.hasPlayableSitePairs()) {
                for (ArenaData.SitePair pair : arena.getPlayableSitePairs()) {
                    mapSites.addAll(pair.getSites());
                    for (ArenaData.SpawnPoint sp : pair.defSpawns) {
                        minX = Math.min(minX, sp.x());
                        maxX = Math.max(maxX, sp.x());
                        minZ = Math.min(minZ, sp.z());
                        maxZ = Math.max(maxZ, sp.z());
                        if ("DEF".equals(viewerTeam)) refYs.add(Mth.floor(sp.y()));
                    }
                }
            } else {
                mapSites.addAll(arena.plantSites);
            }
            for (ArenaData.PlantSite site : mapSites) {
                double sx = site.center().getX() + 0.5;
                double sy = site.center().getY();
                double sz = site.center().getZ() + 0.5;
                sitePins.add(new ArenaMapPayload.SitePin(site.name(), sx, sy, sz, site.radius()));
                minX = Math.min(minX, sx - site.radius());
                maxX = Math.max(maxX, sx + site.radius());
                minZ = Math.min(minZ, sz - site.radius());
                maxZ = Math.max(maxZ, sz + site.radius());
                if ("DEF".equals(viewerTeam)) refYs.add(Mth.floor(sy));
            }
        }

        if (!Double.isFinite(minX)) {
            minX = viewer.getX() - 20.0;
            maxX = viewer.getX() + 20.0;
            minZ = viewer.getZ() - 20.0;
            maxZ = viewer.getZ() + 20.0;
            refYs.add(Mth.floor(viewer.getY()));
        }

        if (refYs.isEmpty()) {
            for (ArenaMapPayload.MapPin p : defPins) refYs.add(Mth.floor(p.y()));
            for (ArenaMapPayload.MapPin p : atkPins) refYs.add(Mth.floor(p.y()));
            for (ArenaMapPayload.SitePin s : sitePins) refYs.add(Mth.floor(s.y()));
            if (refYs.isEmpty()) refYs.add(Mth.floor(viewer.getY()));
        }

        Collections.sort(refYs);
        int defaultSliceY = refYs.get(refYs.size() / 2);
        int sliceY = requestedSliceY != null ? requestedSliceY : defaultSliceY;

        boolean sliceMode;
        if ("TOP".equalsIgnoreCase(requestedMode)) {
            sliceMode = false;
        } else if ("SLICE".equalsIgnoreCase(requestedMode)) {
            sliceMode = true;
        } else {
            List<ArenaMapPayload.MapPin> focusPins = "DEF".equals(viewerTeam) && !defPins.isEmpty()
                    ? defPins
                    : (!atkPins.isEmpty() ? atkPins : defPins);
            int indoorCount = 0;
            for (ArenaMapPayload.MapPin p : focusPins) {
                if (hasRoofAbove(level, BlockPos.containing(p.x(), p.y() + 2.0, p.z()))) {
                    indoorCount++;
                }
            }
            sliceMode = !focusPins.isEmpty() && indoorCount * 2 >= focusPins.size();
        }

        double rawW = Math.max(1.0, maxX - minX);
        double rawH = Math.max(1.0, maxZ - minZ);
        double pad = Math.max(14.0, Math.max(rawW, rawH) * 0.22);
        double span = Mth.clamp(Math.max(rawW, rawH) + pad * 2.0, 32.0, 168.0);
        double cx = (minX + maxX) * 0.5;
        double cz = (minZ + maxZ) * 0.5;
        double boxMinX = cx - span * 0.5;
        double boxMinZ = cz - span * 0.5;

        byte[] rgb565 = new byte[GRID_SIZE * GRID_SIZE * 2];
        int[] topHeights = sliceMode ? null : new int[GRID_SIZE * GRID_SIZE];
        BlockPos.MutableBlockPos mpos = new BlockPos.MutableBlockPos();

        for (int gz = 0; gz < GRID_SIZE; gz++) {
            double wzDouble = boxMinZ + ((gz + 0.5) / GRID_SIZE) * span;
            int wz = Mth.floor(wzDouble);

            for (int gx = 0; gx < GRID_SIZE; gx++) {
                double wxDouble = boxMinX + ((gx + 0.5) / GRID_SIZE) * span;
                int wx = Mth.floor(wxDouble);

                int idx = gz * GRID_SIZE + gx;
                int rgb;
                if (!level.isLoaded(mpos.set(wx, sliceY, wz))) {
                    rgb = 0x0C1219;
                } else if (sliceMode) {
                    rgb = sampleInteriorSlice(level, mpos, wx, sliceY, wz);
                } else {
                    int topY = findTopSolidY(level, mpos, wx, wz);
                    topHeights[idx] = topY;
                    int prevY = gz > 0 ? topHeights[(gz - 1) * GRID_SIZE + gx] : topY;
                    rgb = sampleAerialColumn(level, mpos, wx, topY, wz, prevY);
                }

                int packed = packRgb565(rgb);
                rgb565[idx * 2] = (byte) ((packed >> 8) & 0xFF);
                rgb565[idx * 2 + 1] = (byte) (packed & 0xFF);
            }
        }

        // During active matches, hide the opposing team's spawn pins from non-admins so spawns stay secret
        boolean hideEnemySpawns = MatchManager.isMatchRunning() && !viewer.hasPermissions(2);
        List<ArenaMapPayload.MapPin> visibleAtk = (hideEnemySpawns && "DEF".equals(viewerTeam)) ? List.of() : atkPins;
        List<ArenaMapPayload.MapPin> visibleDef = (hideEnemySpawns && "ATK".equals(viewerTeam)) ? List.of() : defPins;

        return new ArenaMapPayload(
                arena != null ? arena.name : "",
                GRID_SIZE,
                boxMinX,
                boxMinZ,
                span,
                sliceMode,
                sliceY,
                rgb565,
                visibleAtk,
                visibleDef,
                sitePins
        );
    }

    private static boolean hasRoofAbove(ServerLevel level, BlockPos pos) {
        if (!level.isLoaded(pos)) return false;
        BlockPos.MutableBlockPos m = pos.mutable();
        int maxY = Math.min(level.getMaxBuildHeight() - 1, pos.getY() + 20);
        for (int y = pos.getY(); y <= maxY; y++) {
            m.setY(y);
            BlockState st = level.getBlockState(m);
            if (!st.isAir() && !st.getCollisionShape(level, m).isEmpty()) {
                return true;
            }
        }
        return false;
    }

    private static int findTopSolidY(ServerLevel level, BlockPos.MutableBlockPos mpos, int wx, int wz) {
        int y = level.getHeight(Heightmap.Types.WORLD_SURFACE, wx, wz) - 1;
        int minY = level.getMinBuildHeight();
        for (int steps = 0; steps < 24 && y >= minY; steps++, y--) {
            mpos.set(wx, y, wz);
            BlockState st = level.getBlockState(mpos);
            if (st.isAir()) continue;
            if (st.getMapColor(level, mpos) == MapColor.NONE) continue;
            return y;
        }
        return Math.max(minY, y);
    }

    private static int sampleAerialColumn(
            ServerLevel level,
            BlockPos.MutableBlockPos mpos,
            int wx,
            int topY,
            int wz,
            int northY
    ) {
        mpos.set(wx, topY, wz);
        BlockState st = level.getBlockState(mpos);
        int base = getBlockRgb(level, mpos, st);
        float shade = topY > northY ? 1.14f : (topY < northY ? 0.84f : 1.0f);
        return scaleRgb(base, shade);
    }

    private static int sampleInteriorSlice(ServerLevel level, BlockPos.MutableBlockPos mpos, int wx, int sliceY, int wz) {
        mpos.set(wx, sliceY + 1, wz);
        BlockState wall = level.getBlockState(mpos);
        if (!wall.isAir()) {
            if (wall.getBlock() instanceof DoorBlock || BarricadeData.get(level).isBarricade(mpos)) {
                return 0xC88A3B;
            }
            if (wall.getBlock() instanceof StainedGlassBlock || wall.getBlock() instanceof StainedGlassPaneBlock
                    || wall.getBlock() instanceof TransparentBlock || MiraData.get(level).isMiraBlock(mpos)) {
                return 0x4CAED6;
            }
            if (!wall.getCollisionShape(level, mpos).isEmpty()) {
                int raw = getBlockRgb(level, mpos, wall);
                return blendRgb(raw, 0x9BB2C8, 0.45f);
            }
        }

        int minScan = Math.max(level.getMinBuildHeight(), sliceY - 6);
        for (int y = sliceY; y >= minScan; y--) {
            mpos.set(wx, y, wz);
            BlockState floor = level.getBlockState(mpos);
            if (floor.isAir() || floor.getCollisionShape(level, mpos).isEmpty()) continue;
            int raw = getBlockRgb(level, mpos, floor);
            int drop = sliceY - y;
            float shade = Math.max(0.45f, 0.82f - drop * 0.08f);
            return scaleRgb(raw, shade);
        }

        int topY = findTopSolidY(level, mpos, wx, wz);
        mpos.set(wx, topY, wz);
        int raw = getBlockRgb(level, mpos, level.getBlockState(mpos));
        return blendRgb(scaleRgb(raw, 0.52f), 0x101B28, 0.35f);
    }

    private static int getBlockRgb(ServerLevel level, BlockPos pos, BlockState st) {
        int col = st.getMapColor(level, pos).col;
        if (col != 0) return col;
        if (BuiltInRegistries.BLOCK.getKey(st.getBlock()).getNamespace().equals("chiselsandbits")) {
            return 0x6E7C8A;
        }
        return 0x26313E;
    }

    private static int scaleRgb(int rgb, float mult) {
        int r = Mth.clamp(Math.round(((rgb >> 16) & 0xFF) * mult), 0, 255);
        int g = Mth.clamp(Math.round(((rgb >> 8) & 0xFF) * mult), 0, 255);
        int b = Mth.clamp(Math.round((rgb & 0xFF) * mult), 0, 255);
        return (r << 16) | (g << 8) | b;
    }

    private static int blendRgb(int a, int b, float t) {
        int ar = (a >> 16) & 0xFF, ag = (a >> 8) & 0xFF, ab = a & 0xFF;
        int br = (b >> 16) & 0xFF, bg = (b >> 8) & 0xFF, bb = b & 0xFF;
        int r = Mth.clamp(Math.round(ar + (br - ar) * t), 0, 255);
        int g = Mth.clamp(Math.round(ag + (bg - ag) * t), 0, 255);
        int bl = Mth.clamp(Math.round(ab + (bb - ab) * t), 0, 255);
        return (r << 16) | (g << 8) | bl;
    }

    private static int packRgb565(int rgb) {
        int r = (rgb >> 16) & 0xFF;
        int g = (rgb >> 8) & 0xFF;
        int b = rgb & 0xFF;
        return ((r >> 3) << 11) | ((g >> 2) << 5) | (b >> 3);
    }
}
