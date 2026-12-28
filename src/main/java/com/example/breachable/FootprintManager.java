package com.example.breachable;

import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.scores.Team;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Server engine for the Footprint Visor (Jackal-style, no wallhack scan).
 * Records directional footprints for moving players (and optional mobs), skips Caveira during Silent Step,
 * and applies damage static + Mute/EMP disruption.
 */
public final class FootprintManager {
    private static final int MAX_STORED_PRINTS_PER_DIM = 700;
    private static final int MAX_SYNCED_PRINTS = 96;

    private record Footprint(
            double x,
            double y,
            double z,
            float yaw,
            boolean leftFoot,
            long createdTick,
            UUID ownerUuid,
            String teamName
    ) {}

    private static final Map<ResourceKey<Level>, Deque<Footprint>> PRINTS_BY_DIM = new HashMap<>();
    private static final Map<UUID, Vec3> LAST_STEP_POS = new HashMap<>();
    private static final Map<UUID, Boolean> NEXT_LEFT_FOOT = new HashMap<>();

    private static final Set<UUID> ACTIVE_VISORS = new HashSet<>();
    private static final Map<UUID, Long> EMP_DISABLED_UNTIL = new HashMap<>();
    private static final Map<UUID, Long> DAMAGE_STATIC_UNTIL = new HashMap<>();
    private static final Map<UUID, Integer> SCANS_USED = new HashMap<>();
    private static final Map<UUID, Long> SCAN_COOLDOWN_UNTIL = new HashMap<>();

    private FootprintManager() {}

    public static boolean isVisorActive(UUID playerId) {
        return ACTIVE_VISORS.contains(playerId);
    }

    public static void toggle(ServerPlayer player) {
        UUID id = player.getUUID();
        if (ACTIVE_VISORS.remove(id)) {
            player.playNotifySound(SoundEvents.TRIPWIRE_CLICK_OFF, SoundSource.PLAYERS, 0.45f, 1.25f);
            PacketDistributor.sendToPlayer(player, new FootprintSyncPayload(false, false, false, false, List.of()));
            return;
        }

        long now = player.serverLevel().getServer().getTickCount();
        Long empUntil = EMP_DISABLED_UNTIL.get(id);
        if (empUntil != null && now < empUntil) {
            player.displayClientMessage(
                    Component.translatable("msg.breachable.visor_emp_disabled", Math.max(1, (empUntil - now) / 20)),
                    true
            );
            player.playNotifySound(SoundEvents.NOTE_BLOCK_BASS.value(), SoundSource.PLAYERS, 0.6f, 0.55f);
            return;
        }

        ACTIVE_VISORS.add(id);
        player.playNotifySound(SoundEvents.TRIPWIRE_CLICK_ON, SoundSource.PLAYERS, 0.45f, 1.8f);
        syncVisorToPlayer(player, now);
    }

    public static int onEmpPulse(ServerLevel level, Vec3 center, double radius, int disableTicks) {
        double rSq = radius * radius;
        long until = level.getServer().getTickCount() + disableTicks;
        int hits = 0;

        for (ServerPlayer player : level.players()) {
            if (!player.isAlive() || player.isSpectator()) continue;
            if (player.position().distanceToSqr(center) > rSq) continue;

            if (!ACTIVE_VISORS.contains(player.getUUID()) && !hasVisorInInventory(player)) continue;

            EMP_DISABLED_UNTIL.put(player.getUUID(), until);
            hits++;
            if (ACTIVE_VISORS.contains(player.getUUID())) {
                player.displayClientMessage(
                        Component.translatable("msg.breachable.visor_emp_disabled", disableTicks / 20),
                        true
                );
                PacketDistributor.sendToPlayer(player, new FootprintSyncPayload(true, false, true, false, List.of()));
            }
        }
        return hits;
    }

