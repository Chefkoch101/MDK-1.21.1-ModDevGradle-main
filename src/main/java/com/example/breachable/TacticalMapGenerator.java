package com.example.breachable;

import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.level.levelgen.FlatLevelSource;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * Procedural SCP:CB-grid inspired Tactical Siege Map Generator for Breachable.
 *
 * Grid geometry:
 * - Square map of {@code side x side} room chunks (default 5, configurable 3..15).
 * - Each room chunk is {@code 9x9x5} blocks (CELL_SIZE = 9, FLOOR_HEIGHT = 5).
 * - Vertical floors configurable 1..8 (default 2 floors).
 * - Generates SCP:CB-style room topology (ROOM1, ROOM2, ROOM2C, ROOM3, ROOM4) with tactical loops,
 *   color-coded multi-floor stairwells, breachable soft walls (#minecraft:planks), destructible 2x2 hatches,
 *   rappelable exterior facades with breakable windows, exterior ATK cover perimeter, glass observation lobby,
 *   and automatically registers Bomb Sites A & B + ATK/DEF/Lobby spawns in ArenaData.
 */
public final class TacticalMapGenerator {
    private static final Logger LOGGER = LogUtils.getLogger();

    public static final int CELL_SIZE = 9;
    public static final int FLOOR_HEIGHT = 5;
    public static final int EXTERIOR_MARGIN = 12;

    public static final int DEFAULT_SIDE = 5;
    public static final int DEFAULT_FLOORS = 2;
    public static final int MIN_SIDE = 3;
    public static final int MAX_SIDE = 64;
    public static final int MIN_FLOORS = 1;
    public static final int MAX_FLOORS = 32;

    // Direction bitmasks for SCP:CB room-cell topology
    private static final int DIR_N = 1;
    private static final int DIR_E = 2;
    private static final int DIR_S = 4;
    private static final int DIR_W = 8;

    private static final int FLAG_FAST = Block.UPDATE_CLIENTS;
    private static final int FLAG_SHAPE = Block.UPDATE_ALL;

    private record Bounds(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {}
    private static final Map<String, Bounds> LAST_GEN_BOUNDS = new HashMap<>();

    public enum Theme {
        OFFICE("office"),
        FACILITY("facility"),
        WAREHOUSE("warehouse");

        public final String id;

        Theme(String id) {
            this.id = id;
        }

        public static Theme parse(@Nullable String raw) {
            if (raw == null || raw.isEmpty()) return OFFICE;
            return switch (raw.trim().toLowerCase(Locale.ROOT)) {
                case "facility", "scp", "lab", "bunker" -> FACILITY;
                case "warehouse", "industrial", "lager", "factory" -> WAREHOUSE;
                default -> OFFICE;
            };
        }

        public static List<String> names() {
            return List.of("office", "facility", "warehouse");
        }
    }

    private enum RoomRole {
        NORMAL,
        STAIRWELL,
        SITE_A,
        SITE_B,
        SERVER,
        STORAGE,
        CONFERENCE
    }

    private record Palette(
            BlockState extWall,
            BlockState extAccent,
            BlockState pillar,
            BlockState floor,
            BlockState floorAlt,
            BlockState hardWall,
            BlockState hardTrim,
            BlockState softWall,
            BlockState hatchPlanks,
            BlockState ceiling,
            BlockState ceilingLight,
            BlockState roofSurface,
            BlockState windowGlass,
            BlockState windowFrame,
            BlockState stairBlock,
            BlockState deskSlab,
            BlockState coverBlock,
            BlockState coverCrate
    ) {}

    public record GenerationResult(
            String arenaName,
            int side,
            int floors,
            Theme theme,
            long seed,
            int siteFloor,
            ArenaData.SpawnPoint lobbySpawn,
            int atkSpawnCount,
            int defSpawnCount,
            int softWallCount,
            int hatchCount
    ) {}

    private TacticalMapGenerator() {}

    /**
     * Auto-generates an initial 5x2 tactical arena on first load of a brand-new
     * "Breachable Tactical Arena" flat world preset (never touches normal or pre-built worlds).
     */
    public static void onServerStarted(ServerStartedEvent event) {
        ServerLevel overworld = event.getServer().getLevel(Level.OVERWORLD);
        if (overworld == null) return;
        if (!(overworld.getChunkSource().getGenerator() instanceof FlatLevelSource)) return;

        ArenaData data = ArenaData.get(overworld);
        if (!data.getArenas().isEmpty()) return;

        // Verify signature layers of data/breachable/worldgen/world_preset/tactical_arena.json
        boolean isTacticalPreset = overworld.getBlockState(new BlockPos(0, -64, 0)).is(Blocks.BEDROCK)
                && overworld.getBlockState(new BlockPos(0, 60, 0)).is(Blocks.DEEPSLATE)
                && overworld.getBlockState(new BlockPos(0, 63, 0)).is(Blocks.GRAY_CONCRETE);
        if (!isTacticalPreset) return;

        long seed = overworld.getSeed();
        GenerationResult res = generateAt(overworld, new BlockPos(0, 64, 0), DEFAULT_SIDE, DEFAULT_FLOORS, Theme.OFFICE, seed, null);
        BlockPos lobbyPos = BlockPos.containing(res.lobbySpawn().x(), res.lobbySpawn().y(), res.lobbySpawn().z());
        overworld.setDefaultSpawnPos(lobbyPos, res.lobbySpawn().yaw());
        LOGGER.info("[Breachable] Auto-generated initial {}x{} ({} floors, theme={}) Tactical Arena '{}' (seed={})",
                res.side(), res.side(), res.floors(), res.theme().id, res.arenaName(), res.seed());
    }

    public static long parseSeed(@Nullable String rawSeed) {
        if (rawSeed == null || rawSeed.trim().isEmpty()) {
            return new Random().nextLong() & 0x7FFFFFFFL;
        }
        String s = rawSeed.trim();
        try {
            return Long.parseLong(s);
        } catch (NumberFormatException ignored) {
            return s.hashCode();
        }
    }

    public static GenerationResult generateAroundPlayer(
            ServerLevel level,
            ServerPlayer player,
            int side,
            int floors,
            Theme theme,
            long seed
    ) {
        // Snap baseY cleanly to solid ground beneath player if flying up to 28 blocks above ground
        int baseY = player.getBlockY();
        int minY = level.getMinBuildHeight() + 4;
        for (int dy = 0; dy <= 28; dy++) {
            BlockPos check = new BlockPos(player.getBlockX(), player.getBlockY() - dy, player.getBlockZ());
            if (check.getY() <= minY) break;
            BlockState below = level.getBlockState(check.below());
            if (!below.isAir() && !below.is(Blocks.TINTED_GLASS) && !below.is(Blocks.LIGHT_GRAY_STAINED_GLASS)) {
                baseY = check.getY();
                break;
            }
        }
        int maxBase = level.getMaxBuildHeight() - (floors * FLOOR_HEIGHT + 16);
        baseY = Math.max(minY, Math.min(baseY, maxBase));

        BlockPos center = new BlockPos(player.getBlockX(), baseY, player.getBlockZ());
        return generateAt(level, center, side, floors, theme, seed, player);
    }

    public static GenerationResult generateAt(
            ServerLevel level,
            BlockPos centerPos,
            int rawSide,
            int rawFloors,
            Theme theme,
            long seed,
            @Nullable ServerPlayer initiator
    ) {
        int side = Math.max(MIN_SIDE, Math.min(MAX_SIDE, rawSide));
        int floors = Math.max(MIN_FLOORS, Math.min(MAX_FLOORS, rawFloors));
        Random rng = new Random(seed);
        Palette pal = paletteFor(theme);

        // Stop any running match cleanly before rewriting terrain
        if (MatchManager.isMatchRunning()) {
            MatchManager.stopMatch(level, Component.translatable("cmd.breachable.match_stopped"));
        }
        ResetData.clearAllModData(level);
        ResetData.get(level).clearTrackedOnly();

        int buildSpan = side * CELL_SIZE + 1;
        int originX = centerPos.getX() - buildSpan / 2;
        int originZ = centerPos.getZ() - buildSpan / 2;
        int baseY = centerPos.getY();
        int roofY = baseY + floors * FLOOR_HEIGHT;
        int lobbyY = roofY + 9;

        int minX = originX - EXTERIOR_MARGIN;
        int maxX = originX + buildSpan - 1 + EXTERIOR_MARGIN;
        int minZ = originZ - EXTERIOR_MARGIN;
        int maxZ = originZ + buildSpan - 1 + EXTERIOR_MARGIN;
        int clearTopY = Math.min(level.getMaxBuildHeight() - 2, lobbyY + 7);

        // Erase previous generated map in this dimension if re-generating near the same spot
        String dimKey = level.dimension().location().toString();
        Bounds prev = LAST_GEN_BOUNDS.get(dimKey);
        if (prev != null) {
            boolean overlaps = prev.maxX >= minX - 16 && prev.minX <= maxX + 16
                    && prev.maxZ >= minZ - 16 && prev.minZ <= maxZ + 16;
            if (overlaps) {
                clearVolumeToAir(level, prev.minX, Math.min(prev.minY, baseY), prev.minZ, prev.maxX, prev.maxY, prev.maxZ);
            }
        }
        LAST_GEN_BOUNDS.put(dimKey, new Bounds(minX, baseY, minZ, maxX, clearTopY, maxZ));

        // ---------------------------------------------------------------------
        // STEP 1: Clear build space & lay solid asphalt exterior foundation
        // ---------------------------------------------------------------------
        clearVolumeToAir(level, minX, baseY, minZ, maxX, clearTopY, maxZ);
        buildExteriorGroundAndPerimeter(level, originX, originZ, baseY, buildSpan, minX, maxX, minZ, maxZ, pal);

        // ---------------------------------------------------------------------
        // STEP 2: Plan SCP:CB-style cell topology across all floors
        // ---------------------------------------------------------------------
        int[][][] doors = new int[floors][side][side];
        RoomRole[][][] roles = new RoomRole[floors][side][side];
        for (int f = 0; f < floors; f++) {
            for (int x = 0; x < side; x++) {
                for (int z = 0; z < side; z++) {
                    roles[f][x][z] = RoomRole.NORMAL;
                }
            }
        }

        // 2a. Pick stairwell columns (color-coded Red / Blue / Yellow / Green)
        List<int[]> stairCoords = new ArrayList<>();
        Map<Long, BlockState> stairAccentMap = new HashMap<>();
        BlockState[] stairColors = {
                Blocks.RED_CONCRETE.defaultBlockState(),
                Blocks.BLUE_CONCRETE.defaultBlockState(),
                Blocks.YELLOW_CONCRETE.defaultBlockState(),
                Blocks.GREEN_CONCRETE.defaultBlockState()
        };
        if (floors >= 2) {
            int desiredStairs = Math.max(2, Math.min(4, side / 3 + 1));
            int[][] quadrants = {
                    {0, 0},
                    {side - 1, side - 1},
                    {side - 1, 0},
                    {0, side - 1}
            };
            for (int i = 0; i < desiredStairs; i++) {
                int qx = quadrants[i][0];
                int qz = quadrants[i][1];
                // Keep stairwell 1 cell away from edge on bigger maps if possible for better rotations
                if (side >= 5) {
                    qx = (qx == 0) ? (rng.nextBoolean() ? 0 : 1) : (rng.nextBoolean() ? side - 1 : side - 2);
                    qz = (qz == 0) ? (rng.nextBoolean() ? 0 : 1) : (rng.nextBoolean() ? side - 1 : side - 2);
                }
                final int fx = qx, fz = qz;
                boolean duplicate = stairCoords.stream().anyMatch(c -> c[0] == fx && c[1] == fz);
                if (!duplicate) {
                    stairCoords.add(new int[]{qx, qz});
                    stairAccentMap.put(packCell(qx, qz), stairColors[i % stairColors.length]);
                    for (int f = 0; f < floors; f++) {
                        roles[f][qx][qz] = RoomRole.STAIRWELL;
                    }
                }
            }
        }

        // 2b. Carve connected SCP:CB room graph + tactical loops on each floor
        for (int f = 0; f < floors; f++) {
            carveFloorTopology(doors[f], side, rng);
            // Keep West wall of stairwells solid so the straight stair flight at lx=1..2 never collides with a door
            for (int[] sc : stairCoords) {
                int sx = sc[0], sz = sc[1];
                if (sx > 0 && (doors[f][sx][sz] & DIR_W) != 0) {
                    doors[f][sx][sz] &= ~DIR_W;
                    doors[f][sx - 1][sz] &= ~DIR_E;
                }
                // Guarantee stairwell has at least one doorway out (East, South, or North)
                if ((doors[f][sx][sz] & (DIR_E | DIR_S | DIR_N)) == 0) {
                    if (sx + 1 < side) {
                        doors[f][sx][sz] |= DIR_E;
                        doors[f][sx + 1][sz] |= DIR_W;
                    } else if (sz + 1 < side) {
                        doors[f][sx][sz] |= DIR_S;
                        doors[f][sx][sz + 1] |= DIR_N;
                    } else if (sz - 1 >= 0) {
                        doors[f][sx][sz] |= DIR_N;
                        doors[f][sx][sz - 1] |= DIR_S;
                    }
                }
            }
        }

        // 2c. Pick two adjacent non-stairwell rooms as Bomb Site A & Bomb Site B
        int siteFloor = (floors >= 2) ? (rng.nextBoolean() ? 0 : 1) : 0;
        int[] siteA = null;
        int[] siteB = null;
        List<int[]> pairCandidates = new ArrayList<>();
        for (int x = 0; x < side; x++) {
            for (int z = 0; z < side; z++) {
                if (roles[siteFloor][x][z] != RoomRole.NORMAL) continue;
                if (x + 1 < side && roles[siteFloor][x + 1][z] == RoomRole.NORMAL) {
                    pairCandidates.add(new int[]{x, z, x + 1, z});
                }
                if (z + 1 < side && roles[siteFloor][x][z + 1] == RoomRole.NORMAL) {
                    pairCandidates.add(new int[]{x, z, x, z + 1});
                }
            }
        }
        // Prefer interior pairs closer to center for balanced rotations
        double centerCell = (side - 1) / 2.0;
        Collections.shuffle(pairCandidates, rng);
        pairCandidates.sort((a, b) -> {
            double da = Math.hypot(a[0] - centerCell, a[1] - centerCell);
            double db = Math.hypot(b[0] - centerCell, b[1] - centerCell);
            return Double.compare(da, db);
        });
        if (!pairCandidates.isEmpty()) {
            int pickIdx = rng.nextInt(Math.min(4, pairCandidates.size()));
            int[] pair = pairCandidates.get(pickIdx);
            siteA = new int[]{pair[0], pair[1]};
            siteB = new int[]{pair[2], pair[3]};
            roles[siteFloor][siteA[0]][siteA[1]] = RoomRole.SITE_A;
            roles[siteFloor][siteB[0]][siteB[1]] = RoomRole.SITE_B;

            // Remove direct open doorway between A and B so the dividing wall becomes a classic Siege Soft Rotation Wall!
            if (siteB[0] == siteA[0] + 1) {
                doors[siteFloor][siteA[0]][siteA[1]] &= ~DIR_E;
                doors[siteFloor][siteB[0]][siteB[1]] &= ~DIR_W;
            } else if (siteB[1] == siteA[1] + 1) {
                doors[siteFloor][siteA[0]][siteA[1]] &= ~DIR_S;
                doors[siteFloor][siteB[0]][siteB[1]] &= ~DIR_N;
            }
        } else {
            siteA = new int[]{0, 0};
            siteB = new int[]{Math.min(1, side - 1), 0};
            roles[siteFloor][siteA[0]][siteA[1]] = RoomRole.SITE_A;
            roles[siteFloor][siteB[0]][siteB[1]] = RoomRole.SITE_B;
        }

        // 2d. Assign flavor roles to remaining rooms based on SCP:CB doorway count
        for (int f = 0; f < floors; f++) {
            for (int x = 0; x < side; x++) {
                for (int z = 0; z < side; z++) {
                    if (roles[f][x][z] != RoomRole.NORMAL) continue;
                    int deg = Integer.bitCount(doors[f][x][z]);
                    if (deg == 1) {
                        // ROOM1 dead-end: Server / Security / Storage room
                        roles[f][x][z] = rng.nextBoolean() ? RoomRole.SERVER : RoomRole.STORAGE;
                    } else if (deg == 2 && rng.nextFloat() < 0.35f) {
                        roles[f][x][z] = RoomRole.STORAGE;
                    } else if (deg >= 3 && rng.nextFloat() < 0.45f) {
                        roles[f][x][z] = RoomRole.CONFERENCE;
                    }
                }
            }
        }

        // ---------------------------------------------------------------------
        // STEP 3: Build Floors, Ceilings, Soft/Hard Interior Walls & Exterior
        // ---------------------------------------------------------------------
        int softWallCount = 0;
        int hatchCount = 0;

        for (int f = 0; f < floors; f++) {
            int fy = baseY + f * FLOOR_HEIGHT;

            // Floor slab across building footprint
            for (int bx = 0; bx < buildSpan; bx++) {
                for (int bz = 0; bz < buildSpan; bz++) {
                    boolean checker = ((bx + bz) % 4 == 0);
                    BlockState slab = checker ? pal.floorAlt : pal.floor;
                    setFast(level, originX + bx, fy, originZ + bz, slab);
                }
            }

            // Corner structural pillars at every grid intersection
            for (int gx = 0; gx <= side; gx++) {
                for (int gz = 0; gz <= side; gz++) {
                    int px = originX + gx * CELL_SIZE;
                    int pz = originZ + gz * CELL_SIZE;
                    for (int ly = 1; ly < FLOOR_HEIGHT; ly++) {
                        setFast(level, px, fy + ly, pz, pal.pillar);
                    }
                }
            }

            // Horizontal (North-South facing) wall segments: z = gz * CELL_SIZE, x in [cx*9+1 .. cx*9+8]
            for (int gz = 0; gz <= side; gz++) {
                int wz = originZ + gz * CELL_SIZE;
                for (int cx = 0; cx < side; cx++) {
                    int wxStart = originX + cx * CELL_SIZE + 1;
                    boolean isExterior = (gz == 0 || gz == side);
                    if (isExterior) {
                        int adjZ = (gz == 0) ? 0 : (side - 1);
                        boolean hasGroundDoor = (f == 0) && (roles[f][cx][adjZ] != RoomRole.STAIRWELL)
                                && ((cx == side / 2) || (side >= 6 && (cx == 1 || cx == side - 2)));
                        boolean hasWindow = !hasGroundDoor && (roles[f][cx][adjZ] != RoomRole.STAIRWELL)
                                && ((cx + f) % 2 == 0 || side <= 4);
                        buildExteriorWallX(level, wxStart, fy, wz, pal, hasGroundDoor, hasWindow);
                    } else {
                        boolean hasDoor = (doors[f][cx][gz - 1] & DIR_S) != 0;
                        RoomRole rNorth = roles[f][cx][gz - 1];
                        RoomRole rSouth = roles[f][cx][gz];
                        boolean siteDivider = (rNorth == RoomRole.SITE_A && rSouth == RoomRole.SITE_B)
                                || (rNorth == RoomRole.SITE_B && rSouth == RoomRole.SITE_A);
                        boolean touchesStairs = (rNorth == RoomRole.STAIRWELL || rSouth == RoomRole.STAIRWELL);
                        boolean isSoft = !hasDoor && (siteDivider || (!touchesStairs && rng.nextFloat() < 0.72f));
                        if (isSoft) softWallCount++;
                        buildInteriorWallX(level, wxStart, fy, wz, pal, hasDoor, isSoft);
                    }
                }
            }

            // Vertical (East-West facing) wall segments: x = gx * CELL_SIZE, z in [cz*9+1 .. cz*9+8]
            for (int gx = 0; gx <= side; gx++) {
                int wx = originX + gx * CELL_SIZE;
                for (int cz = 0; cz < side; cz++) {
                    int wzStart = originZ + cz * CELL_SIZE + 1;
                    boolean isExterior = (gx == 0 || gx == side);
                    if (isExterior) {
                        int adjX = (gx == 0) ? 0 : (side - 1);
                        boolean hasGroundDoor = (f == 0) && (roles[f][adjX][cz] != RoomRole.STAIRWELL)
                                && ((cz == side / 2) || (side >= 6 && (cz == 1 || cz == side - 2)));
                        boolean hasWindow = !hasGroundDoor && (roles[f][adjX][cz] != RoomRole.STAIRWELL)
                                && ((cz + f) % 2 == 1 || side <= 4);
                        buildExteriorWallZ(level, wx, fy, wzStart, pal, hasGroundDoor, hasWindow);
                    } else {
                        boolean hasDoor = (doors[f][gx - 1][cz] & DIR_E) != 0;
                        RoomRole rWest = roles[f][gx - 1][cz];
                        RoomRole rEast = roles[f][gx][cz];
                        boolean siteDivider = (rWest == RoomRole.SITE_A && rEast == RoomRole.SITE_B)
                                || (rWest == RoomRole.SITE_B && rEast == RoomRole.SITE_A);
                        boolean touchesStairs = (rWest == RoomRole.STAIRWELL || rEast == RoomRole.STAIRWELL);
                        boolean isSoft = !hasDoor && (siteDivider || (!touchesStairs && rng.nextFloat() < 0.72f));
                        if (isSoft) softWallCount++;
                        buildInteriorWallZ(level, wx, fy, wzStart, pal, hasDoor, isSoft);
                    }
                }
            }

            // Furnish every room cell on this floor
            for (int cx = 0; cx < side; cx++) {
                for (int cz = 0; cz < side; cz++) {
                    int rx = originX + cx * CELL_SIZE;
                    int rz = originZ + cz * CELL_SIZE;
                    RoomRole role = roles[f][cx][cz];
                    if (role == RoomRole.STAIRWELL) {
                        BlockState accent = stairAccentMap.getOrDefault(packCell(cx, cz), Blocks.RED_CONCRETE.defaultBlockState());
                        buildStairwellLevel(level, rx, fy, rz, f < floors - 1, f > 0, pal, accent);
                    } else {
                        furnishRoom(level, rx, fy, rz, role, doors[f][cx][cz], pal, theme, rng);
                    }
                }
            }

            // Destructible 2x2 floor hatches on upper floors (f >= 1)
            if (f >= 1) {
                for (int cx = 0; cx < side; cx++) {
                    for (int cz = 0; cz < side; cz++) {
                        if (roles[f][cx][cz] == RoomRole.STAIRWELL || roles[f - 1][cx][cz] == RoomRole.STAIRWELL) continue;
                        boolean aboveSite = (roles[f - 1][cx][cz] == RoomRole.SITE_A || roles[f - 1][cx][cz] == RoomRole.SITE_B);
                        if (aboveSite || rng.nextFloat() < 0.30f) {
                            int hx = originX + cx * CELL_SIZE + 4;
                            int hz = originZ + cz * CELL_SIZE + 4;
                            buildSoftHatch(level, hx, fy, hz, pal);
                            hatchCount++;
                        }
                    }
                }
            }
        }

        // ---------------------------------------------------------------------
        // STEP 4: Roof slab, parapet, AC cover, ceiling lights & rooftop hatches
        // ---------------------------------------------------------------------
        for (int bx = 0; bx < buildSpan; bx++) {
            for (int bz = 0; bz < buildSpan; bz++) {
                setFast(level, originX + bx, roofY, originZ + bz, pal.roofSurface);
                if (bx == 0 || bx == buildSpan - 1 || bz == 0 || bz == buildSpan - 1) {
                    setFast(level, originX + bx, roofY + 1, originZ + bz, pal.extAccent);
                }
            }
        }
        // Add ceiling lights in every room across every floor (including under roof)
        for (int f = 0; f < floors; f++) {
            int lightY = baseY + (f + 1) * FLOOR_HEIGHT;
            for (int cx = 0; cx < side; cx++) {
                for (int cz = 0; cz < side; cz++) {
                    if (roles[f][cx][cz] == RoomRole.STAIRWELL) continue;
                    int lx = originX + cx * CELL_SIZE + 4;
                    int lz = originZ + cz * CELL_SIZE + 4;
                    // Place lights near corners of ceiling so they never overwrite a center 2x2 hatch
                    setFast(level, lx - 2, lightY, lz - 2, pal.ceilingLight);
                    setFast(level, lx + 2, lightY, lz + 2, pal.ceilingLight);
                }
            }
        }
        // Rooftop skylight hatches + AC rooftop cover
        for (int cx = 0; cx < side; cx++) {
            for (int cz = 0; cz < side; cz++) {
                int rx = originX + cx * CELL_SIZE;
                int rz = originZ + cz * CELL_SIZE;
                if (roles[floors - 1][cx][cz] == RoomRole.STAIRWELL) continue;
                boolean aboveSite = (siteFloor == floors - 1)
                        && (roles[floors - 1][cx][cz] == RoomRole.SITE_A || roles[floors - 1][cx][cz] == RoomRole.SITE_B);
                if (aboveSite || rng.nextFloat() < 0.22f) {
                    buildSoftHatch(level, rx + 4, roofY, rz + 4, pal);
                    hatchCount++;
                } else if (rng.nextFloat() < 0.35f) {
                    // Rooftop HVAC unit cover
                    for (int dx = 3; dx <= 5; dx++) {
                        for (int dz = 3; dz <= 4; dz++) {
                            setFast(level, rx + dx, roofY + 1, rz + dz, Blocks.POLISHED_ANDESITE.defaultBlockState());
                            setFast(level, rx + dx, roofY + 2, rz + dz, Blocks.SMOOTH_STONE_SLAB.defaultBlockState());
                        }
                    }
                }
            }
        }

        // ---------------------------------------------------------------------
        // STEP 5: Glass Observation Lobby Platform above roof center
        // ---------------------------------------------------------------------
        int lobbyCenterX = originX + buildSpan / 2;
        int lobbyCenterZ = originZ + buildSpan / 2;
        buildLobbyPlatform(level, lobbyCenterX, lobbyY, lobbyCenterZ);
        ArenaData.SpawnPoint lobbySpawn = new ArenaData.SpawnPoint(
                "Lobby",
                lobbyCenterX + 0.5,
                lobbyY + 1.0,
                lobbyCenterZ + 0.5,
                0.0f,
                25.0f
        );

        // ---------------------------------------------------------------------
        // STEP 6: Exterior ATK Spawn Cover & Tactical Vehicles (4 compass sides)
        // ---------------------------------------------------------------------
        List<ArenaData.SpawnPoint> atkSpawns = new ArrayList<>();
        int midX = originX + buildSpan / 2;
        int midZ = originZ + buildSpan / 2;

        atkSpawns.add(buildAtkSpawnZone(level, midX, baseY, originZ - 8, Direction.SOUTH, "North_Gate"));
        atkSpawns.add(buildAtkSpawnZone(level, originX + buildSpan + 7, baseY, midZ, Direction.WEST, "East_Lot"));
        atkSpawns.add(buildAtkSpawnZone(level, midX, baseY, originZ + buildSpan + 7, Direction.NORTH, "South_Street"));
        atkSpawns.add(buildAtkSpawnZone(level, originX - 8, baseY, midZ, Direction.EAST, "West_Alley"));

        // ---------------------------------------------------------------------
        // STEP 7: Register Arena, Bomb Sites A/B & DEF Spawns in ArenaData
        // ---------------------------------------------------------------------
        int siteY = baseY + siteFloor * FLOOR_HEIGHT + 1;
        BlockPos siteACenter = new BlockPos(originX + siteA[0] * CELL_SIZE + 4, siteY, originZ + siteA[1] * CELL_SIZE + 4);
        BlockPos siteBCenter = new BlockPos(originX + siteB[0] * CELL_SIZE + 4, siteY, originZ + siteB[1] * CELL_SIZE + 4);

        List<ArenaData.SpawnPoint> defSpawns = new ArrayList<>();
        defSpawns.add(makeSafeSpawn(level, "Site_A_1", originX + siteA[0] * CELL_SIZE + 2, siteY, originZ + siteA[1] * CELL_SIZE + 2, 0f));
        defSpawns.add(makeSafeSpawn(level, "Site_A_2", originX + siteA[0] * CELL_SIZE + 7, siteY, originZ + siteA[1] * CELL_SIZE + 7, 180f));
        defSpawns.add(makeSafeSpawn(level, "Site_B_1", originX + siteB[0] * CELL_SIZE + 2, siteY, originZ + siteB[1] * CELL_SIZE + 7, 90f));
        defSpawns.add(makeSafeSpawn(level, "Site_B_2", originX + siteB[0] * CELL_SIZE + 7, siteY, originZ + siteB[1] * CELL_SIZE + 2, -90f));

        // Add 1 roamer spawn on another floor if multi-story
        if (floors >= 2) {
            int roamFloor = (siteFloor == 0) ? 1 : 0;
            int roamY = baseY + roamFloor * FLOOR_HEIGHT + 1;
            for (int cx = 0; cx < side; cx++) {
                boolean added = false;
                for (int cz = 0; cz < side; cz++) {
                    if (roles[roamFloor][cx][cz] != RoomRole.STAIRWELL) {
                        defSpawns.add(makeSafeSpawn(level, "Roam_F" + (roamFloor + 1),
                                originX + cx * CELL_SIZE + 2, roamY, originZ + cz * CELL_SIZE + 2, 0f));
                        added = true;
                        break;
                    }
                }
                if (added) break;
            }
        }

        String shortSeed = Long.toHexString(Math.abs(seed) % 0xFFFFL);
        String arenaName = ArenaData.sanitizeId("gen_" + side + "x" + floors + "_" + shortSeed);
        ArenaData data = ArenaData.get(level);
        ArenaData.ArenaConfig arena = data.getOrCreateArena(arenaName);
        arena.gameMode = "BOMB";
        arena.lobbySpawn = lobbySpawn;
        arena.atkSpawns.clear();
        arena.atkSpawns.addAll(atkSpawns);
        arena.defSpawns.clear();
        arena.defSpawns.addAll(defSpawns);
        arena.plantSites.clear();
        arena.plantSites.add(new ArenaData.PlantSite("A", siteACenter, 4.0));
        arena.plantSites.add(new ArenaData.PlantSite("B", siteBCenter, 4.0));
        data.selectArena(arena.name);
        data.markDirty();

        // Teleport initiator onto the observation lobby platform so they see the map right away
        if (initiator != null) {
            initiator.teleportTo(level, lobbySpawn.x(), lobbySpawn.y(), lobbySpawn.z(), lobbySpawn.yaw(), lobbySpawn.pitch());
        }

        MatchManager.broadcastSync(level);

        return new GenerationResult(
                arena.name,
                side,
                floors,
                theme,
                seed,
                siteFloor + 1,
                lobbySpawn,
                atkSpawns.size(),
                defSpawns.size(),
                softWallCount,
                hatchCount
        );
    }

    // =========================================================================
    // SCP:CB ROOM GRAPH GENERATOR (Spanning Tree + Tactical Flank Loops)
    // =========================================================================

    private static void carveFloorTopology(int[][] doors, int side, Random rng) {
        boolean[][] visited = new boolean[side][side];
        List<int[]> frontier = new ArrayList<>();

        int startX = rng.nextInt(side);
        int startZ = rng.nextInt(side);
        visited[startX][startZ] = true;
        addNeighborsToFrontier(startX, startZ, side, visited, frontier);

        int[] dx = {0, 1, 0, -1};
        int[] dz = {-1, 0, 1, 0};
        int[] bit = {DIR_N, DIR_E, DIR_S, DIR_W};
        int[] opp = {DIR_S, DIR_W, DIR_N, DIR_E};

        while (!frontier.isEmpty()) {
            int idx = rng.nextInt(frontier.size());
            int[] cell = frontier.remove(idx);
            int cx = cell[0], cz = cell[1];
            if (visited[cx][cz]) continue;

            List<Integer> visitedDirs = new ArrayList<>();
            for (int d = 0; d < 4; d++) {
                int nx = cx + dx[d], nz = cz + dz[d];
                if (nx >= 0 && nx < side && nz >= 0 && nz < side && visited[nx][nz]) {
                    visitedDirs.add(d);
                }
            }
            if (!visitedDirs.isEmpty()) {
                int d = visitedDirs.get(rng.nextInt(visitedDirs.size()));
                int nx = cx + dx[d], nz = cz + dz[d];
                doors[cx][cz] |= bit[d];
                doors[nx][nz] |= opp[d];
            }
            visited[cx][cz] = true;
            addNeighborsToFrontier(cx, cz, side, visited, frontier);
        }

        // Add tactical loops (~32% of closed interior edges) so rooms have real flank routes
        for (int x = 0; x < side; x++) {
            for (int z = 0; z < side; z++) {
                if (x + 1 < side && (doors[x][z] & DIR_E) == 0 && rng.nextFloat() < 0.32f) {
                    doors[x][z] |= DIR_E;
                    doors[x + 1][z] |= DIR_W;
                }
                if (z + 1 < side && (doors[x][z] & DIR_S) == 0 && rng.nextFloat() < 0.32f) {
                    doors[x][z] |= DIR_S;
                    doors[x][z + 1] |= DIR_N;
                }
            }
        }
    }

    private static void addNeighborsToFrontier(int x, int z, int side, boolean[][] visited, List<int[]> frontier) {
        if (z > 0 && !visited[x][z - 1]) frontier.add(new int[]{x, z - 1});
        if (x + 1 < side && !visited[x + 1][z]) frontier.add(new int[]{x + 1, z});
        if (z + 1 < side && !visited[x][z + 1]) frontier.add(new int[]{x, z + 1});
        if (x > 0 && !visited[x - 1][z]) frontier.add(new int[]{x - 1, z});
    }

    // =========================================================================
    // ARCHITECTURE BUILDERS
    // =========================================================================

    private static void clearVolumeToAir(ServerLevel level, int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
        BlockState air = Blocks.AIR.defaultBlockState();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int y = maxY; y >= minY; y--) {
            for (int x = minX; x <= maxX; x++) {
                for (int z = minZ; z <= maxZ; z++) {
                    pos.set(x, y, z);
                    if (!level.getBlockState(pos).isAir()) {
                        level.setBlock(pos, air, FLAG_FAST);
                    }
                }
            }
        }
    }

    private static void buildExteriorGroundAndPerimeter(
            ServerLevel level,
            int originX, int originZ, int baseY, int buildSpan,
            int minX, int maxX, int minZ, int maxZ,
            Palette pal
    ) {
        BlockState asphalt = Blocks.GRAY_CONCRETE.defaultBlockState();
        BlockState darkAsphalt = Blocks.BLACK_CONCRETE.defaultBlockState();
        BlockState laneYellow = Blocks.YELLOW_CONCRETE.defaultBlockState();
        BlockState sidewalk = Blocks.SMOOTH_STONE.defaultBlockState();
        BlockState subBase = Blocks.DEEPSLATE.defaultBlockState();
        BlockState wallBase = Blocks.STONE_BRICKS.defaultBlockState();
        BlockState wallCap = Blocks.SMOOTH_STONE_SLAB.defaultBlockState();

        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                boolean insideBuilding = x >= originX && x < originX + buildSpan && z >= originZ && z < originZ + buildSpan;
                // Sub-foundation layer so buildings never float over caves/valleys
                setFast(level, x, baseY - 1, z, subBase);
                if (insideBuilding) continue;

                boolean nearBuilding = x >= originX - 2 && x < originX + buildSpan + 2
                        && z >= originZ - 2 && z < originZ + buildSpan + 2;
                boolean roadLine = ((x == originX - 6 || x == originX + buildSpan + 5) && Math.floorMod(z, 6) < 3)
                        || ((z == originZ - 6 || z == originZ + buildSpan + 5) && Math.floorMod(x, 6) < 3);

                BlockState ground = nearBuilding ? sidewalk : (roadLine ? laneYellow : (((x + z) & 3) == 0 ? darkAsphalt : asphalt));
                setFast(level, x, baseY, z, ground);

                // Outer perimeter boundary wall
                if (x == minX || x == maxX || z == minZ || z == maxZ) {
                    setFast(level, x, baseY + 1, z, wallBase);
                    setFast(level, x, baseY + 2, z, pal.extAccent);
                    setFast(level, x, baseY + 3, z, wallCap);
                }
            }
        }
    }

    private static void buildExteriorWallX(
            ServerLevel level, int xStart, int fy, int z, Palette pal, boolean groundDoor, boolean window
    ) {
        for (int dx = 0; dx < CELL_SIZE - 1; dx++) {
            int x = xStart + dx;
            for (int ly = 1; ly < FLOOR_HEIGHT; ly++) {
                if (groundDoor && (dx == 3 || dx == 4) && ly <= 3) {
                    // Breakable wooden barricade door panel
                    setFast(level, x, fy + ly, z, pal.windowFrame);
                } else if (window && dx >= 2 && dx <= 5 && (ly == 2 || ly == 3)) {
                    setFast(level, x, fy + ly, z, pal.windowGlass);
                } else {
                    BlockState mat = (ly == 1) ? pal.extAccent : pal.extWall;
                    setFast(level, x, fy + ly, z, mat);
                }
            }
        }
    }

    private static void buildExteriorWallZ(
            ServerLevel level, int x, int fy, int zStart, Palette pal, boolean groundDoor, boolean window
    ) {
        for (int dz = 0; dz < CELL_SIZE - 1; dz++) {
            int z = zStart + dz;
            for (int ly = 1; ly < FLOOR_HEIGHT; ly++) {
                if (groundDoor && (dz == 3 || dz == 4) && ly <= 3) {
                    setFast(level, x, fy + ly, z, pal.windowFrame);
                } else if (window && dz >= 2 && dz <= 5 && (ly == 2 || ly == 3)) {
                    setFast(level, x, fy + ly, z, pal.windowGlass);
                } else {
                    BlockState mat = (ly == 1) ? pal.extAccent : pal.extWall;
                    setFast(level, x, fy + ly, z, mat);
                }
            }
        }
    }

    private static void buildInteriorWallX(
            ServerLevel level, int xStart, int fy, int z, Palette pal, boolean hasDoor, boolean isSoft
    ) {
        for (int dx = 0; dx < CELL_SIZE - 1; dx++) {
            int x = xStart + dx;
            for (int ly = 1; ly < FLOOR_HEIGHT; ly++) {
                if (hasDoor && dx >= 2 && dx <= 4 && ly <= 3) {
                    continue; // 3-wide x 3-tall tactical doorway
                }
                if (isSoft) {
                    setFast(level, x, fy + ly, z, pal.softWall);
                } else {
                    BlockState mat = (ly == 1) ? pal.hardTrim : pal.hardWall;
                    setFast(level, x, fy + ly, z, mat);
                }
            }
        }
    }

    private static void buildInteriorWallZ(
            ServerLevel level, int x, int fy, int zStart, Palette pal, boolean hasDoor, boolean isSoft
    ) {
        for (int dz = 0; dz < CELL_SIZE - 1; dz++) {
            int z = zStart + dz;
            for (int ly = 1; ly < FLOOR_HEIGHT; ly++) {
                if (hasDoor && dz >= 2 && dz <= 4 && ly <= 3) {
                    continue;
                }
                if (isSoft) {
                    setFast(level, x, fy + ly, z, pal.softWall);
                } else {
                    BlockState mat = (ly == 1) ? pal.hardTrim : pal.hardWall;
                    setFast(level, x, fy + ly, z, mat);
                }
            }
        }
    }

    /**
     * Builds a clean 2-wide, 5-block vertical staircase inside a 9x9 cell (lx=1..2, lz=2..6),
     * color-coded with accent blocks for instant Siege callouts ("Red Stairs", "Blue Stairs").
     */
    private static void buildStairwellLevel(
            ServerLevel level, int rx, int fy, int rz, boolean goesUp, boolean comesFromBelow,
            Palette pal, BlockState colorAccent
    ) {
        // Color-coded callout stripe along the far east/north inner corners
        setFast(level, rx + 8, fy + 1, rz + 1, colorAccent);
        setFast(level, rx + 8, fy + 2, rz + 1, colorAccent);
        setFast(level, rx + 8, fy + 1, rz + 8, colorAccent);
        setFast(level, rx + 8, fy + 2, rz + 8, colorAccent);

        // If stairs climb from below into this floor, carve open the floor slab over the stair flight (lx=1..2, lz=2..6)
        if (comesFromBelow) {
            for (int lx = 1; lx <= 2; lx++) {
                for (int lz = 2; lz <= 6; lz++) {
                    setFast(level, rx + lx, fy, rz + lz, Blocks.AIR.defaultBlockState());
                }
            }
            // Safety guardrail beside stairwell opening on upper floor
            for (int lz = 2; lz <= 6; lz++) {
                setShaped(level, rx + 3, fy + 1, rz + lz, Blocks.IRON_BARS.defaultBlockState());
            }
        }

        if (goesUp) {
            BlockState stairSouth = pal.stairBlock
                    .setValue(StairBlock.FACING, Direction.SOUTH)
                    .setValue(StairBlock.HALF, Half.BOTTOM);
            for (int step = 0; step < FLOOR_HEIGHT; step++) {
                int lz = 2 + step;
                int sy = fy + 1 + step;
                for (int lx = 1; lx <= 2; lx++) {
                    setFast(level, rx + lx, sy, rz + lz, stairSouth);
                    // Solid support blocks beneath steps (except step 0)
                    for (int fillY = fy + 1; fillY < sy; fillY++) {
                        setFast(level, rx + lx, fillY, rz + lz, (fillY == fy + 1) ? colorAccent : pal.hardWall);
                    }
                }
            }
        }
    }

    private static void buildSoftHatch(ServerLevel level, int hx, int y, int hz, Palette pal) {
        // Subtle dark rim around the 2x2 destructible plank hatch
        for (int dx = -1; dx <= 2; dx++) {
            for (int dz = -1; dz <= 2; dz++) {
                boolean inner = dx >= 0 && dx <= 1 && dz >= 0 && dz <= 1;
                if (inner) {
                    setFast(level, hx + dx, y, hz + dz, pal.hatchPlanks);
                } else {
                    setFast(level, hx + dx, y, hz + dz, Blocks.POLISHED_DEEPSLATE.defaultBlockState());
                }
            }
        }
    }

    private static void furnishRoom(
            ServerLevel level, int rx, int fy, int rz, RoomRole role, int doorMask,
            Palette pal, Theme theme, Random rng
    ) {
        switch (role) {
            case SITE_A, SITE_B -> {
                // Distinct bomb objective centerpiece (never blocking doorway lanes at edges)
                BlockState siteColor = (role == RoomRole.SITE_A)
                        ? Blocks.ORANGE_CONCRETE.defaultBlockState()
                        : Blocks.CYAN_CONCRETE.defaultBlockState();
                // Caution ring on floor around center (lx=3..6, lz=3..6)
                for (int lx = 3; lx <= 6; lx++) {
                    for (int lz = 3; lz <= 6; lz++) {
                        boolean edge = lx == 3 || lx == 6 || lz == 3 || lz == 6;
                        if (edge) {
                            setFast(level, rx + lx, fy, rz + lz, ((lx + lz) % 2 == 0) ? siteColor : Blocks.BLACK_CONCRETE.defaultBlockState());
                        }
                    }
                }
                // Tactical Bomb Unit at center (lx=4..5, lz=4..5)
                setFast(level, rx + 4, fy + 1, rz + 4, Blocks.IRON_BLOCK.defaultBlockState());
                setFast(level, rx + 5, fy + 1, rz + 4, Blocks.REDSTONE_BLOCK.defaultBlockState());
                setFast(level, rx + 4, fy + 2, rz + 4, Blocks.ANVIL.defaultBlockState());
                setFast(level, rx + 5, fy + 2, rz + 4, Blocks.REDSTONE_LAMP.defaultBlockState());
                // Waist-high plant cover in two diagonal corners (away from doorways)
                setFast(level, rx + 1, fy + 1, rz + 1, pal.coverCrate);
                setFast(level, rx + 2, fy + 1, rz + 1, pal.deskSlab);
                setFast(level, rx + 8, fy + 1, rz + 8, pal.coverCrate);
                setFast(level, rx + 7, fy + 1, rz + 8, pal.deskSlab);
            }
            case SERVER -> {
                // Parallel tactical server racks with walkable center aisle
                for (int lz = 2; lz <= 7; lz += 2) {
                    setFast(level, rx + 2, fy + 1, rz + lz, Blocks.POLISHED_BLACKSTONE_BRICKS.defaultBlockState());
                    setFast(level, rx + 2, fy + 2, rz + lz, Blocks.OBSERVER.defaultBlockState());
                    setFast(level, rx + 7, fy + 1, rz + lz, Blocks.POLISHED_BLACKSTONE_BRICKS.defaultBlockState());
                    setFast(level, rx + 7, fy + 2, rz + lz, Blocks.OBSERVER.defaultBlockState());
                }
            }
            case STORAGE -> {
                // L-shaped stacked crates / barrels in safe corners (clear doorway lanes)
                setFast(level, rx + 1, fy + 1, rz + 1, pal.coverCrate);
                setFast(level, rx + 1, fy + 2, rz + 1, pal.coverCrate);
                setFast(level, rx + 2, fy + 1, rz + 1, pal.coverBlock);
                setFast(level, rx + 8, fy + 1, rz + 8, pal.coverCrate);
                setFast(level, rx + 8, fy + 2, rz + 8, pal.coverCrate);
                setFast(level, rx + 8, fy + 1, rz + 7, pal.coverBlock);
                if (rng.nextBoolean()) {
                    setFast(level, rx + 4, fy + 1, rz + 4, pal.coverCrate);
                    setFast(level, rx + 5, fy + 1, rz + 4, pal.coverBlock);
                }
            }
            case CONFERENCE -> {
                // Center table (waist-high crouch cover) + corner pillars/screens
                for (int lx = 3; lx <= 6; lx++) {
                    setFast(level, rx + lx, fy + 1, rz + 4, pal.deskSlab);
                    setFast(level, rx + lx, fy + 1, rz + 5, pal.deskSlab);
                }
                setFast(level, rx + 1, fy + 1, rz + 1, pal.coverBlock);
                setFast(level, rx + 8, fy + 1, rz + 8, pal.coverBlock);
            }
            case NORMAL -> {
                int deg = Integer.bitCount(doorMask);
                if (theme == Theme.FACILITY) {
                    // SCP:CB style corridor/chamber corner consoles & cover blocks
                    setFast(level, rx + 1, fy + 1, rz + 1, pal.coverBlock);
                    setFast(level, rx + 8, fy + 1, rz + 8, pal.coverBlock);
                    if (deg <= 2 && rng.nextFloat() < 0.65f) {
                        setFast(level, rx + 4, fy + 1, rz + 4, pal.coverCrate);
                    }
                } else {
                    // Light tactical waist-high cover in 2 corners or off-center
                    if (rng.nextFloat() < 0.7f) {
                        setFast(level, rx + 1, fy + 1, rz + 1, pal.coverCrate);
                        setFast(level, rx + 2, fy + 1, rz + 1, pal.deskSlab);
                    }
                    if (rng.nextFloat() < 0.6f) {
                        setFast(level, rx + 8, fy + 1, rz + 7, pal.coverBlock);
                        setFast(level, rx + 8, fy + 1, rz + 8, pal.coverCrate);
                    }
                }
            }
            default -> {}
        }
    }

    private static void buildLobbyPlatform(ServerLevel level, int cx, int y, int cz) {
        int r = 4;
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                boolean border = Math.abs(dx) == r || Math.abs(dz) == r;
                BlockState floor = border ? Blocks.POLISHED_DEEPSLATE.defaultBlockState() : Blocks.LIGHT_GRAY_STAINED_GLASS.defaultBlockState();
                setFast(level, cx + dx, y, cz + dz, floor);
                if (border) {
                    setShaped(level, cx + dx, y + 1, cz + dz, Blocks.IRON_BARS.defaultBlockState());
                }
            }
        }
        setFast(level, cx - r, y, cz - r, Blocks.SEA_LANTERN.defaultBlockState());
        setFast(level, cx + r, y, cz - r, Blocks.SEA_LANTERN.defaultBlockState());
        setFast(level, cx - r, y, cz + r, Blocks.SEA_LANTERN.defaultBlockState());
        setFast(level, cx + r, y, cz + r, Blocks.SEA_LANTERN.defaultBlockState());
    }

    /** Builds anti-spawnpeek concrete barriers / tactical van cover in front of an ATK spawn point. */
    private static ArenaData.SpawnPoint buildAtkSpawnZone(
            ServerLevel level, int sx, int baseY, int sz, Direction facingBuilding, String name
    ) {
        // Place protective Jersey barrier wall 2 blocks toward the building
        Direction right = facingBuilding.getClockWise();
        BlockPos coverCenter = new BlockPos(sx, baseY + 1, sz).relative(facingBuilding, 2);
        for (int i = -2; i <= 2; i++) {
            BlockPos p = coverCenter.relative(right, i);
            setFast(level, p.getX(), p.getY(), p.getZ(), Blocks.LIGHT_GRAY_CONCRETE.defaultBlockState());
            setFast(level, p.getX(), p.getY() + 1, p.getZ(),
                    (Math.abs(i) <= 1) ? Blocks.GRAY_CONCRETE.defaultBlockState() : Blocks.SMOOTH_STONE_SLAB.defaultBlockState());
        }
        // Subtle blue spawn beacon marker in the asphalt
        setFast(level, sx, baseY, sz, Blocks.BLUE_CONCRETE.defaultBlockState());

        float yaw = facingBuilding.toYRot();
        return new ArenaData.SpawnPoint(name, sx + 0.5, baseY + 1.0, sz + 0.5, yaw, 0.0f);
    }

    private static ArenaData.SpawnPoint makeSafeSpawn(ServerLevel level, String name, int x, int y, int z, float yaw) {
        // Ensure spawn tile is unobstructed
        setFast(level, x, y, z, Blocks.AIR.defaultBlockState());
        setFast(level, x, y + 1, z, Blocks.AIR.defaultBlockState());
        return new ArenaData.SpawnPoint(name, x + 0.5, y, z + 0.5, yaw, 0.0f);
    }

    private static Palette paletteFor(Theme theme) {
        return switch (theme) {
            case FACILITY -> new Palette(
                    Blocks.GRAY_CONCRETE.defaultBlockState(),
                    Blocks.POLISHED_DEEPSLATE.defaultBlockState(),
                    Blocks.DEEPSLATE_BRICKS.defaultBlockState(),
                    Blocks.POLISHED_ANDESITE.defaultBlockState(),
                    Blocks.SMOOTH_STONE.defaultBlockState(),
                    Blocks.LIGHT_GRAY_CONCRETE.defaultBlockState(),
                    Blocks.CYAN_TERRACOTTA.defaultBlockState(),
                    Blocks.BIRCH_PLANKS.defaultBlockState(),
                    Blocks.SPRUCE_PLANKS.defaultBlockState(),
                    Blocks.POLISHED_DEEPSLATE.defaultBlockState(),
                    Blocks.SEA_LANTERN.defaultBlockState(),
                    Blocks.DEEPSLATE_TILES.defaultBlockState(),
                    Blocks.GLASS.defaultBlockState(),
                    Blocks.SPRUCE_PLANKS.defaultBlockState(),
                    Blocks.POLISHED_ANDESITE_STAIRS.defaultBlockState(),
                    Blocks.SMOOTH_STONE_SLAB.defaultBlockState(),
                    Blocks.IRON_BLOCK.defaultBlockState(),
                    Blocks.BARREL.defaultBlockState()
            );
            case WAREHOUSE -> new Palette(
                    Blocks.BRICKS.defaultBlockState(),
                    Blocks.DEEPSLATE_BRICKS.defaultBlockState(),
                    Blocks.POLISHED_DEEPSLATE.defaultBlockState(),
                    Blocks.STONE_BRICKS.defaultBlockState(),
                    Blocks.POLISHED_ANDESITE.defaultBlockState(),
                    Blocks.STONE_BRICKS.defaultBlockState(),
                    Blocks.GRAY_TERRACOTTA.defaultBlockState(),
                    Blocks.SPRUCE_PLANKS.defaultBlockState(),
                    Blocks.OAK_PLANKS.defaultBlockState(),
                    Blocks.DEEPSLATE_BRICKS.defaultBlockState(),
                    Blocks.GLOWSTONE.defaultBlockState(),
                    Blocks.GRAY_CONCRETE.defaultBlockState(),
                    Blocks.GLASS.defaultBlockState(),
                    Blocks.OAK_PLANKS.defaultBlockState(),
                    Blocks.STONE_BRICK_STAIRS.defaultBlockState(),
                    Blocks.SPRUCE_SLAB.defaultBlockState(),
                    Blocks.BARREL.defaultBlockState(),
                    Blocks.OAK_PLANKS.defaultBlockState()
            );
            case OFFICE -> new Palette(
                    Blocks.WHITE_CONCRETE.defaultBlockState(),
                    Blocks.LIGHT_GRAY_CONCRETE.defaultBlockState(),
                    Blocks.POLISHED_ANDESITE.defaultBlockState(),
                    Blocks.SMOOTH_QUARTZ.defaultBlockState(),
                    Blocks.POLISHED_ANDESITE.defaultBlockState(),
                    Blocks.WHITE_CONCRETE.defaultBlockState(),
                    Blocks.GRAY_CONCRETE.defaultBlockState(),
                    Blocks.OAK_PLANKS.defaultBlockState(),
                    Blocks.OAK_PLANKS.defaultBlockState(),
                    Blocks.SMOOTH_QUARTZ.defaultBlockState(),
                    Blocks.SEA_LANTERN.defaultBlockState(),
                    Blocks.LIGHT_GRAY_CONCRETE.defaultBlockState(),
                    Blocks.GLASS.defaultBlockState(),
                    Blocks.OAK_PLANKS.defaultBlockState(),
                    Blocks.QUARTZ_STAIRS.defaultBlockState(),
                    Blocks.DARK_OAK_SLAB.defaultBlockState(),
                    Blocks.BOOKSHELF.defaultBlockState(),
                    Blocks.BARREL.defaultBlockState()
            );
        };
    }

    private static long packCell(int x, int z) {
        return (((long) x) << 32) ^ (z & 0xFFFFFFFFL);
    }

    private static void setFast(ServerLevel level, int x, int y, int z, BlockState state) {
        level.setBlock(new BlockPos(x, y, z), state, FLAG_FAST);
    }

    private static void setShaped(ServerLevel level, int x, int y, int z, BlockState state) {
        level.setBlock(new BlockPos(x, y, z), state, FLAG_SHAPE);
    }
}
