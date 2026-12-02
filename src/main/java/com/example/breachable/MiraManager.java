package com.example.breachable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.HashMap;
import java.util.Map;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

public final class MiraManager {
    private static final List<PoppingWindow> POPPING = new ArrayList<>();
    private static final Map<ResourceKey<Level>, Integer> LAST_SYNC_HASH = new HashMap<>();

    private static final class PoppingWindow {
        final ResourceKey<Level> dimension;
        final int windowId;
        int ticksRemaining;

        PoppingWindow(ResourceKey<Level> dimension, int windowId, int ticksRemaining) {
            this.dimension = dimension;
            this.windowId = windowId;
            this.ticksRemaining = ticksRemaining;
        }
    }

    private MiraManager() {}

    public static BreachConfig.BlockSpec getMiraSpec() {
        return new BreachConfig.BlockSpec(500.0f, BreachConfig.MIRA_HARDNESS.get().floatValue());
    }

    public static boolean tryPlaceMira(
            ServerLevel level,
            Player player,
            BlockPos clickedPos,
            Direction clickedFace,
            ItemStack stack
    ) {
        return tryPlaceWindow(level, player, clickedPos, clickedFace, stack);
    }

    public static boolean tryPlaceWindow(
            ServerLevel level,
            Player player,
            BlockPos clickedPos,
            Direction clickedFace,
            ItemStack stack
    ) {
        if (!clickedFace.getAxis().isHorizontal()) return false;

        Direction rightDir = clickedFace.getCounterClockWise();
        List<BlockPos> targets = computeTargetBlocks(clickedPos, clickedFace);
        if (targets.isEmpty()) return false;
        for (BlockPos p : targets) {
            if (!canPlaceMiraAt(level, p)) return false;
        }

        BlockPos canisterPos = targets.get(0);
        MiraData data = MiraData.get(level);
        ReinforcementData rData = ReinforcementData.get(level);
        BlockHealthData hData = BlockHealthData.get(level);

        for (BlockPos p : targets) {
            if (ReinforcementManager.isValidReinforcedBlock(level, p)) {
                rData.removeBlock(p);
            }
            hData.remove(p);
            level.destroyBlockProgress(p.hashCode(), p, -1);
        }

        data.registerWindow(clickedFace, canisterPos, targets);

        boolean useChisel = BreachConfig.ENABLE_CHISEL_HOLES.get() && ModList.get().isLoaded("chiselsandbits");
        for (int i = 0; i < targets.size(); i++) {
            BlockPos p = targets.get(i);
            if (useChisel) {
                ChiselCompat.placeMiraWindowBlock(
                        level,
                        p,
                        clickedFace,
                        rightDir,
                        i == 0,
                        i == targets.size() - 1,
                        i == 0,
                        false
                );
            } else {
                level.setBlock(p, Blocks.BLACK_STAINED_GLASS.defaultBlockState(), 3);
            }
        }

        if (!player.getAbilities().instabuild) {
            stack.shrink(1);
        }

        level.playSound(null, clickedPos, SoundEvents.ANVIL_PLACE, SoundSource.BLOCKS, 0.85f, 1.15f);
        level.playSound(null, clickedPos, SoundEvents.IRON_TRAPDOOR_CLOSE, SoundSource.BLOCKS, 0.9f, 0.9f);
        syncAllToLevel(level);
        return true;
    }

    public static boolean tryPopByShot(ServerLevel level, BlockPos hitPos, Direction hitFace, Vec3 hitLocation) {
        MiraData.MiraWindow window = MiraData.get(level).getAt(hitPos);
        if (window == null || window.popped()) return false;
        if (hitFace != window.frontFace()) return false;
        if (!hitPos.equals(window.canisterPos())) return false;

        double relY = hitLocation.y - hitPos.getY();
        if (relY > 0.6) return false;

        triggerCanisterPop(level, window);
        return true;
    }