    public static void onPlayerDamaged(LivingDamageEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        if (event.getNewDamage() <= 0.01f) return;
        if (!ACTIVE_VISORS.contains(player.getUUID())) return;

        int staticTicks = BreachConfig.VISOR_DAMAGE_STATIC_TICKS.get();
        if (staticTicks <= 0) return;

        long now = player.serverLevel().getServer().getTickCount();
        DAMAGE_STATIC_UNTIL.put(player.getUUID(), now + staticTicks);
        player.playNotifySound(SoundEvents.NOTE_BLOCK_BIT.value(), SoundSource.PLAYERS, 0.4f, 0.45f);
        PacketDistributor.sendToPlayer(player, new FootprintSyncPayload(true, false, false, true, List.of()));
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        long now = event.getServer().getTickCount();
        long lifetimeTicks = Math.max(40L, BreachConfig.VISOR_FOOTPRINT_LIFETIME_SECONDS.get() * 20L);
        double minStepDist = BreachConfig.VISOR_STEP_SPACING.get();
        double minStepDistSq = minStepDist * minStepDist;
        boolean detectMobs = BreachConfig.VISOR_DETECT_MOBS.get();

        // Record new footprints every 3 ticks and prune expired ones
        if (now % 3 == 0) {
            for (ServerLevel level : event.getServer().getAllLevels()) {
                Deque<Footprint> deque = PRINTS_BY_DIM.computeIfAbsent(level.dimension(), k -> new ArrayDeque<>());

                while (!deque.isEmpty() && (now - deque.peekFirst().createdTick()) > lifetimeTicks) {
                    deque.removeFirst();
                }

                for (ServerPlayer player : level.players()) {
                    recordEntityStep(deque, player, now, minStepDistSq);
                }
                // Also record footprints for match bots so Jackal scanning works in bot rounds too
                for (Entity ent : level.getAllEntities()) {
                    if (ent instanceof SquadMinionEntity bot && bot.isMatchBot() && bot.isAlive()) {
                        recordEntityStep(deque, bot, now, minStepDistSq);
                    }
                }

                if (detectMobs && !ACTIVE_VISORS.isEmpty()) {
                    double viewRange = BreachConfig.VISOR_RANGE.get() + 4.0;
                    Set<UUID> sampled = new HashSet<>();
                    for (ServerPlayer viewer : level.players()) {
                        if (!ACTIVE_VISORS.contains(viewer.getUUID())) continue;
                        var box = viewer.getBoundingBox().inflate(viewRange);
                        for (LivingEntity mob : level.getEntitiesOfClass(LivingEntity.class, box)) {
                            if (mob instanceof Player || mob instanceof ReconDroneEntity) continue;
                            if (sampled.add(mob.getUUID())) {
                                recordEntityStep(deque, mob, now, minStepDistSq);
                            }
                        }
                    }
                }
            }
        }

        // Sync visible footprints to active visor wearers every 4 ticks
        if (now % 4 == 0 && !ACTIVE_VISORS.isEmpty()) {
            Iterator<UUID> it = ACTIVE_VISORS.iterator();
            while (it.hasNext()) {
                UUID id = it.next();
                ServerPlayer player = event.getServer().getPlayerList().getPlayer(id);
                if (player == null || !player.isAlive() || player.isSpectator() || !hasVisorInInventory(player)) {
                    it.remove();
                    if (player != null) {
                        PacketDistributor.sendToPlayer(player, new FootprintSyncPayload(false, false, false, false, List.of()));
                    }
                    continue;
                }
                syncVisorToPlayer(player, now);
            }
        }
    }

