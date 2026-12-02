package com.example.breachable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;

public final class ReinforcementManager {
    private static final int SLAT_HEIGHT_BITS = 4;
    private static final List<ActiveDeployment> ACTIVE_DEPLOYMENTS = new ArrayList<>();
    private record ClientArmorCacheEntry(boolean armored, boolean placedGadget, long expiresMs) {}
    private static final Map<Long, ClientArmorCacheEntry> CLIENT_ARMOR_CACHE = new ConcurrentHashMap<>();

    private record WallPanel(
            Direction frontFace,
            Direction rightDir,
            int originH,
            int minY,
            int maxY,
            int widthBlocks,
            Set<BlockPos> blocks
    ) {}

    private static final class ActiveDeployment {
        final ResourceKey<Level> dimension;
        final int groupId;
        final WallPanel panel;
        final boolean chiselMode;
        final int totalSlats;
        int currentSlat = 0;
        int cooldown = 0;

        ActiveDeployment(ResourceKey<Level> dimension, int groupId, WallPanel panel, boolean chiselMode) {
            this.dimension = dimension;
            this.groupId = groupId;
            this.panel = panel;
            this.chiselMode = chiselMode;
            int heightBlocks = panel.maxY - panel.minY + 1;
            this.totalSlats = chiselMode ? heightBlocks * (16 / SLAT_HEIGHT_BITS) : heightBlocks;
        }
    }

    private ReinforcementManager() {}

    public static BreachConfig.BlockSpec getReinforcementSpec() {
        return new BreachConfig.BlockSpec(
                BreachConfig.REINFORCEMENT_HP.get().floatValue(),
                BreachConfig.REINFORCEMENT_HARDNESS.get().floatValue()
        );
    }

    /**
     * Verifies a block is still reinforced; prunes stale entries if it was manually broken or replaced.
     */
    public static boolean isValidReinforcedBlock(ServerLevel level, BlockPos pos) {
        ReinforcementData data = ReinforcementData.get(level);
        if (!data.isReinforced(pos)) return false;

        BlockState state = level.getBlockState(pos);
        boolean isChiseled = BuiltInRegistries.BLOCK.getKey(state.getBlock()).getNamespace().equals("chiselsandbits");
        if (isChiseled || state.is(Blocks.IRON_BLOCK)) {
            return true;
        }

        // Prune stale entry immediately
        data.removeBlock(pos);
        return false;
    }

    public static boolean tryStartDeployment(
            ServerLevel level,
            Player player,
            BlockPos clickedPos,
            Direction clickedFace,
            ItemStack stack
    ) {
        if (!clickedFace.getAxis().isHorizontal()) return false;

        WallPanel panel = scanWallPanel(level, clickedPos, clickedFace);
        if (panel == null) return false;

        BlockHealthData healthData = BlockHealthData.get(level);
        Map<BlockPos, BlockState> originalStates = new HashMap<>();
        for (BlockPos p : panel.blocks) {
            healthData.remove(p);
            level.destroyBlockProgress(p.hashCode(), p, -1);
            originalStates.put(p, level.getBlockState(p));
        }

        ReinforcementData data = ReinforcementData.get(level);
        ReinforcementData.ReinforcementGroup group = data.registerReinforcement(originalStates, clickedFace);

        boolean chiselMode = BreachConfig.ENABLE_CHISEL_HOLES.get() && ModList.get().isLoaded("chiselsandbits");
        ACTIVE_DEPLOYMENTS.add(new ActiveDeployment(level.dimension(), group.id(), panel, chiselMode));

        if (!player.getAbilities().instabuild) {
            stack.shrink(1);
        }

        level.playSound(null, clickedPos, SoundEvents.IRON_DOOR_CLOSE, SoundSource.BLOCKS, 1.0f, 0.7f);
        return true;
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        if (ACTIVE_DEPLOYMENTS.isEmpty()) return;

        Iterator<ActiveDeployment> it = ACTIVE_DEPLOYMENTS.iterator();
        while (it.hasNext()) {
            ActiveDeployment dep = it.next();
            if (dep.cooldown > 0) {
                dep.cooldown--;
                continue;
            }

            ServerLevel level = event.getServer().getLevel(dep.dimension);
            if (level == null) {
                it.remove();
                continue;
            }

            ReinforcementData data = ReinforcementData.get(level);
            if (data.getById(dep.groupId) == null) {
                it.remove();
                continue;
            }

            if (dep.chiselMode) {
                buildChiselStrip(level, dep);
            } else {
                buildFullBlockRow(level, dep);
            }

            dep.currentSlat++;
            dep.cooldown = BreachConfig.REINFORCEMENT_TICKS_PER_SLAT.get();

            if (dep.currentSlat >= dep.totalSlats) {
                BlockPos sample = dep.panel.blocks.iterator().next();
                level.playSound(null, sample, SoundEvents.ANVIL_PLACE, SoundSource.BLOCKS, 0.85f, 0.95f);
                it.remove();
            }
        }
    }

