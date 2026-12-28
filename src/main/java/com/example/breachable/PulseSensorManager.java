package com.example.breachable;

import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.scores.Team;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public final class PulseSensorManager {
    private static final Map<UUID, Long> EMP_DISABLED_UNTIL = new HashMap<>();
    private static final Set<UUID> ACTIVE_RECEIVERS = new HashSet<>();

    private PulseSensorManager() {}

    public static boolean isPlayerScanning(UUID playerId) {
        return ACTIVE_RECEIVERS.contains(playerId);
    }

    public static void clearStates() {
        EMP_DISABLED_UNTIL.clear();
        ACTIVE_RECEIVERS.clear();
    }

    public static int onEmpPulse(ServerLevel level, Vec3 center, double radius, int disableTicks) {
        double radiusSq = radius * radius;
        long until = level.getServer().getTickCount() + disableTicks;
        int hitCount = 0;

        for (ServerPlayer player : level.players()) {
            if (!player.isAlive() || player.isSpectator()) continue;
            if (player.position().distanceToSqr(center) > radiusSq) continue;

            boolean hasSensor = player.getMainHandItem().getItem() instanceof PulseSensorItem
                    || player.getOffhandItem().getItem() instanceof PulseSensorItem;
            if (!hasSensor) continue;

            EMP_DISABLED_UNTIL.put(player.getUUID(), until);
            hitCount++;
            player.displayClientMessage(
                    Component.translatable("msg.breachable.pulse_emp_disabled", disableTicks / 20),
                    true
            );
            PacketDistributor.sendToPlayer(player, new PulsePingPayload(true, false, true, false, List.of()));
        }

        return hitCount;
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        long gameTime = event.getServer().getTickCount();
        int interval = BreachConfig.PULSE_SCAN_INTERVAL_TICKS.get();
        if (gameTime % interval != 0) return;

        double range = BreachConfig.PULSE_RANGE.get();
        double rangeSq = range * range;
        boolean detectMobs = BreachConfig.PULSE_DETECT_MOBS.get();
        boolean detectSameTeam = BreachConfig.PULSE_DETECT_SAME_TEAM.get();
        boolean shareWithTeam = BreachConfig.PULSE_SHARE_WITH_TEAM.get();
        double teamShareRangeSq = BreachConfig.PULSE_TEAM_SHARE_RANGE.get() * BreachConfig.PULSE_TEAM_SHARE_RANGE.get();
        boolean audibleHum = BreachConfig.PULSE_AUDIBLE_HUM.get();

        Set<UUID> receiversThisTick = new HashSet<>();
        Set<UUID> activeScanners = new HashSet<>();

        for (ServerPlayer player : event.getServer().getPlayerList().getPlayers()) {
            if (isActivelyScanning(player)) {
                activeScanners.add(player.getUUID());
            }
        }

        for (ServerPlayer scanner : event.getServer().getPlayerList().getPlayers()) {
            if (!activeScanners.contains(scanner.getUUID())) continue;

            ServerLevel level = scanner.serverLevel();
            receiversThisTick.add(scanner.getUUID());

            Long empUntil = EMP_DISABLED_UNTIL.get(scanner.getUUID());
            if (empUntil != null) {
                if (gameTime < empUntil) {
                    PacketDistributor.sendToPlayer(scanner, new PulsePingPayload(true, false, true, false, List.of()));
                    continue;
                } else {
                    EMP_DISABLED_UNTIL.remove(scanner.getUUID());
                }
            }

            if (BreachConfig.PULSE_JAMMED_BY_MUTE.get() && MuteManager.isBlockJammed(level, scanner.blockPosition())) {
                PacketDistributor.sendToPlayer(scanner, new PulsePingPayload(true, true, false, false, List.of()));
                scanner.playNotifySound(SoundEvents.NOTE_BLOCK_BIT.value(), SoundSource.PLAYERS, 0.35f, 0.5f);
                continue;
            }

            if (audibleHum && gameTime % (interval * 3L) == 0) {
                level.playSound(null, scanner.blockPosition(), SoundEvents.BEACON_AMBIENT, SoundSource.PLAYERS, 0.18f, 1.95f);
            }

            Vec3 eyePos = scanner.getEyePosition();
            AABB box = new AABB(eyePos, eyePos).inflate(range);
            Team scannerTeam = scanner.getTeam();

            List<PulsePingPayload.Ping> pings = new ArrayList<>();
            double closestDist = Double.MAX_VALUE;

            for (LivingEntity target : level.getEntitiesOfClass(LivingEntity.class, box)) {
                if (target == scanner || !target.isAlive() || target.isSpectator()) continue;
                if (target instanceof ReconDroneEntity) continue;

                boolean isPlayer = target instanceof Player;
                boolean isBot = target instanceof SquadMinionEntity;
                if (!isPlayer && !isBot && !detectMobs) continue;

                if ((isPlayer || isBot) && !detectSameTeam && scannerTeam != null && scannerTeam.equals(target.getTeam())) {
                    continue;
                }
                if (isBot && !detectSameTeam) {
                    SquadMinionEntity bot = (SquadMinionEntity) target;
                    String mySide = MatchManager.getPlayerTeam(scanner.getUUID());
                    if (scanner.getUUID().equals(bot.getLeaderUuid())
                            || ((mySide.equals("ATK") || mySide.equals("DEF")) && mySide.equals(bot.getMatchSide()))) {
                        continue;
                    }
                }

                Vec3 chestPos = target.position().add(0, target.getBbHeight() * 0.58, 0);
                double distSq = eyePos.distanceToSqr(chestPos);
                if (distSq > rangeSq) continue;

                double dist = Math.sqrt(distSq);
                if (dist < closestDist) closestDist = dist;

                pings.add(new PulsePingPayload.Ping(chestPos.x, chestPos.y, chestPos.z, (float) dist, isPlayer || isBot));
            }

            PacketDistributor.sendToPlayer(scanner, new PulsePingPayload(true, false, false, false, pings));

            if (!pings.isEmpty()) {
                float proximity = (float) Math.max(0.25, 1.0 - (closestDist / range));
                scanner.playNotifySound(
                        SoundEvents.WARDEN_HEARTBEAT,
                        SoundSource.PLAYERS,
                        0.45f + proximity * 0.55f,
                        0.95f + proximity * 0.35f
                );
            }

            if (shareWithTeam && scannerTeam != null && !pings.isEmpty()) {
                PulsePingPayload teamPayload = new PulsePingPayload(true, false, false, true, pings);
                for (ServerPlayer teammate : level.players()) {
                    if (teammate == scanner || !teammate.isAlive() || teammate.isSpectator()) continue;
                    if (activeScanners.contains(teammate.getUUID())) continue;
                    if (!scannerTeam.equals(teammate.getTeam())) continue;
                    if (teammate.position().distanceToSqr(scanner.position()) > teamShareRangeSq) continue;

                    PacketDistributor.sendToPlayer(teammate, teamPayload);
                    receiversThisTick.add(teammate.getUUID());
                }
            }
        }

        PulsePingPayload offPayload = new PulsePingPayload(false, false, false, false, List.of());
        for (UUID prevId : ACTIVE_RECEIVERS) {
            if (!receiversThisTick.contains(prevId)) {
                ServerPlayer p = event.getServer().getPlayerList().getPlayer(prevId);
                if (p != null) {
                    PacketDistributor.sendToPlayer(p, offPayload);
                }
            }
        }

        ACTIVE_RECEIVERS.clear();
        ACTIVE_RECEIVERS.addAll(receiversThisTick);
    }

    private static boolean isActivelyScanning(ServerPlayer player) {
        if (!player.isAlive() || player.isSpectator()) return false;
        return player.isUsingItem() && player.getUseItem().getItem() instanceof PulseSensorItem;
    }
}