    private static void recordEntityStep(Deque<Footprint> deque, LivingEntity entity, long now, double minStepDistSq) {
        if (!entity.isAlive() || entity.isSpectator() || !entity.onGround()) return;
        // Caveira counter: Silent Step leaves zero footprints
        if (SilentStepManager.isActive(entity)) {
            LAST_STEP_POS.put(entity.getUUID(), entity.position());
            return;
        }

        Vec3 cur = entity.position();
        Vec3 prev = LAST_STEP_POS.get(entity.getUUID());
        if (prev == null) {
            LAST_STEP_POS.put(entity.getUUID(), cur);
            return;
        }

        double dx = cur.x - prev.x;
        double dz = cur.z - prev.z;
        double distSq = dx * dx + dz * dz;
        if (distSq < minStepDistSq) return;

        // Ignore teleports (e.g. Skopos swap or round spawn) so trails break cleanly
        if (distSq > 36.0) {
            LAST_STEP_POS.put(entity.getUUID(), cur);
            return;
        }

        LAST_STEP_POS.put(entity.getUUID(), cur);

        float moveYaw = (float) (Mth.atan2(-dx, dz) * Mth.RAD_TO_DEG);
        boolean left = NEXT_LEFT_FOOT.getOrDefault(entity.getUUID(), true);
        NEXT_LEFT_FOOT.put(entity.getUUID(), !left);

        double yawRad = moveYaw * Mth.DEG_TO_RAD;
        double sideSign = left ? 0.14 : -0.14;
        double offX = Math.cos(yawRad) * sideSign;
        double offZ = Math.sin(yawRad) * sideSign;

        String mTeam = MatchManager.getCombatantTeam(entity.getUUID());
        String teamName = ("ATK".equals(mTeam) || "DEF".equals(mTeam))
                ? mTeam
                : (entity.getTeam() != null ? entity.getTeam().getName() : "");
        deque.addLast(new Footprint(
                cur.x + offX,
                cur.y,
                cur.z + offZ,
                moveYaw,
                left,
                now,
                entity.getUUID(),
                teamName
        ));
        while (deque.size() > MAX_STORED_PRINTS_PER_DIM) {
            deque.removeFirst();
        }
    }

    private static void syncVisorToPlayer(ServerPlayer viewer, long now) {
        UUID id = viewer.getUUID();
        Long empUntil = EMP_DISABLED_UNTIL.get(id);
        if (empUntil != null) {
            if (now < empUntil) {
                PacketDistributor.sendToPlayer(viewer, new FootprintSyncPayload(true, false, true, false, List.of()));
                return;
            }
            EMP_DISABLED_UNTIL.remove(id);
        }

        Long staticUntil = DAMAGE_STATIC_UNTIL.get(id);
        boolean dmgStatic = staticUntil != null && now < staticUntil;
        if (!dmgStatic) DAMAGE_STATIC_UNTIL.remove(id);

        if (BreachConfig.VISOR_JAMMED_BY_MUTE.get()
                && MuteManager.isBlockJammed(viewer.serverLevel(), viewer.blockPosition())) {
            PacketDistributor.sendToPlayer(viewer, new FootprintSyncPayload(true, true, false, dmgStatic, List.of()));
            return;
        }

        if (dmgStatic) {
            PacketDistributor.sendToPlayer(viewer, new FootprintSyncPayload(true, false, false, true, List.of()));
            return;
        }

        Deque<Footprint> deque = PRINTS_BY_DIM.get(viewer.serverLevel().dimension());
        if (deque == null || deque.isEmpty()) {
            PacketDistributor.sendToPlayer(viewer, new FootprintSyncPayload(true, false, false, false, List.of()));
            return;
        }

        double range = BreachConfig.VISOR_RANGE.get();
        double rangeSq = range * range;
        long lifetimeTicks = Math.max(40L, BreachConfig.VISOR_FOOTPRINT_LIFETIME_SECONDS.get() * 20L);
        boolean showTeammates = BreachConfig.VISOR_SHOW_TEAMMATES.get();
        String matchSide = MatchManager.getPlayerTeam(id);
        Team myTeam = viewer.getTeam();
        String myTeamName = ("ATK".equals(matchSide) || "DEF".equals(matchSide))
                ? matchSide
                : (myTeam != null ? myTeam.getName() : "");
        Vec3 eye = viewer.getEyePosition();

        List<Footprint> candidates = new ArrayList<>();
        for (Footprint fp : deque) {
            if (fp.ownerUuid().equals(id)) continue;
            if (!showTeammates && !myTeamName.isEmpty() && myTeamName.equals(fp.teamName())) continue;
            long age = now - fp.createdTick();
            if (age > lifetimeTicks) continue;

            double dx = fp.x() - eye.x;
            double dy = fp.y() - eye.y;
            double dz = fp.z() - eye.z;
            if ((dx * dx + dy * dy + dz * dz) > rangeSq) continue;
            candidates.add(fp);
        }

        if (candidates.size() > MAX_SYNCED_PRINTS) {
            candidates.sort(Comparator.comparingDouble(fp -> {
                double dx = fp.x() - eye.x;
                double dy = fp.y() - eye.y;
                double dz = fp.z() - eye.z;
                return dx * dx + dy * dy + dz * dz;
            }));
            candidates = candidates.subList(0, MAX_SYNCED_PRINTS);
        }

        List<FootprintSyncPayload.Print> out = new ArrayList<>(candidates.size());
        for (Footprint fp : candidates) {
            float ageFrac = Mth.clamp((now - fp.createdTick()) / (float) lifetimeTicks, 0.0f, 1.0f);
            out.add(new FootprintSyncPayload.Print(fp.x(), fp.y(), fp.z(), fp.yaw(), fp.leftFoot(), ageFrac));
        }

        PacketDistributor.sendToPlayer(viewer, new FootprintSyncPayload(true, false, false, false, out));
    }