    public static void triggerCanisterPop(ServerLevel level, MiraData.MiraWindow window) {
        if (window.popped()) return;
        for (PoppingWindow p : POPPING) {
            if (p.dimension.equals(level.dimension()) && p.windowId == window.id()) return;
        }

        int delay = BreachConfig.MIRA_POP_DELAY_TICKS.get();
        POPPING.add(new PoppingWindow(level.dimension(), window.id(), delay));
        level.playSound(null, window.canisterPos(), SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 1.1f, 1.65f);
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        if (event.getServer().getTickCount() % 10 == 0) {
            for (ServerLevel lvl : event.getServer().getAllLevels()) {
                if (lvl.players().isEmpty()) continue;
                int hash = computeIntactWindowsHash(lvl);
                Integer prev = LAST_SYNC_HASH.get(lvl.dimension());
                if (prev == null || prev != hash) {
                    syncAllToLevel(lvl);
                }
            }
        }
        if (POPPING.isEmpty()) return;

        Iterator<PoppingWindow> it = POPPING.iterator();
        while (it.hasNext()) {
            PoppingWindow pw = it.next();
            ServerLevel level = event.getServer().getLevel(pw.dimension);
            if (level == null) {
                it.remove();
                continue;
            }

            MiraData data = MiraData.get(level);
            MiraData.MiraWindow window = data.getById(pw.windowId);
            if (window == null || window.popped()) {
                it.remove();
                continue;
            }

            Vec3 canFront = Vec3.atCenterOf(window.canisterPos())
                    .add(Vec3.atLowerCornerOf(window.frontFace().getNormal()).scale(0.45));
            level.sendParticles(ParticleTypes.CLOUD, canFront.x, canFront.y - 0.1, canFront.z, 3, 0.08, 0.08, 0.08, 0.04);

            pw.ticksRemaining--;
            if (pw.ticksRemaining <= 0) {
                ejectGlass(level, data, window);
                it.remove();
            }
        }
    }

    private static void ejectGlass(ServerLevel level, MiraData data, MiraData.MiraWindow window) {
        data.markPopped(window.id());
        List<BlockPos> blocks = window.blocks();
        Direction rightDir = window.frontFace().getCounterClockWise();
        boolean useChisel = BreachConfig.ENABLE_CHISEL_HOLES.get() && ModList.get().isLoaded("chiselsandbits");

        for (int i = 0; i < blocks.size(); i++) {
            BlockPos p = blocks.get(i);
            if (useChisel) {
                ChiselCompat.placeMiraWindowBlock(
                        level,
                        p,
                        window.frontFace(),
                        rightDir,
                        i == 0,
                        i == blocks.size() - 1,
                        false,
                        true
                );
            } else {
                level.setBlock(p, Blocks.AIR.defaultBlockState(), 3);
            }
            level.sendParticles(
                    new BlockParticleOption(ParticleTypes.BLOCK, Blocks.BLACK_STAINED_GLASS.defaultBlockState()),
                    p.getX() + 0.5, p.getY() + 0.5, p.getZ() + 0.5,
                    18, 0.3, 0.3, 0.3, 0.2
            );
        }

        level.playSound(null, window.canisterPos(), SoundEvents.GLASS_BREAK, SoundSource.BLOCKS, 1.3f, 0.85f);
        level.playSound(null, window.canisterPos(), SoundEvents.IRON_TRAPDOOR_OPEN, SoundSource.BLOCKS, 1.0f, 0.7f);
        syncAllToLevel(level);
    }

