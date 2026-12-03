package com.example.breachable;

import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.ResourceKey;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.Event;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.lang.reflect.Method;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

public final class BarricadeManager {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int SLAT_HEIGHT_BITS = 4;

    private static final List<ActiveDeployment> ACTIVE_DEPLOYMENTS = new ArrayList<>();
    private static final Map<UUID, ChanneledDeployment> CHANNELED_DEPLOYMENTS = new HashMap<>();

    private static final class ChanneledDeployment {
        final ResourceKey<Level> dimension;
        final int barricadeId;
        final boolean armored;
        final BlockPos anchorPos;
        final Opening opening;
        final boolean chiselMode;
        final int totalSlats;
        final Direction frontFace;
        final int minX, minY, minZ, maxX, maxY, maxZ;
        final Vec3 lockedStandPos;
        final float lockedYaw;
        int currentSlat = 0;

        ChanneledDeployment(
                ResourceKey<Level> dimension,
                int barricadeId,
                boolean armored,
                BlockPos anchorPos,
                Opening opening,
                boolean chiselMode,
                Direction frontFace,
                Vec3 lockedStandPos,
                float lockedYaw
        ) {
            this.dimension = dimension;
            this.barricadeId = barricadeId;
            this.armored = armored;
            this.anchorPos = anchorPos.immutable();
            this.opening = opening;
            this.chiselMode = chiselMode;
            this.frontFace = frontFace;
            this.lockedStandPos = lockedStandPos;
            this.lockedYaw = lockedYaw;
            int heightBlocks = opening.maxY - opening.minY + 1;
            this.totalSlats = chiselMode ? heightBlocks * (16 / SLAT_HEIGHT_BITS) : heightBlocks;

            this.minX = opening.alongX ? opening.minH : opening.fixedCoord;
            this.maxX = opening.alongX ? opening.maxH : opening.fixedCoord;
            this.minY = opening.minY;
            this.maxY = opening.maxY;
            this.minZ = opening.alongX ? opening.fixedCoord : opening.minH;
            this.maxZ = opening.alongX ? opening.fixedCoord : opening.maxH;
        }

        DeployLockPayload toPayload(UUID playerUuid, boolean active, int elapsed, int total) {
            byte mode = armored ? DeployLockPayload.MODE_BARRICADE_CASTLE : DeployLockPayload.MODE_BARRICADE_WOOD;
            return new DeployLockPayload(
                    playerUuid, active, mode, frontFace,
                    minX, minY, minZ, maxX, maxY, maxZ, elapsed, total
            );
        }
    }
    private static final Map<UUID, Long> LAST_MELEE_TICK = new HashMap<>();

    private record Opening(
            boolean alongX,
            int fixedCoord,
            int minH,
            int maxH,
            int minY,
            int maxY,
            Set<BlockPos> blocks
    ) {}

    private static final class ActiveDeployment {
        final ResourceKey<Level> dimension;
        final int barricadeId;
        final boolean armored;
        final Opening opening;
        final boolean chiselMode;
        final int totalSlats;
        int currentSlat = 0;
        int cooldown = 0;

        ActiveDeployment(ResourceKey<Level> dimension, int barricadeId, boolean armored, Opening opening, boolean chiselMode) {
            this.dimension = dimension;
            this.barricadeId = barricadeId;
            this.armored = armored;
            this.opening = opening;
            this.chiselMode = chiselMode;
            int heightBlocks = opening.maxY - opening.minY + 1;
            this.totalSlats = chiselMode ? heightBlocks * (16 / SLAT_HEIGHT_BITS) : heightBlocks;
        }
    }

    private BarricadeManager() {}

    public static BreachConfig.BlockSpec getBarricadeSpec(boolean armored) {
        if (armored) {
            return new BreachConfig.BlockSpec(
                    BreachConfig.CASTLE_HP.get().floatValue(),
                    BreachConfig.CASTLE_HARDNESS.get().floatValue()
            );
        }
        return new BreachConfig.BlockSpec(
                BreachConfig.BARRICADE_HP.get().floatValue(),
                BreachConfig.BARRICADE_HARDNESS.get().floatValue()
        );
    }

    public static BlockState getParticleState(boolean armored) {
        return armored ? Blocks.GRAY_CONCRETE.defaultBlockState() : Blocks.OAK_PLANKS.defaultBlockState();
    }

    public static boolean isDeploying(int barricadeId) {
        for (ActiveDeployment dep : ACTIVE_DEPLOYMENTS) {
            if (dep.barricadeId == barricadeId) return true;
        }
        for (ChanneledDeployment dep : CHANNELED_DEPLOYMENTS.values()) {
            if (dep.barricadeId == barricadeId) return true;
        }
        return false;
    }