    /**
     * Completes a Jackal Eyenox footprint scan:
     * - Identifies the footprint's owner (player or match bot)
     * - Reveals their Operator/Kit on the team roster via MatchManager.onEnemyScanned()
     * - Broadcasts a static 3D location marker (position AT TIME OF SCAN) to scanner & teammates
     */
    public static void handleScanAction(ServerPlayer scanner, FootprintScanActionPayload payload) {
        if (!Wave8Config.JACKAL_SCAN_ENABLED.get()) return;
        UUID scannerId = scanner.getUUID();
        if (!ACTIVE_VISORS.contains(scannerId) || !scanner.isAlive() || scanner.isSpectator()) return;

        ServerLevel level = scanner.serverLevel();
        long now = level.getServer().getTickCount();

        // Check EMP / Damage static / Mute jammer
        Long empUntil = EMP_DISABLED_UNTIL.get(scannerId);
        if (empUntil != null && now < empUntil) return;
        Long staticUntil = DAMAGE_STATIC_UNTIL.get(scannerId);
        if (staticUntil != null && now < staticUntil) return;
        if (BreachConfig.VISOR_JAMMED_BY_MUTE.get() && MuteManager.isBlockJammed(level, scanner.blockPosition())) {
            scanner.displayClientMessage(Component.translatable("msg.breachable.signal_jammed"), true);
            return;
        }

        // Check per-round scan cap & cooldown
        int maxUses = Wave8Config.JACKAL_SCAN_MAX_USES.get();
        int used = SCANS_USED.getOrDefault(scannerId, 0);
        if (maxUses > 0 && used >= maxUses && !scanner.getAbilities().instabuild) {
            scanner.displayClientMessage(Component.translatable("msg.breachable.visor_scan_depleted"), true);
            scanner.playNotifySound(SoundEvents.NOTE_BLOCK_BASS.value(), SoundSource.PLAYERS, 0.6f, 0.55f);
            return;
        }
        Long cdUntil = SCAN_COOLDOWN_UNTIL.get(scannerId);
        if (cdUntil != null && now < cdUntil) {
            int rem = (int) Math.max(1L, Math.ceil((cdUntil - now) / 20.0));
            scanner.displayClientMessage(Component.translatable("msg.breachable.visor_scan_cooldown", rem), true);
            return;
        }

        // Verify scan range
        double maxRange = Wave8Config.JACKAL_SCAN_RANGE.get() + 1.25;
        Vec3 scanPt = new Vec3(payload.targetX(), payload.targetY(), payload.targetZ());
        if (scanner.getEyePosition().distanceToSqr(scanPt) > maxRange * maxRange) {
            return;
        }

        // Find matching enemy footprint closest to payload coordinates
        Deque<Footprint> deque = PRINTS_BY_DIM.get(level.dimension());
        if (deque == null || deque.isEmpty()) return;

        long lifetimeTicks = Math.max(40L, BreachConfig.VISOR_FOOTPRINT_LIFETIME_SECONDS.get() * 20L);
        String scannerMatchSide = MatchManager.getPlayerTeam(scannerId);
        String scannerTeam = ("ATK".equals(scannerMatchSide) || "DEF".equals(scannerMatchSide))
                ? scannerMatchSide
                : (scanner.getTeam() != null ? scanner.getTeam().getName() : "");

        Footprint best = null;
        double bestDistSq = 1.65 * 1.65;
        for (Footprint fp : deque) {
            if (fp.ownerUuid().equals(scannerId)) continue;
            if (!scannerTeam.isEmpty() && scannerTeam.equals(fp.teamName())) continue;
            if ((now - fp.createdTick()) > lifetimeTicks) continue;
            double dx = fp.x() - payload.targetX();
            double dy = fp.y() - payload.targetY();
            double dz = fp.z() - payload.targetZ();
            double dSq = dx * dx + dy * dy + dz * dz;
            if (dSq < bestDistSq) {
                bestDistSq = dSq;
                best = fp;
            }
        }
        if (best == null) {
            scanner.displayClientMessage(Component.translatable("msg.breachable.visor_scan_miss"), true);
            return;
        }

        UUID targetUuid = best.ownerUuid();
        LivingEntity targetEntity = level.getServer().getPlayerList().getPlayer(targetUuid);
        if (targetEntity == null) {
            Entity raw = level.getEntity(targetUuid);
            if (raw instanceof LivingEntity le) {
                targetEntity = le;
            }
        }
        if (targetEntity == null || !targetEntity.isAlive() || targetEntity.isSpectator()) {
            scanner.displayClientMessage(Component.translatable("msg.breachable.visor_scan_dead"), true);
            scanner.playNotifySound(SoundEvents.NOTE_BLOCK_BASS.value(), SoundSource.PLAYERS, 0.55f, 0.65f);
            return;
        }

        // Caveira counter: Silent Step active at completion evades the track ping
        if (Wave8Config.JACKAL_SCAN_BLOCKED_BY_SILENT_STEP.get() && SilentStepManager.isActive(targetEntity)) {
            scanner.displayClientMessage(Component.translatable("msg.breachable.visor_scan_evaded"), true);
            scanner.playNotifySound(SoundEvents.NOTE_BLOCK_BASS.value(), SoundSource.PLAYERS, 0.6f, 0.5f);
            return;
        }

        // Consume scan charge & set cooldown
        if (!scanner.getAbilities().instabuild) {
            SCANS_USED.put(scannerId, used + 1);
        }
        int cdTicks = Math.max(0, Wave8Config.JACKAL_SCAN_COOLDOWN_SEC.get() * 20);
        if (cdTicks > 0) {
            SCAN_COOLDOWN_UNTIL.put(scannerId, now + cdTicks);
        }

        // 1. Reveal enemy Operator Kit on team roster HUD!
        MatchManager.onEnemyScanned(level, scanner, targetUuid);

        String targetName = MatchManager.getCombatantName(level, targetUuid);
        if ("Enemy".equals(targetName)) {
            targetName = targetEntity.getName().getString();
        }
        String kitName = MatchManager.getActiveRoundKit(targetUuid);
        if (kitName == null || kitName.isEmpty()) {
            kitName = MatchManager.getSelectedKitForPlayer(targetUuid);
        }
        if (kitName == null || kitName.isEmpty()) {
            kitName = targetName;
        }

        // 2. Snapshot exact static location AT THE MOMENT OF SCAN and broadcast 3D marker to team!
        Vec3 snapPos = targetEntity.position().add(0.0, targetEntity.getBbHeight() * 0.6, 0.0);
        int markerTicks = Math.max(40, Wave8Config.JACKAL_SCAN_MARKER_SECONDS.get() * 20);

        FootprintMarkerPayload selfPkt = new FootprintMarkerPayload(
                snapPos.x, snapPos.y, snapPos.z, targetName, kitName, markerTicks, false
        );
        FootprintMarkerPayload teamPkt = new FootprintMarkerPayload(
                snapPos.x, snapPos.y, snapPos.z, targetName, kitName, markerTicks, true
        );

        PacketDistributor.sendToPlayer(scanner, selfPkt);
        scanner.playNotifySound(SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS, 0.85f, 1.65f);
        int remaining = maxUses > 0 ? Math.max(0, maxUses - (used + 1)) : 99;
        Component msg = maxUses > 0
                ? Component.translatable("msg.breachable.visor_scan_success", kitName, targetName, remaining)
                : Component.translatable("msg.breachable.visor_scan_success_inf", kitName, targetName);
        scanner.displayClientMessage(msg, true);

        Team scoreTeam = scanner.getTeam();
        for (ServerPlayer mate : level.getServer().getPlayerList().getPlayers()) {
            if (mate == scanner) continue;
            boolean sameTeam = false;
            if ("ATK".equals(scannerMatchSide) || "DEF".equals(scannerMatchSide)) {
                sameTeam = scannerMatchSide.equals(MatchManager.getPlayerTeam(mate.getUUID()));
            } else if (scoreTeam != null) {
                sameTeam = scoreTeam.equals(mate.getTeam());
            }
            if (sameTeam) {
                PacketDistributor.sendToPlayer(mate, teamPkt);
                mate.displayClientMessage(Component.translatable("msg.breachable.visor_scan_team", kitName, targetName), true);
                mate.playNotifySound(SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS, 0.55f, 1.55f);
            }
        }

        // 3. Optional subtle warning to scanned enemy
        if (Wave8Config.JACKAL_SCAN_NOTIFY_TARGET.get() && targetEntity instanceof ServerPlayer spVictim) {
            spVictim.displayClientMessage(Component.translatable("msg.breachable.visor_scanned_warning"), true);
            spVictim.playNotifySound(SoundEvents.NOTE_BLOCK_PLING.value(), SoundSource.PLAYERS, 0.65f, 0.65f);
        }
    }

