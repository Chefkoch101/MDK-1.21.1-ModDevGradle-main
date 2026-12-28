package com.example.breachable;

import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.scores.Team;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Server engine for the Seismic Motion Scanner:
 * 1. Countdown Warning phase: warns all enemies to hold still.
 * 2. Active Seismic Wave: tracks horizontal movement of living enemies (players + match bots).
 *    - Looking around, aiming, crouching in place, or leaning on the spot does NOT trigger.
 *    - Standing inside a friendly Signal Jammer completely shields movement.
 *    - Moving enemies are revealed on the team roster, notified with "You have been spotted by <KitName>!",
 *      and pinned with pulsing 3D markers for the entire scanning team.
 */
public final class MotionScannerManager {
    private static final class ActivePing {
        double x;
        double y;
        double z;
        final String targetName;
        final String kitName;
        long lastRefreshTick;
        long expiresAtTick;
        final int maxDurationTicks;

        ActivePing(double x, double y, double z, String targetName, String kitName, long now, int maxDurationTicks) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.targetName = targetName;
            this.kitName = kitName;
            this.lastRefreshTick = now;
            this.expiresAtTick = now + maxDurationTicks;
            this.maxDurationTicks = maxDurationTicks;
        }
    }

    private static final class ActiveScan {
        final ServerLevel level;
        final UUID scannerUuid;
        final String scannerTeamSide; // "ATK", "DEF", or ""
        final String scannerScoreTeam;
        final String scannerKitLabel;
        final long warningEndsTick;
        final long waveEndsTick;
        final int warningTotalTicks;
        final int waveTotalTicks;
        boolean waveStarted = false;
        final Map<UUID, Vec3> lastEnemyPos = new HashMap<>();
        final Map<UUID, ActivePing> pings = new HashMap<>();
        final Set<UUID> notifiedTargets = new HashSet<>();

        ActiveScan(
                ServerLevel level,
                UUID scannerUuid,
                String scannerTeamSide,
                String scannerScoreTeam,
                String scannerKitLabel,
                long warningEndsTick,
                long waveEndsTick,
                int warningTotalTicks,
                int waveTotalTicks
        ) {
            this.level = level;
            this.scannerUuid = scannerUuid;
            this.scannerTeamSide = scannerTeamSide;
            this.scannerScoreTeam = scannerScoreTeam;
            this.scannerKitLabel = scannerKitLabel;
            this.warningEndsTick = warningEndsTick;
            this.waveEndsTick = waveEndsTick;
            this.warningTotalTicks = warningTotalTicks;
            this.waveTotalTicks = waveTotalTicks;
        }

        boolean isSameTeamAsScanner(ServerPlayer viewer) {
            if (viewer.getUUID().equals(scannerUuid)) return true;
            if ("ATK".equals(scannerTeamSide) || "DEF".equals(scannerTeamSide)) {
                return scannerTeamSide.equals(MatchManager.getPlayerTeam(viewer.getUUID()));
            }
            if (!scannerScoreTeam.isEmpty() && viewer.getTeam() != null) {
                return scannerScoreTeam.equals(viewer.getTeam().getName());
            }
            return false;
        }

        boolean isEnemyOfScanner(LivingEntity candidate) {
            if (candidate.getUUID().equals(scannerUuid)) return false;
            if ("ATK".equals(scannerTeamSide) || "DEF".equals(scannerTeamSide)) {
                String cSide = MatchManager.getCombatantTeam(candidate.getUUID());
                if ("ATK".equals(cSide) || "DEF".equals(cSide)) {
                    return !scannerTeamSide.equals(cSide);
                }
                return false;
            }
            if (candidate instanceof SquadMinionEntity bot && scannerUuid.equals(bot.getLeaderUuid())) {
                return false;
            }
            if (!scannerScoreTeam.isEmpty() && candidate.getTeam() != null) {
                return !scannerScoreTeam.equals(candidate.getTeam().getName());
            }
            return true;
        }
    }

    private static final List<ActiveScan> ACTIVE_SCANS = new ArrayList<>();
    private static final Map<UUID, Long> COOLDOWN_UNTIL = new HashMap<>();
    private static final Map<UUID, Long> EMP_DISABLED_UNTIL = new HashMap<>();
    private static final Set<UUID> PLAYERS_WITH_HUD = new HashSet<>();

    public static boolean isPlayerScanning(UUID playerId) {
        for (ActiveScan scan : ACTIVE_SCANS) {
            if (scan.scannerUuid.equals(playerId)) return true;
        }
        return false;
    }

    private MotionScannerManager() {}

    public static void clearAll(@Nullable ServerLevel level) {
        ACTIVE_SCANS.clear();
        COOLDOWN_UNTIL.clear();
        EMP_DISABLED_UNTIL.clear();
        if (level != null && level.getServer() != null) {
            MotionScannerSyncPayload off = MotionScannerSyncPayload.inactive();
            for (ServerPlayer sp : level.getServer().getPlayerList().getPlayers()) {
                PacketDistributor.sendToPlayer(sp, off);
            }
        }
        PLAYERS_WITH_HUD.clear();
    }

    public static void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        UUID id = event.getEntity().getUUID();
        COOLDOWN_UNTIL.remove(id);
        EMP_DISABLED_UNTIL.remove(id);
        PLAYERS_WITH_HUD.remove(id);
    }

    public static int onEmpPulse(ServerLevel level, Vec3 center, double radius, int disableTicks) {
        double rSq = radius * radius;
        long until = level.getServer().getTickCount() + disableTicks;
        int hits = 0;

        for (ServerPlayer player : level.players()) {
            if (!player.isAlive() || player.isSpectator()) continue;
            if (player.position().distanceToSqr(center) > rSq) continue;
            if (!hasScannerInInventory(player)) continue;

            EMP_DISABLED_UNTIL.put(player.getUUID(), until);
            hits++;
            player.displayClientMessage(Component.translatable("msg.breachable.motion_scan_emp", Math.max(1, disableTicks / 20)), true);
        }
        return hits;
    }

    public static boolean activate(ServerPlayer scanner, ItemStack stack) {
        if (!Wave8Config.MOTION_SCAN_ENABLED.get()) {
            scanner.displayClientMessage(Component.translatable("msg.breachable.motion_scan_disabled"), true);
            return false;
        }
        ServerLevel level = scanner.serverLevel();
        long now = level.getServer().getTickCount();
        UUID id = scanner.getUUID();

        Long empUntil = EMP_DISABLED_UNTIL.get(id);
        if (empUntil != null && now < empUntil) {
            scanner.displayClientMessage(Component.translatable("msg.breachable.motion_scan_emp", Math.max(1, (empUntil - now) / 20)), true);
            scanner.playNotifySound(SoundEvents.NOTE_BLOCK_BASS.value(), SoundSource.PLAYERS, 0.65f, 0.55f);
            return false;
        }
        if (Wave8Config.MOTION_SCAN_BLOCKED_BY_JAMMER.get() && MuteManager.isBlockJammed(level, scanner.blockPosition())) {
            scanner.displayClientMessage(Component.translatable("msg.breachable.signal_jammed"), true);
            scanner.playNotifySound(SoundEvents.NOTE_BLOCK_BASS.value(), SoundSource.PLAYERS, 0.65f, 0.55f);
            return false;
        }

        Long cdUntil = COOLDOWN_UNTIL.get(id);
        if (cdUntil != null && now < cdUntil && !scanner.getAbilities().instabuild) {
            int remSec = (int) Math.max(1L, Math.ceil((cdUntil - now) / 20.0));
            scanner.displayClientMessage(Component.translatable("msg.breachable.motion_scan_cooldown", remSec), true);
            scanner.playNotifySound(SoundEvents.NOTE_BLOCK_BASS.value(), SoundSource.PLAYERS, 0.6f, 0.65f);
            return false;
        }

        String side = MatchManager.getPlayerTeam(id);
        String normSide = ("ATK".equals(side) || "DEF".equals(side)) ? side : "";
        Team scoreTeam = scanner.getTeam();
        String scoreTeamName = scoreTeam != null ? scoreTeam.getName() : "";

        // Prevent stacking two active seismic waves from the same team simultaneously
        for (ActiveScan existing : ACTIVE_SCANS) {
            if (now < existing.waveEndsTick && existing.isSameTeamAsScanner(scanner)) {
                scanner.displayClientMessage(Component.translatable("msg.breachable.motion_scan_already_active"), true);
                return false;
            }
        }

        int warnTicks = Math.max(10, Wave8Config.MOTION_SCAN_WARNING_TICKS.get());
        int waveTicks = Math.max(20, Wave8Config.MOTION_SCAN_ACTIVE_TICKS.get());
        int cdTicks = Math.max(20, Wave8Config.MOTION_SCAN_COOLDOWN_SEC.get() * 20);

        String kitLabel = TacticalRadarManager.resolveScannerKitLabel(scanner);
        ActiveScan scan = new ActiveScan(
                level, id, normSide, scoreTeamName, kitLabel,
                now + warnTicks, now + warnTicks + waveTicks,
                warnTicks, waveTicks
        );
        ACTIVE_SCANS.add(scan);

        COOLDOWN_UNTIL.put(id, now + warnTicks + waveTicks + cdTicks);
        if (!scanner.getAbilities().instabuild) {
            stack.shrink(1);
        }

        // Audible seismic priming cue for everyone in this dimension
        for (ServerPlayer sp : level.players()) {
            sp.playNotifySound(SoundEvents.BEACON_ACTIVATE, SoundSource.PLAYERS, 0.65f, 0.65f);
            sp.playNotifySound(SoundEvents.NOTE_BLOCK_BASS.value(), SoundSource.PLAYERS, 0.85f, 0.55f);
        }
        scanner.displayClientMessage(Component.translatable("msg.breachable.motion_scan_started"), true);
        return true;
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        if (ACTIVE_SCANS.isEmpty() && PLAYERS_WITH_HUD.isEmpty()) return;
        MinecraftServer server = event.getServer();
        long now = server.getTickCount();
        if (now % 2 != 0) return;

        double moveThresh = Math.max(0.01, Wave8Config.MOTION_SCAN_MOVE_THRESHOLD.get());
        double moveThreshSq = moveThresh * moveThresh;
        int pingRefreshTicks = Math.max(2, Wave8Config.MOTION_SCAN_PING_REFRESH_TICKS.get());
        int markerDurTicks = Math.max(10, Wave8Config.MOTION_SCAN_MARKER_TICKS.get());
        boolean applyGlow = Wave8Config.MOTION_SCAN_APPLY_GLOW.get();
        boolean jammerShields = Wave8Config.MOTION_SCAN_BLOCKED_BY_JAMMER.get();
        boolean notifyTargets = Wave8Config.MOTION_SCAN_NOTIFY_TARGETS.get();

        // 1. Advance all active scans
        Iterator<ActiveScan> it = ACTIVE_SCANS.iterator();
        while (it.hasNext()) {
            ActiveScan scan = it.next();
            ServerLevel level = scan.level;

            // Prune expired pings
            scan.pings.values().removeIf(pg -> now >= pg.expiresAtTick);

            if (now < scan.warningEndsTick) {
                // Warning countdown ticks — soft rhythmic sonar countdown tick every 10 ticks (0.5s)
                long rem = scan.warningEndsTick - now;
                if (rem % 10 == 0 && rem > 0) {
                    float pitch = 0.85f + (1.0f - (rem / (float) Math.max(1, scan.warningTotalTicks))) * 0.65f;
                    for (ServerPlayer sp : level.players()) {
                        sp.playNotifySound(SoundEvents.NOTE_BLOCK_BIT.value(), SoundSource.PLAYERS, 0.45f, pitch);
                    }
                }
            } else if (now < scan.waveEndsTick) {
                // Active seismic wave!
                if (!scan.waveStarted) {
                    scan.waveStarted = true;
                    // Snapshot starting positions for all living enemies right when the wave begins
                    for (LivingEntity enemy : collectLivingEnemies(level, scan)) {
                        scan.lastEnemyPos.put(enemy.getUUID(), enemy.position());
                    }
                    for (ServerPlayer sp : level.players()) {
                        sp.playNotifySound(SoundEvents.WARDEN_SONIC_BOOM, SoundSource.PLAYERS, 0.35f, 0.62f);
                        sp.playNotifySound(SoundEvents.NOTE_BLOCK_BASS.value(), SoundSource.PLAYERS, 0.9f, 0.50f);
                    }
                }

                ServerPlayer scannerPlayer = server.getPlayerList().getPlayer(scan.scannerUuid);

                for (LivingEntity enemy : collectLivingEnemies(level, scan)) {
                    UUID eid = enemy.getUUID();
                    Vec3 curPos = enemy.position();
                    Vec3 prevPos = scan.lastEnemyPos.put(eid, curPos);
                    if (prevPos == null) continue;

                    // Signal Jammer completely masks movement during the seismic wave!
                    if (jammerShields && MuteManager.isBlockJammed(level, enemy.blockPosition())) {
                        continue;
                    }

                    double dx = curPos.x - prevPos.x;
                    double dz = curPos.z - prevPos.z;
                    double horizSq = dx * dx + dz * dz;
                    // Ignore teleports (> 9 blocks in 2 ticks) so round resets/respawns don't false-trigger
                    if (horizSq < moveThreshSq || horizSq > 81.0) continue;

                    // Movement detected!
                    if (scannerPlayer != null) {
                        MatchManager.onEnemyScanned(level, scannerPlayer, eid);
                    }

                    if (applyGlow) {
                        enemy.addEffect(new MobEffectInstance(MobEffects.GLOWING, 24, 0, false, false, false));
                    }

                    Vec3 markerPos = curPos.add(0.0, enemy.getBbHeight() * 0.62, 0.0);
                    ActivePing existing = scan.pings.get(eid);
                    if (existing == null) {
                        String tName = MatchManager.getCombatantName(level, eid);
                        if ("Enemy".equals(tName)) tName = enemy.getName().getString();
                        String tKit = MatchManager.getActiveRoundKit(eid);
                        if (tKit == null || tKit.isEmpty()) tKit = tName;

                        scan.pings.put(eid, new ActivePing(
                                markerPos.x, markerPos.y, markerPos.z,
                                tName, tKit, now, markerDurTicks
                        ));

                        // Alert scanning team with crisp ping chime
                        for (ServerPlayer sp : level.players()) {
                            if (scan.isSameTeamAsScanner(sp)) {
                                sp.playNotifySound(SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS, 0.65f, 1.55f);
                            }
                        }
                    } else if ((now - existing.lastRefreshTick) >= pingRefreshTicks) {
                        existing.x = markerPos.x;
                        existing.y = markerPos.y;
                        existing.z = markerPos.z;
                        existing.lastRefreshTick = now;
                        existing.expiresAtTick = now + markerDurTicks;
                    }

                    if (notifyTargets && enemy instanceof ServerPlayer spVictim && scan.notifiedTargets.add(eid)) {
                        spVictim.displayClientMessage(
                                Component.translatable("msg.breachable.motion_scan_detected"),
                                true
                        );
                        spVictim.playNotifySound(SoundEvents.NOTE_BLOCK_PLING.value(), SoundSource.PLAYERS, 0.72f, 0.58f);
                    }
                }
            } else if (scan.pings.isEmpty()) {
                it.remove();
            }
        }

        // 2. Sync per-player HUD state cleanly
        Set<UUID> syncedThisTick = new HashSet<>();
        for (ServerPlayer viewer : server.getPlayerList().getPlayers()) {
            ActiveScan bestScan = null;
            boolean viewerIsTeam = false;
            int bestPhase = 0;

            for (ActiveScan scan : ACTIVE_SCANS) {
                if (scan.level != viewer.serverLevel()) continue;
                boolean sameTeam = scan.isSameTeamAsScanner(viewer);
                boolean isEnemy = !sameTeam && scan.isEnemyOfScanner(viewer);
                int phase = now < scan.warningEndsTick ? 1 : (now < scan.waveEndsTick ? 2 : 0);

                if (sameTeam) {
                    if (phase > 0 || !scan.pings.isEmpty()) {
                        bestScan = scan;
                        viewerIsTeam = true;
                        bestPhase = phase;
                        break;
                    }
                } else if (isEnemy && phase > 0 && viewer.isAlive() && !viewer.isSpectator()) {
                    if (bestScan == null || phase > bestPhase) {
                        bestScan = scan;
                        viewerIsTeam = false;
                        bestPhase = phase;
                    }
                }
            }

            if (bestScan != null) {
                syncedThisTick.add(viewer.getUUID());
                int remTicks = bestPhase == 1
                        ? (int) Math.max(0L, bestScan.warningEndsTick - now)
                        : (bestPhase == 2 ? (int) Math.max(0L, bestScan.waveEndsTick - now) : 0);
                int totTicks = bestPhase == 1 ? bestScan.warningTotalTicks : bestScan.waveTotalTicks;

                List<MotionScannerSyncPayload.Ping> outPings = List.of();
                if (viewerIsTeam && !bestScan.pings.isEmpty()) {
                    outPings = new ArrayList<>(bestScan.pings.size());
                    for (ActivePing pg : bestScan.pings.values()) {
                        int pgRem = (int) Math.max(1L, pg.expiresAtTick - now);
                        outPings.add(new MotionScannerSyncPayload.Ping(
                                pg.x, pg.y, pg.z, pg.targetName, pg.kitName, pgRem, pg.maxDurationTicks
                        ));
                    }
                }

                boolean shielded = !viewerIsTeam && jammerShields
                        && MuteManager.isBlockJammed(viewer.serverLevel(), viewer.blockPosition());

                PacketDistributor.sendToPlayer(viewer, new MotionScannerSyncPayload(
                        true, bestPhase, !viewerIsTeam, shielded, remTicks, Math.max(1, totTicks), outPings
                ));
            }
        }

        // Clear HUD for anyone no longer affected
        MotionScannerSyncPayload off = MotionScannerSyncPayload.inactive();
        for (UUID prevId : PLAYERS_WITH_HUD) {
            if (!syncedThisTick.contains(prevId)) {
                ServerPlayer sp = server.getPlayerList().getPlayer(prevId);
                if (sp != null) {
                    PacketDistributor.sendToPlayer(sp, off);
                }
            }
        }
        PLAYERS_WITH_HUD.clear();
        PLAYERS_WITH_HUD.addAll(syncedThisTick);
    }

    private static List<LivingEntity> collectLivingEnemies(ServerLevel level, ActiveScan scan) {
        List<LivingEntity> out = new ArrayList<>();
        for (ServerPlayer sp : level.players()) {
            if (!sp.isAlive() || sp.isSpectator()) continue;
            if (scan.isEnemyOfScanner(sp)) {
                out.add(sp);
            }
        }
        for (Entity e : level.getAllEntities()) {
            if (e instanceof SquadMinionEntity bot && bot.isMatchBot() && bot.isAlive()) {
                if (scan.isEnemyOfScanner(bot)) {
                    out.add(bot);
                }
            }
        }
        return out;
    }

    private static boolean hasScannerInInventory(ServerPlayer player) {
        if (player.getMainHandItem().getItem() instanceof MotionScannerItem
                || player.getOffhandItem().getItem() instanceof MotionScannerItem) {
            return true;
        }
        for (ItemStack st : player.getInventory().items) {
            if (st.getItem() instanceof MotionScannerItem) return true;
        }
        return false;
    }
}