    /** Shared 1:1 doorframe opening preview for Client PlacementPreviewRenderer & BarricadeItem client pre-check. */
    public static List<BlockPos> computePreviewBlocks(
            Level level,
            BlockPos clickedPos,
            Direction clickedFace,
            Direction playerHorizontalFacing
    ) {
        BlockPos startPos = clickedPos.relative(clickedFace);
        if (!canOccupyClient(level, startPos)) return List.of();
        boolean preferAlongX = playerHorizontalFacing.getAxis() == Direction.Axis.Z;
        Opening op = scanOpeningGeneric(level, startPos, preferAlongX);
        if (op == null) {
            op = scanOpeningGeneric(level, startPos, !preferAlongX);
        }
        return op != null ? new ArrayList<>(op.blocks) : List.of();
    }

    private static boolean canOccupyClient(Level level, BlockPos pos) {
        if (level instanceof ServerLevel sl) return canOccupy(sl, pos);
        return level.getBlockState(pos).canBeReplaced();
    }

    @Nullable
    private static Opening scanOpeningGeneric(Level level, BlockPos start, boolean alongX) {
        if (level instanceof ServerLevel sl) return scanOpening(sl, start, alongX);

        int maxW = BreachConfig.BARRICADE_MAX_WIDTH.get();
        int maxH = BreachConfig.BARRICADE_MAX_HEIGHT.get();
        int maxArea = maxW * maxH;

        int fixedCoord = alongX ? start.getZ() : start.getX();
        int minH = alongX ? start.getX() : start.getZ();
        int maxHCoord = minH;
        int minY = start.getY();
        int maxY = minY;

        Set<BlockPos> visited = new HashSet<>();
        Queue<BlockPos> queue = new ArrayDeque<>();
        visited.add(start.immutable());
        queue.add(start.immutable());
        int[][] dirs = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};

        while (!queue.isEmpty()) {
            BlockPos cur = queue.poll();
            int curH = alongX ? cur.getX() : cur.getZ();
            int curY = cur.getY();
            for (int[] d : dirs) {
                int nh = curH + d[0];
                int ny = curY + d[1];
                BlockPos next = alongX ? new BlockPos(nh, ny, fixedCoord) : new BlockPos(fixedCoord, ny, nh);
                if (visited.contains(next)) continue;
                if (!level.getBlockState(next).canBeReplaced()) continue;

                int testMinH = Math.min(minH, nh);
                int testMaxH = Math.max(maxHCoord, nh);
                int testMinY = Math.min(minY, ny);
                int testMaxY = Math.max(maxY, ny);
                if ((testMaxH - testMinH + 1) > maxW || (testMaxY - testMinY + 1) > maxH || visited.size() >= maxArea) {
                    return null;
                }
                minH = testMinH;
                maxHCoord = testMaxH;
                minY = testMinY;
                maxY = testMaxY;
                visited.add(next);
                queue.add(next);
            }
        }