    public static void onPlayerDeath(LivingDeathEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        UUID id = player.getUUID();
        ACTIVE_VISORS.remove(id);
        DAMAGE_STATIC_UNTIL.remove(id);
        EMP_DISABLED_UNTIL.remove(id);
        LAST_STEP_POS.remove(id);
        PacketDistributor.sendToPlayer(player, new FootprintSyncPayload(false, false, false, false, List.of()));
    }

    public static void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        UUID id = player.getUUID();
        ACTIVE_VISORS.remove(id);
        DAMAGE_STATIC_UNTIL.remove(id);
        EMP_DISABLED_UNTIL.remove(id);
        LAST_STEP_POS.remove(id);
        NEXT_LEFT_FOOT.remove(id);
        SCANS_USED.remove(id);
        SCAN_COOLDOWN_UNTIL.remove(id);
    }

    public static void clearAll(ServerLevel level) {
        PRINTS_BY_DIM.remove(level.dimension());
        SCANS_USED.clear();
        SCAN_COOLDOWN_UNTIL.clear();
        for (ServerPlayer player : level.players()) {
            UUID id = player.getUUID();
            ACTIVE_VISORS.remove(id);
            DAMAGE_STATIC_UNTIL.remove(id);
            EMP_DISABLED_UNTIL.remove(id);
            LAST_STEP_POS.remove(id);
            PacketDistributor.sendToPlayer(player, new FootprintSyncPayload(false, false, false, false, List.of()));
        }
    }

    private static boolean hasVisorInInventory(ServerPlayer player) {
        if (player.getOffhandItem().getItem() instanceof FootprintVisorItem) return true;
        for (ItemStack st : player.getInventory().items) {
            if (st.getItem() instanceof FootprintVisorItem) return true;
        }
        return false;
    }
}
