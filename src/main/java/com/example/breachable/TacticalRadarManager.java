package com.example.breachable;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.StainedGlassBlock;
import net.minecraft.world.level.block.StainedGlassPaneBlock;
import net.minecraft.world.level.block.TransparentBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.scores.Team;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Server engine for the Tactical Floor Radar (ATK):
 * - Passive Alert Mode while held: 33x33 local floorplan slice, enemy camera detection (Default Cams, Sticky Cams,
 *   hacked drones, remote shells), and Green / Yellow / Red alert indicator.
 * - Active Precision Mode (Right-click): reveals exact 2D enemy positions & live look cones on the current floor
 *   (plus above/below chevrons) and notifies each spotted enemy with "You have been spotted by <KitName>!".
 * - Counterplay: Signal Jammers jam the screen, EMP grenades temporarily disable it, Silent Step is invisible.
 */
public final class TacticalRadarManager {
    public static final int GRID_SIZE = 33; // +-16 blocks around player (1 cell = 1 block)

    private static final class GridCache {
        int cx;
        int cy;
        int cz;
        long lastScanTick;
    }

    private static final Set<UUID> ACTIVE_VIEWERS = new HashSet<>();
    private static final Map<UUID, Long> PRECISION_UNTIL = new HashMap<>();
    private static final Map<UUID, Long> COOLDOWN_UNTIL = new HashMap<>();
    private static final Map<UUID, Long> EMP_DISABLED_UNTIL = new HashMap<>();
    private static final Map<UUID, GridCache> GRID_CACHE = new HashMap<>();
    private static final Map<UUID, Set<UUID>> PRECISION_NOTIFIED = new HashMap<>();

    private TacticalRadarManager() {}

    public static boolean isPlayerScanning(UUID playerId) {
        return ACTIVE_VIEWERS.contains(playerId) || PRECISION_UNTIL.containsKey(playerId);
    }

    public static void clearStates() {
        ACTIVE_VIEWERS.clear();
        PRECISION_UNTIL.clear();
        COOLDOWN_UNTIL.clear();
        EMP_DISABLED_UNTIL.clear();
        GRID_CACHE.clear();
        PRECISION_NOTIFIED.clear();
    }