        boolean leftSolid = false;
        boolean rightSolid = false;
        for (int y = minY; y <= maxY; y++) {
            BlockPos left = alongX ? new BlockPos(minH - 1, y, fixedCoord) : new BlockPos(fixedCoord, y, minH - 1);
            BlockPos right = alongX ? new BlockPos(maxHCoord + 1, y, fixedCoord) : new BlockPos(fixedCoord, y, maxHCoord + 1);
            if (!level.getBlockState(left).canBeReplaced()) leftSolid = true;
            if (!level.getBlockState(right).canBeReplaced()) rightSolid = true;
        }
        boolean topOrBottomSolid = false;
        for (int h = minH; h <= maxHCoord; h++) {
            BlockPos top = alongX ? new BlockPos(h, maxY + 1, fixedCoord) : new BlockPos(fixedCoord, maxY + 1, h);
            BlockPos bottom = alongX ? new BlockPos(h, minY - 1, fixedCoord) : new BlockPos(fixedCoord, minY - 1, h);
            if (!level.getBlockState(top).canBeReplaced() || !level.getBlockState(bottom).canBeReplaced()) {
                topOrBottomSolid = true;
                break;
            }
        }
        if (!leftSolid || !rightSolid || !topOrBottomSolid) return null;
        return new Opening(alongX, fixedCoord, minH, maxHCoord, minY, maxY, visited);
    }

    /** Hooks TaCZ GunMeleeEvent via reflection to avoid hard compile dependencies across versions. */
    public static void registerTaczMeleeHook() {
        String[] candidates = {
                "com.tacz.guns.api.event.common.GunMeleeEvent",
                "com.tacz.guns.api.event.server.GunMeleeEvent"
        };
        for (String name : candidates) {
            try {
                Class<?> raw = Class.forName(name);
                registerReflectiveEvent(raw, BarricadeManager::onTaczMeleeEvent);
                LOGGER.info("[Breachable] Hooked TaCZ melee event: {}", name);
                return;
            } catch (ClassNotFoundException ignored) {}
        }
        LOGGER.warn("[Breachable] TaCZ GunMeleeEvent not found - TaCZ weapon melee barricade breaching disabled.");
    }

    @SuppressWarnings("unchecked")
    private static <T extends Event> void registerReflectiveEvent(Class<?> rawClass, Consumer<Object> handler) {
        if (!Event.class.isAssignableFrom(rawClass)) return;
        Class<T> eventClass = (Class<T>) rawClass;
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, eventClass, handler::accept);
    }

    private static void onTaczMeleeEvent(Object event) {
        LivingEntity shooter = extractShooter(event);
        if (!(shooter instanceof Player player)) return;
        if (!(player.level() instanceof ServerLevel level)) return;

        double range = BreachConfig.TACZ_MELEE_RANGE.get();
        Vec3 eye = player.getEyePosition();
        Vec3 end = eye.add(player.getLookAngle().scale(range));

        BlockHitResult hit = level.clip(new ClipContext(
                eye,
                end,
                ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE,
                player
        ));
        if (hit.getType() != HitResult.Type.BLOCK) return;

        BlockPos pos = hit.getBlockPos();
        if (!BarricadeData.get(level).isBarricade(pos)) return;

        float power = BreachConfig.TACZ_MELEE_POWER.get().floatValue();
        applyMeleeHit(level, player, pos, hit.getLocation(), power);
    }

    @Nullable
    private static LivingEntity extractShooter(Object event) {
        String[] getters = {"getShooter", "getEntity", "getPlayer"};
        for (String methodName : getters) {
            try {
                Method m = event.getClass().getMethod(methodName);
                Object res = m.invoke(event);
                if (res instanceof LivingEntity living) return living;
            } catch (Exception ignored) {}
        }
        return null;
    }

    /** Starts a Siege-style hold-to-deploy barricade whose planks/armor slats roll down live behind the player's hands. */
    public static boolean beginChannelDeployment(
            ServerLevel level,
            ServerPlayer player,
            BlockPos clickedPos,
            Direction clickedFace,
            boolean armored
    ) {
        cancelChannelDeployment(level, player, false);

        BlockPos startPos = clickedPos.relative(clickedFace);
        if (!canOccupy(level, startPos)) return false;

        boolean preferAlongX = player.getDirection().getAxis() == Direction.Axis.Z;
        Opening opening = scanOpening(level, startPos, preferAlongX);
        if (opening == null) {
            opening = scanOpening(level, startPos, !preferAlongX);
        }
        if (opening == null) return false;

        BarricadeData data = BarricadeData.get(level);
        BarricadeData.BarricadeGroup group = data.registerBarricade(opening.blocks, opening.alongX, armored);

        boolean chiselMode = BreachConfig.ENABLE_CHISEL_HOLES.get() && ModList.get().isLoaded("chiselsandbits");
        Direction frontFace = player.getDirection().getOpposite();
        if (opening.alongX && frontFace.getAxis() != Direction.Axis.Z) {
            frontFace = (player.getZ() <= opening.fixedCoord + 0.5) ? Direction.NORTH : Direction.SOUTH;
        } else if (!opening.alongX && frontFace.getAxis() != Direction.Axis.X) {
            frontFace = (player.getX() <= opening.fixedCoord + 0.5) ? Direction.WEST : Direction.EAST;
        }
        Vec3 standPos = ReinforcementManager.computeWallStandPosition(level, player, opening.blocks, frontFace, 0.38);
        float lockYaw = frontFace.getOpposite().toYRot();

        ChanneledDeployment dep = new ChanneledDeployment(
                level.dimension(), group.id(), armored, startPos, opening, chiselMode, frontFace, standPos, lockYaw
        );
        CHANNELED_DEPLOYMENTS.put(player.getUUID(), dep);

        // Snap & lock player centered right at the doorway/window!
        player.teleportTo(level, standPos.x, standPos.y, standPos.z, lockYaw, 2.0F);
        player.setDeltaMovement(Vec3.ZERO);
        int totalTicks = armored ? BarricadeItem.CASTLE_DEPLOY_TICKS : BarricadeItem.WOOD_DEPLOY_TICKS;
        DeployLockPayload.broadcast(level, dep.toPayload(player.getUUID(), true, 0, totalTicks));

        level.playSound(
                null,
                startPos,
                armored ? SoundEvents.IRON_DOOR_CLOSE : SoundEvents.WOOD_PLACE,
                SoundSource.BLOCKS,
                0.85f,
                armored ? 0.78f : 0.85f
        );
        return true;
    }

    public static void onChannelTick(ServerLevel level, ServerPlayer player, int elapsed, int total) {
        ChanneledDeployment dep = CHANNELED_DEPLOYMENTS.get(player.getUUID());
        if (dep == null || !dep.dimension.equals(level.dimension())) {
            player.stopUsingItem();
            return;
        }

        if (BarricadeData.get(level).getById(dep.barricadeId) == null
                || player.position().distanceTo(dep.lockedStandPos) > 2.25) {
            cancelChannelDeployment(level, player, true);
            player.stopUsingItem();
            return;
        }

        if (player.position().distanceToSqr(dep.lockedStandPos) > 0.015) {
            player.teleportTo(level, dep.lockedStandPos.x, dep.lockedStandPos.y, dep.lockedStandPos.z, dep.lockedYaw, player.getXRot());
        }
        player.setDeltaMovement(Vec3.ZERO);
        player.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 6, 5, false, false, false));
        Component lbl = Component.translatable(dep.armored ? "bar.breachable.barricading_castle" : "bar.breachable.barricading");
        player.displayClientMessage(buildProgressBar(lbl, elapsed, total, dep.armored ? "§7" : "§e"), true);

        if (elapsed % 4 == 0) {
            DeployLockPayload.broadcast(level, dep.toPayload(player.getUUID(), true, elapsed, total));
        }

        // Phase 1 (0%..52%): Pull barricade slats downward from top of doorframe to floor
        float pullFrac = Math.min(1.0F, elapsed / Math.max(1.0F, total * 0.52F));
        int desiredSlats = Math.min(dep.totalSlats, Math.round(pullFrac * dep.totalSlats));
        while (dep.currentSlat < desiredSlats) {
            buildChannelSlat(level, dep);
            dep.currentSlat++;
        }

        // Phase 2 (52%..100%): 3 heavy R6 slams ("anschlagen") locking the barricade into the frame!
        int hit1 = Math.round(total * 0.58F);
        int hit2 = Math.round(total * 0.75F);
        int hit3 = Math.round(total * 0.91F);
        if (elapsed == hit1 || elapsed == hit2 || elapsed == hit3) {
            BlockPos center = getOpeningCenterPos(dep.opening);
            float pitch = (elapsed == hit1) ? 1.05f : ((elapsed == hit2) ? 1.18f : 1.32f);
            level.playSound(
                    null,
                    center,
                    dep.armored ? SoundEvents.ANVIL_LAND : SoundEvents.ZOMBIE_ATTACK_WOODEN_DOOR,
                    SoundSource.BLOCKS,
                    dep.armored ? 0.72f : 0.85f,
                    pitch
            );
            level.sendParticles(
                    dep.armored ? ParticleTypes.ELECTRIC_SPARK : new BlockParticleOption(ParticleTypes.BLOCK, Blocks.OAK_PLANKS.defaultBlockState()),
                    center.getX() + 0.5, center.getY() + 0.7, center.getZ() + 0.5,
                    10, 0.35, 0.30, 0.35, 0.14
            );
        }
    }

    public static boolean completeChannelDeployment(ServerLevel level, ServerPlayer player, ItemStack stack) {
        ChanneledDeployment dep = CHANNELED_DEPLOYMENTS.remove(player.getUUID());
        DeployLockPayload.broadcast(level, DeployLockPayload.inactive(player.getUUID()));
        if (dep == null || !dep.dimension.equals(level.dimension())) return false;

        if (BarricadeData.get(level).getById(dep.barricadeId) == null) return false;

        while (dep.currentSlat < dep.totalSlats) {
            buildChannelSlat(level, dep);
            dep.currentSlat++;
        }

        if (!player.getAbilities().instabuild) {
            stack.shrink(1);
        }

        BlockPos centerPos = getOpeningCenterPos(dep.opening);
        level.playSound(
                null,
                centerPos,
                dep.armored ? SoundEvents.IRON_TRAPDOOR_CLOSE : SoundEvents.WOOD_HIT,
                SoundSource.BLOCKS,
                0.95f,
                dep.armored ? 0.72f : 0.78f
        );
        return true;
    }

    public static void cancelChannelDeployment(ServerLevel level, ServerPlayer player, boolean showMessage) {
        ChanneledDeployment dep = CHANNELED_DEPLOYMENTS.remove(player.getUUID());
        DeployLockPayload.broadcast(level, DeployLockPayload.inactive(player.getUUID()));
        if (dep == null) return;

        ServerLevel depLevel = level.getServer().getLevel(dep.dimension);
        if (depLevel != null) {
            BarricadeData.get(depLevel).removeBarricade(dep.barricadeId);
            BlockHealthData healthData = BlockHealthData.get(depLevel);
            for (BlockPos p : dep.opening.blocks) {
                healthData.remove(p);
                if (!depLevel.getBlockState(p).isAir()) {
                    depLevel.setBlock(p, Blocks.AIR.defaultBlockState(), 3);
                }
            }
            depLevel.playSound(
                    null,
                    dep.anchorPos,
                    dep.armored ? SoundEvents.IRON_TRAPDOOR_OPEN : SoundEvents.WOOD_BREAK,
                    SoundSource.BLOCKS,
                    0.7f,
                    0.85f
            );
        }
        if (showMessage) {
            player.displayClientMessage(Component.translatable("msg.breachable.barricade_cancelled"), true);
        }
    }

    public static void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            cancelChannelDeployment(player.serverLevel(), player, false);
        }
    }

    private static void buildChannelSlat(ServerLevel level, ChanneledDeployment dep) {
        ActiveDeployment proxy = new ActiveDeployment(dep.dimension, dep.barricadeId, dep.armored, dep.opening, dep.chiselMode);
        proxy.currentSlat = dep.currentSlat;
        if (dep.chiselMode) {
            buildChiselSlat(level, proxy);
        } else {
            buildFullBlockRow(level, proxy);
        }
    }

    private static Component buildProgressBar(Component label, int elapsed, int total, String colorCode) {
        int bars = 14;
        int filled = Math.max(0, Math.min(bars, Math.round((elapsed / (float) Math.max(1, total)) * bars)));
        StringBuilder sb = new StringBuilder(" §7[").append(colorCode);
        for (int i = 0; i < bars; i++) {
            if (i == filled) sb.append("§8");
            sb.append("|");
        }
        int pct = Math.min(100, Math.round((elapsed / (float) Math.max(1, total)) * 100.0F));
        sb.append("§7] §f").append(pct).append("%");
        return label.copy().append(Component.literal(sb.toString()));
    }

    public static boolean tryStartDeployment(
            ServerLevel level,
            Player player,
            BlockPos clickedPos,
            Direction clickedFace,
            ItemStack stack,
            boolean armored
    ) {
        BlockPos startPos = clickedPos.relative(clickedFace);
        if (!canOccupy(level, startPos)) return false;

        boolean preferAlongX = player.getDirection().getAxis() == Direction.Axis.Z;
        Opening opening = scanOpening(level, startPos, preferAlongX);
        if (opening == null) {
            opening = scanOpening(level, startPos, !preferAlongX);
        }
        if (opening == null) return false;

        BarricadeData data = BarricadeData.get(level);
        BarricadeData.BarricadeGroup group = data.registerBarricade(opening.blocks, opening.alongX, armored);

        boolean chiselMode = BreachConfig.ENABLE_CHISEL_HOLES.get() && ModList.get().isLoaded("chiselsandbits");
        ACTIVE_DEPLOYMENTS.add(new ActiveDeployment(level.dimension(), group.id(), armored, opening, chiselMode));

        if (!player.getAbilities().instabuild) {
            stack.shrink(1);
        }

        level.playSound(
                null,
                startPos,
                armored ? SoundEvents.IRON_DOOR_CLOSE : SoundEvents.WOOD_PLACE,
                SoundSource.BLOCKS,
                0.9f,
                armored ? 0.8f : 0.85f
        );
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

            BarricadeData data = BarricadeData.get(level);
            if (data.getById(dep.barricadeId) == null) {
                it.remove();
                continue;
            }

            if (dep.chiselMode) {
                buildChiselSlat(level, dep);
            } else {
                buildFullBlockRow(level, dep);
            }

            dep.currentSlat++;
            dep.cooldown = BreachConfig.BARRICADE_TICKS_PER_SLAT.get();

            if (dep.currentSlat >= dep.totalSlats) {
                BlockPos centerPos = getOpeningCenterPos(dep.opening);
                level.playSound(
                        null,
                        centerPos,
                        dep.armored ? SoundEvents.IRON_TRAPDOOR_CLOSE : SoundEvents.WOOD_HIT,
                        SoundSource.BLOCKS,
                        0.95f,
                        dep.armored ? 0.7f : 0.75f
                );
                it.remove();
            }
        }
    }

    private static void buildChiselSlat(ServerLevel level, ActiveDeployment dep) {
        Opening op = dep.opening;
        int totalHeightBits = (op.maxY - op.minY + 1) * 16;
        int totalWidthBits = (op.maxH - op.minH + 1) * 16;

        int globalBitMax = totalHeightBits - 1 - dep.currentSlat * SLAT_HEIGHT_BITS;
        int globalBitMin = globalBitMax - SLAT_HEIGHT_BITS + 1;

        int blockY = op.minY + (globalBitMin / 16);
        int localYMin = globalBitMin % 16;
        int localYMax = globalBitMax % 16;

        BlockState particleMat = getParticleState(dep.armored);

        for (int h = op.minH; h <= op.maxH; h++) {
            BlockPos pos = op.alongX
                    ? new BlockPos(h, blockY, op.fixedCoord)
                    : new BlockPos(op.fixedCoord, blockY, h);
            if (!op.blocks.contains(pos)) continue;

            int blockOffsetXBits = (h - op.minH) * 16;
            int blockOffsetYBits = (blockY - op.minY) * 16;

            ChiselCompat.placeBarricadeSlat(
                    level,
                    pos,
                    op.alongX,
                    dep.armored,
                    localYMin,
                    localYMax,
                    blockOffsetXBits,
                    blockOffsetYBits,
                    totalWidthBits,
                    totalHeightBits
            );

            double py = blockY + (localYMin / 16.0);
            level.sendParticles(
                    new BlockParticleOption(ParticleTypes.BLOCK, particleMat),
                    pos.getX() + 0.5, py, pos.getZ() + 0.5,
                    3, 0.25, 0.04, 0.25, 0.05
            );
        }

        BlockPos soundPos = new BlockPos(
                op.alongX ? (op.minH + op.maxH) / 2 : op.fixedCoord,
                blockY,
                op.alongX ? op.fixedCoord : (op.minH + op.maxH) / 2
        );
        float pitch = 0.85f + (dep.currentSlat / (float) Math.max(1, dep.totalSlats)) * 0.3f;
        level.playSound(
                null,
                soundPos,
                dep.armored ? SoundEvents.IRON_DOOR_CLOSE : SoundEvents.WOOD_PLACE,
                SoundSource.BLOCKS,
                0.7f,
                pitch
        );
    }

    private static void buildFullBlockRow(ServerLevel level, ActiveDeployment dep) {
        Opening op = dep.opening;
        int blockY = op.maxY - dep.currentSlat;
        BlockState blockMat = dep.armored ? Blocks.GRAY_CONCRETE.defaultBlockState() : Blocks.OAK_PLANKS.defaultBlockState();
        for (int h = op.minH; h <= op.maxH; h++) {
            BlockPos pos = op.alongX
                    ? new BlockPos(h, blockY, op.fixedCoord)
                    : new BlockPos(op.fixedCoord, blockY, h);
            if (!op.blocks.contains(pos)) continue;
            if (level.getBlockState(pos).canBeReplaced()) {
                level.setBlock(pos, blockMat, 3);
            }
        }
        level.playSound(
                null,
                getOpeningCenterPos(op),
                dep.armored ? SoundEvents.IRON_DOOR_CLOSE : SoundEvents.WOOD_PLACE,
                SoundSource.BLOCKS,
                0.8f,
                1.0f
        );
    }

    public static void onLeftClickBlock(PlayerInteractEvent.LeftClickBlock event) {
        if (event.getAction() != PlayerInteractEvent.LeftClickBlock.Action.START) return;
        if (!(event.getLevel() instanceof ServerLevel level)) return;

        BlockPos pos = event.getPos();
        BarricadeData data = BarricadeData.get(level);
        BarricadeData.BarricadeGroup group = data.getAt(pos);
        if (group == null) return;

        event.setCanceled(true);

        Player player = event.getEntity();
        Vec3 aim = computeAimPoint(player, pos, group.alongX());
        float power = BreachConfig.NORMAL_MELEE_POWER.get().floatValue();
        applyMeleeHit(level, player, pos, aim, power);
    }

    /** Shared melee handler for both standard left-click and TaCZ gun melee. */
    public static void applyMeleeHit(
            ServerLevel level,
            Player player,
            BlockPos pos,
            Vec3 aimPoint,
            float power
    ) {
        BarricadeData data = BarricadeData.get(level);
        BarricadeData.BarricadeGroup group = data.getAt(pos);
        if (group == null) return;

        long now = level.getGameTime();
        long last = LAST_MELEE_TICK.getOrDefault(player.getUUID(), -100L);
        if (now - last < 6) {
            BlockState s = level.getBlockState(pos);
            level.sendBlockUpdated(pos, s, s, 3);
            return;
        }
        LAST_MELEE_TICK.put(player.getUUID(), now);

        float totalDamage = data.addMeleeDamage(group.id(), Math.max(0.1f, power));
        int maxHits = group.armored()
                ? BreachConfig.CASTLE_MELEE_HITS.get()
                : BreachConfig.BARRICADE_MELEE_HITS.get();

        if (totalDamage >= maxHits) {
            shatterBarricade(level, data, group.id(), false);
            return;
        }

        boolean shouldCarve = !group.armored() || BreachConfig.CASTLE_MELEE_CARVES_HOLES.get();
        if (shouldCarve && BreachConfig.ENABLE_CHISEL_HOLES.get() && ModList.get().isLoaded("chiselsandbits")) {
            boolean collapsed = ChiselCompat.punchBarricadeHole(level, pos, aimPoint, group.alongX(), power, player);
            if (collapsed) return;
        }

        if (group.armored()) {
            level.sendParticles(
                    ParticleTypes.ELECTRIC_SPARK,
                    aimPoint.x, aimPoint.y, aimPoint.z,
                    12, 0.18, 0.18, 0.18, 0.25
            );
            level.sendParticles(
                    new BlockParticleOption(ParticleTypes.BLOCK, Blocks.GRAY_CONCRETE.defaultBlockState()),
                    aimPoint.x, aimPoint.y, aimPoint.z,
                    8, 0.18, 0.18, 0.18, 0.12
            );
            level.playSound(
                    null,
                    pos,
                    SoundEvents.ANVIL_LAND,
                    SoundSource.BLOCKS,
                    0.55f,
                    1.15f + level.random.nextFloat() * 0.2f
            );
        } else {
            level.sendParticles(
                    new BlockParticleOption(ParticleTypes.BLOCK, Blocks.OAK_PLANKS.defaultBlockState()),
                    aimPoint.x, aimPoint.y, aimPoint.z,
                    16, 0.25, 0.25, 0.25, 0.18
            );
            level.playSound(
                    null,
                    pos,
                    SoundEvents.ZOMBIE_ATTACK_WOODEN_DOOR,
                    SoundSource.BLOCKS,
                    0.85f,
                    0.95f + level.random.nextFloat() * 0.15f
            );
        }

        BlockState updated = level.getBlockState(pos);
        level.sendBlockUpdated(pos, updated, updated, 3);
    }

    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        if (event.getHand() != InteractionHand.MAIN_HAND) return;
        Player player = event.getEntity();
        if (!player.isShiftKeyDown()) return;
        if (!(event.getLevel() instanceof ServerLevel level)) return;

        BlockPos pos = event.getPos();
        BarricadeData data = BarricadeData.get(level);
        BarricadeData.BarricadeGroup group = data.getAt(pos);
        if (group == null) return;

        boolean armored = group.armored();
        shatterBarricade(level, data, group.id(), true);

        if (BreachConfig.BARRICADE_RETURN_ON_TEARDOWN.get() && !player.getAbilities().instabuild) {
            ItemStack returned = new ItemStack(armored
                    ? Breachable.CASTLE_BARRICADE_ITEM.get()
                    : Breachable.BARRICADE_ITEM.get());
            if (!player.getInventory().add(returned)) {
                player.drop(returned, false);
            }
        }

        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
    }

    public static void shatterBarricade(
            ServerLevel level,
            BarricadeData data,
            int barricadeId,
            boolean teardown
    ) {
        BarricadeData.BarricadeGroup existing = data.getById(barricadeId);
        boolean armored = existing != null && existing.armored();

        List<BlockPos> blocks = data.removeBarricade(barricadeId);
        if (blocks.isEmpty()) return;

        BlockState particleMat = getParticleState(armored);
        BlockHealthData healthData = BlockHealthData.get(level);

        for (BlockPos p : blocks) {
            healthData.remove(p);
            level.destroyBlockProgress(p.hashCode(), p, -1);
            if (!level.getBlockState(p).isAir()) {
                level.setBlock(p, Blocks.AIR.defaultBlockState(), 3);
            }
            level.sendParticles(
                    new BlockParticleOption(ParticleTypes.BLOCK, particleMat),
                    p.getX() + 0.5, p.getY() + 0.5, p.getZ() + 0.5,
                    teardown ? 8 : 18, 0.35, 0.35, 0.35, 0.2
            );
        }

        BlockPos soundPos = blocks.get(0);
        if (armored) {
            level.playSound(
                    null,
                    soundPos,
                    teardown ? SoundEvents.IRON_DOOR_CLOSE : SoundEvents.ANVIL_DESTROY,
                    SoundSource.BLOCKS,
                    0.85f,
                    teardown ? 0.9f : 0.85f
            );
        } else {
            level.playSound(
                    null,
                    soundPos,
                    teardown ? SoundEvents.WOOD_BREAK : SoundEvents.ZOMBIE_BREAK_WOODEN_DOOR,
                    SoundSource.BLOCKS,
                    teardown ? 0.9f : 0.75f,
                    teardown ? 0.9f : 1.0f
            );
        }
    }

    private static Vec3 computeAimPoint(Player player, BlockPos pos, boolean alongX) {
        Vec3 eye = player.getEyePosition();
        Vec3 look = player.getLookAngle();
        double plane = alongX ? pos.getZ() + 0.5 : pos.getX() + 0.5;
        double denom = alongX ? look.z : look.x;

        if (Math.abs(denom) > 1e-4) {
            double t = (plane - (alongX ? eye.z : eye.x)) / denom;
            if (t > 0.0 && t < 6.0) {
                Vec3 hit = eye.add(look.scale(t));
                return new Vec3(
                        Mth.clamp(hit.x, pos.getX() + 0.05, pos.getX() + 0.95),
                        Mth.clamp(hit.y, pos.getY() + 0.05, pos.getY() + 0.95),
                        Mth.clamp(hit.z, pos.getZ() + 0.05, pos.getZ() + 0.95)
                );
            }
        }
        return Vec3.atCenterOf(pos);
    }

    @Nullable
    private static Opening scanOpening(ServerLevel level, BlockPos start, boolean alongX) {
        int maxW = BreachConfig.BARRICADE_MAX_WIDTH.get();
        int maxH = BreachConfig.BARRICADE_MAX_HEIGHT.get();
        int maxArea = maxW * maxH;

        int fixedCoord = alongX ? start.getZ() : start.getX();
        int minH = alongX ? start.getX() : start.getZ();
        int maxHCoord = minH;
        int minY = start.getY();
        int maxY = minY;

        Set<BlockPos> visited = new HashSet<>();
        Queue<BlockPos> queue = new ArrayDeque<>();
        visited.add(start.immutable());
        queue.add(start.immutable());

        int[][] dirs = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};

        while (!queue.isEmpty()) {
            BlockPos cur = queue.poll();
            int curH = alongX ? cur.getX() : cur.getZ();
            int curY = cur.getY();

            for (int[] d : dirs) {
                int nh = curH + d[0];
                int ny = curY + d[1];
                BlockPos next = alongX
                        ? new BlockPos(nh, ny, fixedCoord)
                        : new BlockPos(fixedCoord, ny, nh);

                if (visited.contains(next)) continue;
                if (!canOccupy(level, next)) continue;

                int testMinH = Math.min(minH, nh);
                int testMaxH = Math.max(maxHCoord, nh);
                int testMinY = Math.min(minY, ny);
                int testMaxY = Math.max(maxY, ny);

                if ((testMaxH - testMinH + 1) > maxW || (testMaxY - testMinY + 1) > maxH || visited.size() >= maxArea) {
                    return null;
                }

                minH = testMinH;
                maxHCoord = testMaxH;
                minY = testMinY;
                maxY = testMaxY;
                visited.add(next);
                queue.add(next);
            }
        }

        boolean leftSolid = false;
        boolean rightSolid = false;
        for (int y = minY; y <= maxY; y++) {
            BlockPos left = alongX ? new BlockPos(minH - 1, y, fixedCoord) : new BlockPos(fixedCoord, y, minH - 1);
            BlockPos right = alongX ? new BlockPos(maxHCoord + 1, y, fixedCoord) : new BlockPos(fixedCoord, y, maxHCoord + 1);
            if (!level.getBlockState(left).canBeReplaced()) leftSolid = true;
            if (!level.getBlockState(right).canBeReplaced()) rightSolid = true;
        }

        boolean topOrBottomSolid = false;
        for (int h = minH; h <= maxHCoord; h++) {
            BlockPos top = alongX ? new BlockPos(h, maxY + 1, fixedCoord) : new BlockPos(fixedCoord, maxY + 1, h);
            BlockPos bottom = alongX ? new BlockPos(h, minY - 1, fixedCoord) : new BlockPos(fixedCoord, minY - 1, h);
            if (!level.getBlockState(top).canBeReplaced() || !level.getBlockState(bottom).canBeReplaced()) {
                topOrBottomSolid = true;
                break;
            }
        }

        if (!leftSolid || !rightSolid || !topOrBottomSolid) return null;

        return new Opening(alongX, fixedCoord, minH, maxHCoord, minY, maxY, visited);
    }

    private static boolean canOccupy(ServerLevel level, BlockPos pos) {
        return level.getBlockState(pos).canBeReplaced() && !BarricadeData.get(level).isBarricade(pos);
    }

    private static BlockPos getOpeningCenterPos(Opening op) {
        int midH = (op.minH + op.maxH) / 2;
        int midY = (op.minY + op.maxY) / 2;
        return op.alongX ? new BlockPos(midH, midY, op.fixedCoord) : new BlockPos(op.fixedCoord, midY, midH);
    }
}