    public static void onPlayerLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            syncToPlayer(player.serverLevel(), player);
        }
    }

    public static void onPlayerChangedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            syncToPlayer(player.serverLevel(), player);
        }
    }

    public static void syncAllToLevel(ServerLevel level) {
        MiraSyncPayload payload = buildSyncPayload(level);
        LAST_SYNC_HASH.put(level.dimension(), computePayloadHash(payload));
        for (ServerPlayer sp : level.players()) {
            PacketDistributor.sendToPlayer(sp, payload);
        }
    }

    public static void syncToPlayer(ServerLevel level, ServerPlayer player) {
        PacketDistributor.sendToPlayer(player, buildSyncPayload(level));
    }

    private static MiraSyncPayload buildSyncPayload(ServerLevel level) {
        List<MiraSyncPayload.WindowEntry> entries = new ArrayList<>();
        for (MiraData.MiraWindow w : MiraData.get(level).getAllWindows()) {
            if (w.popped()) continue;
            boolean anyLoadedIntact = false;
            for (BlockPos p : w.blocks()) {
                if (!level.isLoaded(p) || !level.getBlockState(p).isAir()) {
                    anyLoadedIntact = true;
                    break;
                }
            }
            if (anyLoadedIntact) {
                entries.add(new MiraSyncPayload.WindowEntry(w.id(), w.frontFace(), w.blocks()));
            }
        }
        return new MiraSyncPayload(entries);
    }

    private static int computeIntactWindowsHash(ServerLevel level) {
        int h = 1;
        for (MiraData.MiraWindow w : MiraData.get(level).getAllWindows()) {
            if (w.popped()) continue;
            h = 31 * h + w.id();
            h = 31 * h + w.blocks().size();
        }
        return h;
    }

    private static int computePayloadHash(MiraSyncPayload p) {
        int h = 1;
        for (MiraSyncPayload.WindowEntry w : p.windows()) {
            h = 31 * h + w.id();
            h = 31 * h + w.blocks().size();
        }
        return h;
    }

    public static void onLeftClickBlock(PlayerInteractEvent.LeftClickBlock event) {
        if (event.getAction() != PlayerInteractEvent.LeftClickBlock.Action.START) return;
        if (!(event.getLevel() instanceof ServerLevel level)) return;

        BlockPos pos = event.getPos();
        MiraData.MiraWindow window = MiraData.get(level).getAt(pos);
        if (window == null) return;

        Player player = event.getEntity();
        if (player.getAbilities().instabuild && player.isShiftKeyDown()) {
            return;
        }

        event.setCanceled(true);
        if (!window.popped() && event.getFace() == window.frontFace() && pos.equals(window.canisterPos())) {
            triggerCanisterPop(level, window);
            player.displayClientMessage(Component.translatable("msg.breachable.mira_popped"), true);
        } else {
            level.playSound(null, pos, SoundEvents.ANVIL_LAND, SoundSource.BLOCKS, 0.5f, 1.55f);
        }
    }

    /** Shared 1:1 target block calculation for Server placement & Client PlacementPreviewRenderer. */
    public static List<BlockPos> computeTargetBlocks(BlockPos clickedPos, Direction clickedFace) {
        if (!clickedFace.getAxis().isHorizontal()) return List.of();
        int width = BreachConfig.MIRA_WIDTH.get();
        Direction rightDir = clickedFace.getCounterClockWise();
        int startOffset = -(width - 1) / 2;
        List<BlockPos> targets = new ArrayList<>(width);
        for (int i = 0; i < width; i++) {
            targets.add(clickedPos.relative(rightDir, startOffset + i).immutable());
        }
        return targets;
    }

    private static boolean canPlaceMiraAt(ServerLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        if (state.isAir() || state.getDestroySpeed(level, pos) < 0f) return false;
        if (MiraData.get(level).isMiraBlock(pos)) return false;
        if (BarricadeData.get(level).isBarricade(pos)) return false;
        if (ShieldData.get(level).isShieldBlock(pos)) return false;
        if (ThermiteData.get(level).isChargeBlock(pos) || BreachChargeData.get(level).isChargeBlock(pos)
                || BanditData.get(level).isBattery(pos) || MuteData.get(level).isJammer(pos)) return false;

        if (ReinforcementManager.isValidReinforcedBlock(level, pos)) {
            return true;
        }
        if (!BreachConfig.MIRA_ALLOW_SOFT_WALLS.get()) {
            return false;
        }
        return state.isCollisionShapeFullBlock(level, pos);
    }
}