    public static void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        UUID id = event.getEntity().getUUID();
        ACTIVE_VIEWERS.remove(id);
        PRECISION_UNTIL.remove(id);
        COOLDOWN_UNTIL.remove(id);
        EMP_DISABLED_UNTIL.remove(id);
        GRID_CACHE.remove(id);
        PRECISION_NOTIFIED.remove(id);
    }

    /**
     * Resolves the scanner's human-readable Kit name for "You have been spotted by <KitName>!" alerts.
     * Falls back cleanly to the player's username outside of an active match or when no kit is assigned.
     */
    public static String resolveScannerKitLabel(ServerPlayer scanner) {
        String activeKit = MatchManager.getActiveRoundKit(scanner.getUUID());
        if (activeKit != null && !activeKit.isBlank()) return activeKit;
        String selKit = MatchManager.getSelectedKitForPlayer(scanner.getUUID());
        if (selKit != null && !selKit.isBlank()) return selKit;
        return scanner.getGameProfile().getName();
    }

    public static int onEmpPulse(ServerLevel level, Vec3 center, double radius, int disableTicks) {
        double rSq = radius * radius;
        long until = level.getServer().getTickCount() + disableTicks;
        int hits = 0;

        for (ServerPlayer player : level.players()) {
            if (!player.isAlive() || player.isSpectator()) continue;
            if (player.position().distanceToSqr(center) > rSq) continue;
            boolean hasRadar = isHoldingRadar(player) || hasRadarInInventory(player);
            if (!hasRadar) continue;

            EMP_DISABLED_UNTIL.put(player.getUUID(), until);
            PRECISION_UNTIL.remove(player.getUUID());
            hits++;
            player.displayClientMessage(Component.translatable("msg.breachable.radar_emp_disabled", Math.max(1, disableTicks / 20)), true);
            if (isHoldingRadar(player)) {
                PacketDistributor.sendToPlayer(player, new TacticalRadarPayload(
                        true, false, 0, false, true, 0, 1, 0, 1, 0, 0, 0, 0, new byte[0], List.of()
                ));
            }
        }
        return hits;
    }

    public static void triggerPrecisionMode(ServerPlayer player) {
        if (!Wave8Config.RADAR_ENABLED.get()) {
            player.displayClientMessage(Component.translatable("msg.breachable.radar_disabled"), true);
            return;
        }
        ServerLevel level = player.serverLevel();
        long now = level.getServer().getTickCount();
        UUID id = player.getUUID();

        Long empUntil = EMP_DISABLED_UNTIL.get(id);
        if (empUntil != null && now < empUntil) {
            player.displayClientMessage(Component.translatable("msg.breachable.radar_emp_disabled", Math.max(1, (empUntil - now) / 20)), true);
            player.playNotifySound(SoundEvents.NOTE_BLOCK_BASS.value(), SoundSource.PLAYERS, 0.6f, 0.55f);
            return;
        }
        if (Wave8Config.RADAR_BLOCKED_BY_MUTE.get() && MuteManager.isBlockJammed(level, player.blockPosition())) {
            player.displayClientMessage(Component.translatable("msg.breachable.signal_jammed"), true);
            player.playNotifySound(SoundEvents.NOTE_BLOCK_BASS.value(), SoundSource.PLAYERS, 0.6f, 0.55f);
            return;
        }

        Long precUntil = PRECISION_UNTIL.get(id);
        if (precUntil != null && now < precUntil) {
            return; // Already active
        }
        Long cdUntil = COOLDOWN_UNTIL.get(id);
        if (cdUntil != null && now < cdUntil && !player.getAbilities().instabuild) {
            int remSec = (int) Math.max(1L, Math.ceil((cdUntil - now) / 20.0));
            player.displayClientMessage(Component.translatable("msg.breachable.radar_cooldown", remSec), true);
            player.playNotifySound(SoundEvents.NOTE_BLOCK_BASS.value(), SoundSource.PLAYERS, 0.55f, 0.65f);
            return;
        }

        int durTicks = Math.max(20, Wave8Config.RADAR_PRECISION_DURATION_SEC.get() * 20);
        int cdTicks = Math.max(20, Wave8Config.RADAR_PRECISION_COOLDOWN_SEC.get() * 20);
        PRECISION_UNTIL.put(id, now + durTicks);
        COOLDOWN_UNTIL.put(id, now + durTicks + cdTicks);
        PRECISION_NOTIFIED.put(id, new HashSet<>());

        player.playNotifySound(SoundEvents.BEACON_ACTIVATE, SoundSource.PLAYERS, 0.55f, 1.85f);
        player.displayClientMessage(Component.translatable("msg.breachable.radar_precision_on", durTicks / 20), true);
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        long now = event.getServer().getTickCount();
        if (now % 4 != 0) return;

        boolean enabled = Wave8Config.RADAR_ENABLED.get();
        double range = Wave8Config.RADAR_RANGE.get();
        double rangeSq = range * range;
        double floorTolY = Wave8Config.RADAR_FLOOR_TOLERANCE_Y.get();
        boolean detectCams = Wave8Config.RADAR_DETECT_CAMERAS.get();
        boolean notifyTargets = Wave8Config.RADAR_NOTIFY_TARGETS.get();
        boolean muteBlocks = Wave8Config.RADAR_BLOCKED_BY_MUTE.get();
        boolean silentStepBlocks = Wave8Config.RADAR_BLOCKED_BY_SILENT_STEP.get();
        boolean audibleHum = Wave8Config.RADAR_AUDIBLE_HUM.get();
        int precMax = Math.max(20, Wave8Config.RADAR_PRECISION_DURATION_SEC.get() * 20);
        int cdMax = Math.max(20, Wave8Config.RADAR_PRECISION_COOLDOWN_SEC.get() * 20);

        Set<UUID> currentViewers = new HashSet<>();

        for (ServerPlayer player : event.getServer().getPlayerList().getPlayers()) {
            UUID id = player.getUUID();
            if (!enabled || !player.isAlive() || player.isSpectator() || !isHoldingRadar(player)) {
                continue;
            }
            currentViewers.add(id);
            ServerLevel level = player.serverLevel();

            int precRem = 0;
            Long pUntil = PRECISION_UNTIL.get(id);
            if (pUntil != null) {
                if (now < pUntil) {
                    precRem = (int) (pUntil - now);
                } else {
                    PRECISION_UNTIL.remove(id);
                    PRECISION_NOTIFIED.remove(id);
                }
            }
            boolean precision = precRem > 0;

            int cdRem = 0;
            Long cUntil = COOLDOWN_UNTIL.get(id);
            if (cUntil != null) {
                if (now < cUntil) {
                    cdRem = precision ? 0 : (int) Math.min(cdMax, cUntil - now);
                } else {
                    COOLDOWN_UNTIL.remove(id);
                }
            }

            Long empUntil = EMP_DISABLED_UNTIL.get(id);
            if (empUntil != null) {
                if (now < empUntil) {
                    PacketDistributor.sendToPlayer(player, new TacticalRadarPayload(
                            true, false, 0, false, true, 0, precMax, cdRem, cdMax, 0, 0, 0, 0, new byte[0], List.of()
                    ));
                    continue;
                }
                EMP_DISABLED_UNTIL.remove(id);
            }

            if (muteBlocks && MuteManager.isBlockJammed(level, player.blockPosition())) {
                PacketDistributor.sendToPlayer(player, new TacticalRadarPayload(
                        true, false, 0, true, false, precRem, precMax, cdRem, cdMax, 0, 0, 0, 0, new byte[0], List.of()
                ));
                continue;
            }

            if (audibleHum && now % 24 == 0) {
                level.playSound(null, player.blockPosition(), SoundEvents.BEACON_AMBIENT, SoundSource.PLAYERS, 0.14f, 1.95f);
            }

            // Build local 33x33 floorplan slice only when player moved >= 2 blocks, changed Y, or every 20 ticks
            int px = player.getBlockX();
            int py = player.getBlockY();
            int pz = player.getBlockZ();
            GridCache cache = GRID_CACHE.computeIfAbsent(id, k -> {
                GridCache gc = new GridCache();
                gc.lastScanTick = -1000L;
                return gc;
            });
            boolean needGrid = !ACTIVE_VIEWERS.contains(id)
                    || Math.abs(px - cache.cx) >= 2
                    || Math.abs(pz - cache.cz) >= 2
                    || py != cache.cy
                    || (now - cache.lastScanTick) >= 20L;

            byte[] gridBytes = new byte[0];
            if (needGrid) {
                cache.cx = px;
                cache.cy = py;
                cache.cz = pz;
                cache.lastScanTick = now;
                gridBytes = scanLocalFloorGrid(level, px, py, pz);
            }

            // Gather enemy contacts & cameras
            List<TacticalRadarPayload.Contact> contacts = new ArrayList<>();
            int alertLevel = 0; // 0=GREEN, 1=YELLOW, 2=RED
            Vec3 eye = player.getEyePosition();
            AABB box = new AABB(eye, eye).inflate(range);
            String myMatchSide = MatchManager.getPlayerTeam(id);
            Team myScoreTeam = player.getTeam();

            String scannerKit = resolveScannerKitLabel(player);
            Set<UUID> notifiedSet = precision ? PRECISION_NOTIFIED.computeIfAbsent(id, k -> new HashSet<>()) : null;

            for (LivingEntity target : level.getEntitiesOfClass(LivingEntity.class, box)) {
                if (target == player || !target.isAlive() || target.isSpectator()) continue;

                // 1. Enemy Cameras / Drones (Default Cams, Sticky Cams, Hacked Drones, Remote Shells)
                if (target instanceof ReconDroneEntity drone) {
                    if (!detectCams) continue;
                    if (drone instanceof HoloDecoyEntity) continue;
                    if (!isEnemyDrone(player, myMatchSide, myScoreTeam, drone)) continue;

                    double camHorizSq = (drone.getX() - player.getX()) * (drone.getX() - player.getX())
                            + (drone.getZ() - player.getZ()) * (drone.getZ() - player.getZ());
                    if (camHorizSq > rangeSq) continue;

                    double camDyAbs = Math.abs(drone.getY() - player.getY());
                    boolean camHasLos = hasLineOfSight(level, drone.getEyePosition(), eye, drone);
                    // Detect cameras on the same floor/ceiling OR elevated outdoor pole cameras with clear LOS!
                    if (camDyAbs > floorTolY + 2.5 && !(camDyAbs <= 18.0 && camHasLos)) continue;

                    boolean camWatching = drone.isCameraActive() && !drone.isJammed();
                    contacts.add(new TacticalRadarPayload.Contact(
                            camWatching ? (byte) 4 : (byte) 3,
                            drone.getX(),
                            drone.getZ(),
                            drone.getYRot()
                    ));
                    alertLevel = Math.max(alertLevel, 1);
                    if (camWatching && camHasLos) {
                        alertLevel = 2;
                    }
                    continue;
                }

                // 2. Enemy Players & Match Bots
                boolean isPlayer = target instanceof Player;
                boolean isBot = target instanceof SquadMinionEntity bot && bot.isMatchBot();
                if (!isPlayer && !isBot) continue;
                if (isFriendlyCombatant(player, myMatchSide, myScoreTeam, target)) continue;
                if (silentStepBlocks && SilentStepManager.isActive(target)) continue;

                double horizDistSq = (target.getX() - player.getX()) * (target.getX() - player.getX())
                        + (target.getZ() - player.getZ()) * (target.getZ() - player.getZ());
                if (horizDistSq > rangeSq) continue;

                double dy = target.getY() - player.getY();
                boolean sameFloor = Math.abs(dy) <= floorTolY;

                if (sameFloor) {
                    alertLevel = Math.max(alertLevel, horizDistSq <= 36.0 ? 2 : 1);
                } else {
                    alertLevel = Math.max(alertLevel, 1);
                }

                if (precision) {
                    byte kind = sameFloor ? (byte) 0 : (dy > 0 ? (byte) 1 : (byte) 2);
                    contacts.add(new TacticalRadarPayload.Contact(
                            kind,
                            target.getX(),
                            target.getZ(),
                            target.getYHeadRot()
                    ));

                    // Reveal Kit on team roster + notify scanned player: "You have been spotted by <KitName>!"
                    MatchManager.onEnemyScanned(level, player, target.getUUID());
                    if (notifyTargets && target instanceof ServerPlayer spVictim && notifiedSet != null
                            && notifiedSet.add(spVictim.getUUID())) {
                        spVictim.displayClientMessage(
                                Component.translatable("msg.breachable.spotted_by_kit", scannerKit),
                                true
                        );
                        spVictim.playNotifySound(SoundEvents.NOTE_BLOCK_PLING.value(), SoundSource.PLAYERS, 0.7f, 0.62f);
                    }
                }
            }

            PacketDistributor.sendToPlayer(player, new TacticalRadarPayload(
                    true, precision, alertLevel, false, false,
                    precRem, precMax, cdRem, cdMax,
                    GRID_SIZE, cache.cx, cache.cz, cache.cy,
                    gridBytes, contacts
            ));
        }

        // Send clean deactivate packet to anyone who just put the radar away
        for (UUID prevId : ACTIVE_VIEWERS) {
            if (!currentViewers.contains(prevId)) {
                ServerPlayer sp = event.getServer().getPlayerList().getPlayer(prevId);
                if (sp != null) {
                    PacketDistributor.sendToPlayer(sp, TacticalRadarPayload.inactive());
                }
            }
        }
        ACTIVE_VIEWERS.clear();
        ACTIVE_VIEWERS.addAll(currentViewers);
    }

    /**
     * Scans a 33x33 local floorplan cell array around (cx, cy, cz):
     * 0 = void/unloaded, 1 = open floor, 2 = solid wall, 3 = door / barricade, 4 = glass / one-way window.
     */
    private static byte[] scanLocalFloorGrid(ServerLevel level, int cx, int cy, int cz) {
        byte[] grid = new byte[GRID_SIZE * GRID_SIZE];
        int half = GRID_SIZE / 2;
        BlockPos.MutableBlockPos mpos = new BlockPos.MutableBlockPos();
        BarricadeData barData = BarricadeData.get(level);
        MiraData miraData = MiraData.get(level);

        for (int gz = 0; gz < GRID_SIZE; gz++) {
            int wz = cz + (gz - half);
            for (int gx = 0; gx < GRID_SIZE; gx++) {
                int wx = cx + (gx - half);
                int idx = gz * GRID_SIZE + gx;
                if (!level.isLoaded(mpos.set(wx, cy, wz))) {
                    grid[idx] = 0;
                    continue;
                }
                mpos.set(wx, cy + 1, wz);
                BlockState wall = level.getBlockState(mpos);
                if (!wall.isAir()) {
                    if (wall.getBlock() instanceof DoorBlock || barData.isBarricade(mpos)) {
                        grid[idx] = 3;
                        continue;
                    }
                    if (wall.getBlock() instanceof StainedGlassBlock
                            || wall.getBlock() instanceof StainedGlassPaneBlock
                            || wall.getBlock() instanceof TransparentBlock
                            || miraData.isMiraBlock(mpos)) {
                        grid[idx] = 4;
                        continue;
                    }
                    if (!wall.getCollisionShape(level, mpos).isEmpty()) {
                        grid[idx] = 2;
                        continue;
                    }
                }
                boolean hasFloor = false;
                for (int y = cy; y >= cy - 2; y--) {
                    mpos.set(wx, y, wz);
                    BlockState fl = level.getBlockState(mpos);
                    if (!fl.isAir() && !fl.getCollisionShape(level, mpos).isEmpty()) {
                        hasFloor = true;
                        break;
                    }
                }
                grid[idx] = hasFloor ? (byte) 1 : (byte) 0;
            }
        }
        return grid;
    }

    private static boolean hasLineOfSight(ServerLevel level, Vec3 from, Vec3 to, Entity sourceEnt) {
        BlockHitResult clip = level.clip(new ClipContext(from, to, ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, sourceEnt));
        if (clip.getType() == HitResult.Type.MISS) return true;
        return clip.getLocation().distanceToSqr(from) + 0.5 >= from.distanceToSqr(to);
    }

    private static boolean isEnemyDrone(ServerPlayer viewer, String viewerSide, Team viewerTeam, ReconDroneEntity drone) {
        if (drone.getOwnerUuid() != null && drone.getOwnerUuid().equals(viewer.getUUID())) return false;
        String dTeam = drone.getTeamName();
        if (!dTeam.isEmpty()) {
            if (("ATK".equals(viewerSide) || "DEF".equals(viewerSide)) && viewerSide.equals(dTeam)) return false;
            if (viewerTeam != null && dTeam.equals(viewerTeam.getName())) return false;
            return true;
        }
        return drone instanceof StickyCamEntity;
    }

    private static boolean isFriendlyCombatant(ServerPlayer viewer, String viewerSide, Team viewerTeam, LivingEntity target) {
        if ("ATK".equals(viewerSide) || "DEF".equals(viewerSide)) {
            String tSide = MatchManager.getCombatantTeam(target.getUUID());
            if ("ATK".equals(tSide) || "DEF".equals(tSide)) {
                return viewerSide.equals(tSide);
            }
        }
        if (target instanceof SquadMinionEntity bot && viewer.getUUID().equals(bot.getLeaderUuid())) {
            return true;
        }
        return viewerTeam != null && viewerTeam.equals(target.getTeam());
    }

    public static boolean isHoldingRadar(Player player) {
        return player.getMainHandItem().getItem() instanceof TacticalRadarItem
                || player.getOffhandItem().getItem() instanceof TacticalRadarItem;
    }

    private static boolean hasRadarInInventory(ServerPlayer player) {
        if (isHoldingRadar(player)) return true;
        for (var st : player.getInventory().items) {
            if (st.getItem() instanceof TacticalRadarItem) return true;
        }
        return false;
    }
}