    private static void buildChiselStrip(ServerLevel level, ActiveDeployment dep) {
        WallPanel panel = dep.panel;
        int totalHeightBits = (panel.maxY - panel.minY + 1) * 16;
        int totalWidthBits = panel.widthBlocks * 16;

        int globalBitMin = dep.currentSlat * SLAT_HEIGHT_BITS;
        int globalBitMax = globalBitMin + SLAT_HEIGHT_BITS - 1;

        int blockY = panel.minY + (globalBitMin / 16);
        int localYMin = globalBitMin % 16;
        int localYMax = globalBitMax % 16;

        for (BlockPos pos : panel.blocks) {
            if (pos.getY() != blockY) continue;

            int hIndex = getHorizontalIndex(pos, panel.frontFace, panel.rightDir, panel.originH);
            int blockOffsetXBits = hIndex * 16;
            int blockOffsetYBits = (blockY - panel.minY) * 16;

            ChiselCompat.placeReinforcementSlat(
                    level,
                    pos,
                    panel.frontFace,
                    localYMin,
                    localYMax,
                    blockOffsetXBits,
                    blockOffsetYBits,
                    totalWidthBits,
                    totalHeightBits
            );

            double py = blockY + ((localYMax + 1) / 16.0);
            level.sendParticles(
                    ParticleTypes.ELECTRIC_SPARK,
                    pos.getX() + 0.5, py, pos.getZ() + 0.5,
                    4, 0.3, 0.05, 0.3, 0.12
            );
        }

        BlockPos sample = panel.blocks.iterator().next();
        float pitch = 0.75f + (dep.currentSlat / (float) Math.max(1, dep.totalSlats)) * 0.35f;
        level.playSound(null, new BlockPos(sample.getX(), blockY, sample.getZ()), SoundEvents.IRON_DOOR_CLOSE, SoundSource.BLOCKS, 0.75f, pitch);
    }

    private static void buildFullBlockRow(ServerLevel level, ActiveDeployment dep) {
        WallPanel panel = dep.panel;
        int blockY = panel.minY + dep.currentSlat;
        for (BlockPos pos : panel.blocks) {
            if (pos.getY() != blockY) continue;
            level.setBlock(pos, Blocks.IRON_BLOCK.defaultBlockState(), 3);
        }
        BlockPos sample = panel.blocks.iterator().next();
        level.playSound(null, new BlockPos(sample.getX(), blockY, sample.getZ()), SoundEvents.ANVIL_PLACE, SoundSource.BLOCKS, 0.7f, 1.0f);
    }

    /** Shift+Right-Click teardown restores the original underlying wall block. */
    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        if (event.getHand() != InteractionHand.MAIN_HAND) return;
        Player player = event.getEntity();
        if (!player.isShiftKeyDown()) return;
        if (!(event.getLevel() instanceof ServerLevel level)) return;

        if (!player.getAbilities().instabuild && !BreachConfig.REINFORCEMENT_ALLOW_TEARDOWN.get()) {
            return;
        }

        BlockPos pos = event.getPos();
        if (!isValidReinforcedBlock(level, pos)) return;

        ReinforcementData data = ReinforcementData.get(level);
        ReinforcementData.ReinforcementGroup group = data.getAt(pos);
        if (group == null) return;

        Map<BlockPos, BlockState> restored = new HashMap<>();
        for (BlockPos p : group.blocks()) {
            restored.put(p, group.getOriginalState(p));
        }

        List<BlockPos> blocks = data.removeGroup(group.id());
        BlockHealthData healthData = BlockHealthData.get(level);
        for (BlockPos p : blocks) {
            healthData.remove(p);
            level.setBlock(p, restored.getOrDefault(p, Blocks.STONE.defaultBlockState()), 3);
            level.sendParticles(
                    new BlockParticleOption(ParticleTypes.BLOCK, Blocks.IRON_BLOCK.defaultBlockState()),
                    p.getX() + 0.5, p.getY() + 0.5, p.getZ() + 0.5,
                    10, 0.3, 0.3, 0.3, 0.15
            );
        }

        level.playSound(null, pos, SoundEvents.ANVIL_DESTROY, SoundSource.BLOCKS, 0.8f, 0.9f);

        if (!player.getAbilities().instabuild) {
            ItemStack returned = new ItemStack(Breachable.REINFORCEMENT_ITEM.get());
            if (!player.getInventory().add(returned)) {
                player.drop(returned, false);
            }
        }

        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
    }

    /**
     * Shared 1:1 preview calculation for Client PlacementPreviewRenderer.
     * Uses the exact same panel scan & exposed-wall-face rule as Server Reinforcement deployment.
     */
    public static List<BlockPos> computePreviewBlocks(Level level, BlockPos clickedPos, Direction frontFace) {
        if (!frontFace.getAxis().isHorizontal()) return List.of();
        Predicate<BlockPos> canPlace = (level instanceof ServerLevel sl)
                ? pos -> canReinforceBlock(sl, pos, frontFace)
                : pos -> canReinforceBlockClient(level, pos, frontFace);
        WallPanel panel = scanWallPanelCore(clickedPos, frontFace, canPlace);
        if (panel == null) return List.of();
        return new ArrayList<>(panel.blocks);
    }

    /**
     * Client-safe armored block check: detects iron blocks and chiseled Reinforcements/Mira/Shields
     * (whose C&B BlockEntity NBT contains minecraft:netherite_block) without touching server SavedData.
     */
    private static ClientArmorCacheEntry inspectClientChiselBlock(Level level, BlockPos pos, BlockState state) {
        if (!BuiltInRegistries.BLOCK.getKey(state.getBlock()).getNamespace().equals("chiselsandbits")) {
            return new ClientArmorCacheEntry(false, false, Long.MAX_VALUE);
        }
        long key = pos.asLong();
        long now = System.currentTimeMillis();
        ClientArmorCacheEntry cached = CLIENT_ARMOR_CACHE.get(key);
        if (cached != null && now < cached.expiresMs()) {
            return cached;
        }
        if (CLIENT_ARMOR_CACHE.size() > 512) {
            CLIENT_ARMOR_CACHE.clear();
        }
        boolean armored = false;
        boolean gadget = false;
        try {
            BlockEntity be = level.getBlockEntity(pos);
            if (be != null) {
                String nbt = be.saveWithoutMetadata(level.registryAccess()).toString();
                armored = nbt.contains("minecraft:netherite_block");
                gadget = nbt.contains("minecraft:redstone_block") || nbt.contains("minecraft:copper_block");
            }
        } catch (Throwable ignored) {}
        ClientArmorCacheEntry entry = new ClientArmorCacheEntry(armored, gadget, now + 250L);
        CLIENT_ARMOR_CACHE.put(key, entry);
        return entry;
    }

    public static boolean isClientArmoredBlock(Level level, BlockPos pos, BlockState state) {
        if (state.is(Blocks.IRON_BLOCK) || state.is(Blocks.OBSIDIAN)
                || state.is(Blocks.REINFORCED_DEEPSLATE) || state.is(Blocks.NETHERITE_BLOCK)) {
            return true;
        }
        return inspectClientChiselBlock(level, pos, state).armored();
    }

    /** Detects chiseled placed gadgets (Thermite mats, Breach Charges, Mute Jammers, Bandit Batteries) on the client. */
    public static boolean isClientPlacedGadgetBlock(Level level, BlockPos pos, BlockState state) {
        return inspectClientChiselBlock(level, pos, state).placedGadget();
    }

    @Nullable
    private static WallPanel scanWallPanel(ServerLevel level, BlockPos clickedPos, Direction frontFace) {
        return scanWallPanelCore(clickedPos, frontFace, pos -> canReinforceBlock(level, pos, frontFace));
    }

    @Nullable
    private static WallPanel scanWallPanelCore(
            BlockPos clickedPos,
            Direction frontFace,
            Predicate<BlockPos> canReinforce
    ) {
        if (!canReinforce.test(clickedPos)) return null;

        int maxH = BreachConfig.REINFORCEMENT_HEIGHT.get();
        BlockPos base = clickedPos;
        int stepsDown = 0;
        while (stepsDown < maxH - 1 && canReinforce.test(base.below())) {
            base = base.below();
            stepsDown++;
        }

        Direction rightDir = frontFace.getClockWise();
        int targetW = BreachConfig.REINFORCEMENT_WIDTH.get();

        // Try expanding in rightDir first; if that yields fewer than targetW columns, also try the opposite side!
        Set<BlockPos> panelBlocks = collectColumns(base, rightDir, 1, targetW, maxH, canReinforce);
        int originH = getHorizontalCoord(base, frontFace, rightDir);

        int colsFwd = countUniqueColumns(panelBlocks, frontFace, rightDir);
        if (colsFwd < targetW) {
            Set<BlockPos> altBlocks = collectColumns(base, rightDir, -1, targetW, maxH, canReinforce);
            int colsAlt = countUniqueColumns(altBlocks, frontFace, rightDir);
            if (colsAlt > colsFwd) {
                panelBlocks = altBlocks;
                int minH = originH;
                for (BlockPos p : panelBlocks) {
                    minH = Math.min(minH, getHorizontalCoord(p, frontFace, rightDir));
                }
                originH = minH;
            }
        }

        if (panelBlocks.isEmpty()) return null;

        int minY = Integer.MAX_VALUE;
        int maxY = Integer.MIN_VALUE;
        Set<Integer> uniqueCols = new HashSet<>();
        for (BlockPos p : panelBlocks) {
            minY = Math.min(minY, p.getY());
            maxY = Math.max(maxY, p.getY());
            uniqueCols.add(getHorizontalCoord(p, frontFace, rightDir));
        }

        return new WallPanel(frontFace, rightDir, originH, minY, maxY, uniqueCols.size(), panelBlocks);
    }

    private static int countUniqueColumns(Set<BlockPos> blocks, Direction frontFace, Direction rightDir) {
        Set<Integer> cols = new HashSet<>();
        for (BlockPos p : blocks) {
            cols.add(getHorizontalCoord(p, frontFace, rightDir));
        }
        return cols.size();
    }

    private static Set<BlockPos> collectColumns(
            BlockPos base,
            Direction rightDir,
            int stepSign,
            int targetW,
            int targetH,
            Predicate<BlockPos> canReinforce
    ) {
        Set<BlockPos> result = new HashSet<>();
        for (int w = 0; w < targetW; w++) {
            BlockPos colBase = base.relative(rightDir, w * stepSign);
            if (!canReinforce.test(colBase)) {
                return w == 0 ? Set.of() : result;
            }
            for (int h = 0; h < targetH; h++) {
                BlockPos p = colBase.above(h);
                if (!canReinforce.test(p)) break;
                result.add(p.immutable());
            }
        }
        return result;
    }

    /** Ensures we only reinforce actual vertical wall faces, never burying the bottom row into a solid floor slab! */
    private static boolean isExposedWallFace(Level level, BlockPos pos, Direction frontFace) {
        BlockPos frontPos = pos.relative(frontFace);
        BlockState frontState = level.getBlockState(frontPos);
        if (frontState.isAir()) return true;
        return !frontState.isCollisionShapeFullBlock(level, frontPos);
    }

    public static boolean canReinforceBlockClient(Level level, BlockPos pos, Direction frontFace) {
        BlockState state = level.getBlockState(pos);
        if (state.isAir()) return false;
        if (!isExposedWallFace(level, pos, frontFace)) return false;
        float destroySpeed = state.getDestroySpeed(level, pos);
        if (destroySpeed < 0f) return false;
        if (isClientArmoredBlock(level, pos, state)) return false;
        if (isClientPlacedGadgetBlock(level, pos, state)) return false;

        float maxHardness = BreachConfig.REINFORCEMENT_MAX_SOURCE_HARDNESS.get().floatValue();
        BreachConfig.BlockSpec spec = BreachConfig.getBlockSpec(state);
        if (spec != null) {
            return spec.hardness() <= maxHardness;
        }
        if (BuiltInRegistries.BLOCK.getKey(state.getBlock()).getNamespace().equals("chiselsandbits")) {
            return true;
        }
        if (BreachConfig.REINFORCEMENT_ALLOW_UNCONFIGURED.get()) {
            return state.isCollisionShapeFullBlock(level, pos) && destroySpeed <= 10.0f;
        }
        return false;
    }

    private static boolean canReinforceBlock(ServerLevel level, BlockPos pos, Direction frontFace) {
        BlockState state = level.getBlockState(pos);
        if (state.isAir()) return false;
        if (!isExposedWallFace(level, pos, frontFace)) return false;
        float destroySpeed = state.getDestroySpeed(level, pos);
        if (destroySpeed < 0f) return false;
        if (BarricadeData.get(level).isBarricade(pos)) return false;
        if (isValidReinforcedBlock(level, pos)) return false;
        if (MiraData.get(level).isMiraBlock(pos)) return false;
        if (BanditData.get(level).isBattery(pos) || MuteData.get(level).isJammer(pos)) return false;
        if (ThermiteData.get(level).isChargeBlock(pos) || BreachChargeData.get(level).isChargeBlock(pos)) return false;

        float maxHardness = BreachConfig.REINFORCEMENT_MAX_SOURCE_HARDNESS.get().floatValue();
        BreachConfig.BlockSpec spec = BreachConfig.getBlockSpec(state);
        if (spec != null) {
            return spec.hardness() <= maxHardness;
        }

        if (BuiltInRegistries.BLOCK.getKey(state.getBlock()).getNamespace().equals("chiselsandbits")) {
            return true;
        }

        if (BreachConfig.REINFORCEMENT_ALLOW_UNCONFIGURED.get()) {
            return state.isCollisionShapeFullBlock(level, pos) && destroySpeed <= 10.0f;
        }

        return false;
    }

    private static int getHorizontalCoord(BlockPos pos, Direction frontFace, Direction rightDir) {
        return rightDir.getAxis() == Direction.Axis.X ? pos.getX() : pos.getZ();
    }

    private static int getHorizontalIndex(BlockPos pos, Direction frontFace, Direction rightDir, int originH) {
        int coord = getHorizontalCoord(pos, frontFace, rightDir);
        int dirSign = rightDir.getAxisDirection() == Direction.AxisDirection.POSITIVE ? 1 : -1;
        return (coord - originH) * dirSign;
    }
}