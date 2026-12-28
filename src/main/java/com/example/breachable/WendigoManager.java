package com.example.breachable;

import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Server engine for Wendigo Blood Scent (ATK Folklore Finisher — Wave 29):
 * - Passively records short-lived crimson scent nodes ONLY behind wounded (<75% HP) or MedSystem-bleeding combatants!
 * - Full-HP combatants leave ZERO trail (fair!).
 * - When activated (10s default): streams rising 3D crimson blood-vapor ribbons ONLY to the Wendigo hunter
 *   and grants Bloodlust Speed I while pursuing a fresh trail!
 * - Counters: Healing back up stops the trail; EMP shuts down active scent; Mute Jammer disrupts sensory link.
 */
public final class WendigoManager {
    private static final class TrailNode {
        final double x, y, z;
        final long tick;
        TrailNode(double x, double y, double z, long tick) {
            this.x = x; this.y = y; this.z = z; this.tick = tick;
        }
    }

    private static final class ActiveScent {
        final long startTick;
        final long endTick;
        ActiveScent(long startTick, long endTick) {
            this.startTick = startTick;
            this.endTick = endTick;
        }
    }

    private static final Map<ResourceKey<Level>, Map<UUID, Deque<TrailNode>>> BLOOD_TRAILS = new HashMap<>();
    private static final Map<UUID, ActiveScent> ACTIVE_HUNTERS = new HashMap<>();
    private static final Map<UUID, Long> EMP_DISABLED_UNTIL = new HashMap<>();

    private WendigoManager() {}

    public static boolean tryActivate(ServerLevel level, ServerPlayer hunter, Item item) {
        if (!Wave8Config.WENDIGO_ENABLED.get()) return false;
        long now = level.getServer().getTickCount();
        if (now < EMP_DISABLED_UNTIL.getOrDefault(hunter.getUUID(), 0L)) {
            hunter.displayClientMessage(Component.translatable("msg.breachable.wendigo.emp_jammed"), true);
            return false;
        }
        if (ACTIVE_HUNTERS.containsKey(hunter.getUUID())) return false;

        int duration = Math.max(40, Wave8Config.WENDIGO_DURATION_TICKS.get());
        int cooldown = Math.max(duration + 20, Wave8Config.WENDIGO_COOLDOWN_TICKS.get());
        ACTIVE_HUNTERS.put(hunter.getUUID(), new ActiveScent(now, now + duration));
        hunter.getCooldowns().addCooldown(item, cooldown);

        level.playSound(null, hunter.blockPosition(), SoundEvents.WARDEN_HEARTBEAT, SoundSource.PLAYERS, 0.85F, 0.80F);
        hunter.playNotifySound(SoundEvents.WARDEN_ROAR, SoundSource.PLAYERS, 0.35F, 1.45F);
        hunter.playNotifySound(SoundEvents.PHANTOM_FLAP, SoundSource.PLAYERS, 0.65F, 0.72F);
        hunter.displayClientMessage(Component.translatable("msg.breachable.wendigo.activated", Math.round(duration / 20.0F)), true);
        return true;
    }

    public static int onEmpPulse(ServerLevel level, Vec3 center, double radius, int disableTicks) {
        if (!Wave8Config.WENDIGO_ENABLED.get()) return 0;
        double rSq = radius * radius;
        long until = level.getServer().getTickCount() + disableTicks;
        int hit = 0;
        for (ServerPlayer sp : level.players()) {
            if (sp.position().distanceToSqr(center) <= rSq
                    && (ACTIVE_HUNTERS.containsKey(sp.getUUID())
                    || sp.getMainHandItem().is(Breachable.WENDIGO_TOTEM_ITEM.get())
                    || sp.getOffhandItem().is(Breachable.WENDIGO_TOTEM_ITEM.get()))) {
                EMP_DISABLED_UNTIL.put(sp.getUUID(), Math.max(EMP_DISABLED_UNTIL.getOrDefault(sp.getUUID(), 0L), until));
                if (ACTIVE_HUNTERS.remove(sp.getUUID()) != null) {
                    PacketDistributor.sendToPlayer(sp, WendigoSyncPayload.empty());
                }
                hit++;
            }
        }
        return hit;
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        if (!Wave8Config.WENDIGO_ENABLED.get()) return;
        MinecraftServer server = event.getServer();
        long now = server.getTickCount();

        float woundedFrac = Mth.clamp(Wave8Config.WENDIGO_WOUNDED_HP_THRESHOLD.get().floatValue(), 0.15F, 0.98F);
        int trailLifeTicks = Math.max(40, Wave8Config.WENDIGO_TRAIL_LIFETIME_TICKS.get());

        // 1. Passively sample blood trail nodes every 6 ticks ONLY for wounded / bleeding combatants
        if (now % 6 == 0) {
            for (ServerLevel level : server.getAllLevels()) {
                Map<UUID, Deque<TrailNode>> dimMap = BLOOD_TRAILS.computeIfAbsent(level.dimension(), k -> new HashMap<>());

                // Record players
                for (ServerPlayer sp : level.players()) {
                    if (!sp.isAlive() || sp.isSpectator()) continue;
                    if (isWoundedOrBleeding(sp, woundedFrac)) {
                        appendTrailNode(dimMap, sp.getUUID(), sp.getX(), sp.getY() + sp.getBbHeight() * 0.52, sp.getZ(), now);
                    }
                }
                // Record Match/Squad bots too so solo testing works!
                for (Entity e : level.getAllEntities()) {
                    if (e instanceof SquadMinionEntity bot && bot.isAlive()) {
                        if (isWoundedOrBleeding(bot, woundedFrac)) {
                            appendTrailNode(dimMap, bot.getUUID(), bot.getX(), bot.getY() + bot.getBbHeight() * 0.52, bot.getZ(), now);
                        }
                    }
                }

                // Prune expired nodes
                Iterator<Map.Entry<UUID, Deque<TrailNode>>> it = dimMap.entrySet().iterator();
                while (it.hasNext()) {
                    Deque<TrailNode> dq = it.next().getValue();
                    while (!dq.isEmpty() && (now - dq.peekFirst().tick) > trailLifeTicks) {
                        dq.pollFirst();
                    }
                    if (dq.isEmpty()) it.remove();
                }
            }
        }

        // 2. Process active Wendigo hunters (every 4 ticks for crisp 5Hz blood trail updates!)
        if (ACTIVE_HUNTERS.isEmpty() || now % 4 != 0) return;

        double maxRange = Math.max(8.0, Wave8Config.WENDIGO_RANGE.get());
        double maxRangeSq = maxRange * maxRange;
        boolean grantSpeed = Wave8Config.WENDIGO_BLOODLUST_SPEED.get();
        boolean blockedByMute = Wave8Config.WENDIGO_BLOCKED_BY_MUTE.get();

        Iterator<Map.Entry<UUID, ActiveScent>> hit = ACTIVE_HUNTERS.entrySet().iterator();
        while (hit.hasNext()) {
            Map.Entry<UUID, ActiveScent> me = hit.next();
            UUID hid = me.getKey();
            ActiveScent sc = me.getValue();
            ServerPlayer hunter = server.getPlayerList().getPlayer(hid);

            if (hunter == null || !hunter.isAlive() || hunter.isSpectator() || now >= sc.endTick) {
                hit.remove();
                if (hunter != null) {
                    PacketDistributor.sendToPlayer(hunter, WendigoSyncPayload.empty());
                }
                continue;
            }

            ServerLevel level = hunter.serverLevel();
            float remFrac = Mth.clamp((sc.endTick - now) / (float) Math.max(1L, sc.endTick - sc.startTick), 0.0F, 1.0F);
            int remSec = Math.max(1, (int) Math.ceil((sc.endTick - now) / 20.0));

            if (blockedByMute && MuteManager.isBlockJammed(level, hunter.blockPosition())) {
                PacketDistributor.sendToPlayer(hunter, new WendigoSyncPayload(true, true, false, remFrac, remSec, 0, List.of()));
                continue;
            }

            Map<UUID, Deque<TrailNode>> dimMap = BLOOD_TRAILS.getOrDefault(level.dimension(), Map.of());
            Vec3 hPos = hunter.position();
            List<WendigoSyncPayload.TrailSegment> segments = new ArrayList<>();
            Set<UUID> trackedTargets = new HashSet<>();
            boolean freshTrailNearby = false;

            for (Map.Entry<UUID, Deque<TrailNode>> te : dimMap.entrySet()) {
                UUID targetId = te.getKey();
                if (targetId.equals(hid)) continue;
                Entity targetEnt = level.getEntity(targetId);
                if (targetEnt instanceof LivingEntity liv && isFriendly(hunter, liv)) continue;

                Deque<TrailNode> nodes = te.getValue();
                if (nodes.size() < 2) continue;

                TrailNode prev = null;
                boolean anySegForTarget = false;
                for (TrailNode cur : nodes) {
                    if (prev != null) {
                        double dSq = hPos.distanceToSqr(cur.x, cur.y, cur.z);
                        if (dSq <= maxRangeSq) {
                            double segDistSq = (cur.x - prev.x) * (cur.x - prev.x)
                                    + (cur.y - prev.y) * (cur.y - prev.y)
                                    + (cur.z - prev.z) * (cur.z - prev.z);
                            // Ignore teleport jumps > 6 blocks
                            if (segDistSq >= 0.04 && segDistSq <= 36.0) {
                                float fresh = Mth.clamp(1.0F - ((now - cur.tick) / (float) trailLifeTicks), 0.05F, 1.0F);
                                segments.add(new WendigoSyncPayload.TrailSegment(
                                        prev.x, prev.y, prev.z, cur.x, cur.y, cur.z, fresh
                                ));
                                anySegForTarget = true;
                                if (fresh >= 0.45F && dSq <= 576.0) {
                                    freshTrailNearby = true;
                                }
                            }
                        }
                    }
                    prev = cur;
                    if (segments.size() >= 180) break;
                }
                if (anySegForTarget) {
                    trackedTargets.add(targetId);
                }
            }

            if (grantSpeed && freshTrailNearby) {
                hunter.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED, 16, 0, false, false, true));
                if (now % 28 == 0) {
                    hunter.playNotifySound(SoundEvents.WARDEN_HEARTBEAT, SoundSource.PLAYERS, 0.42F, 1.15F);
                }
            }

            PacketDistributor.sendToPlayer(hunter, new WendigoSyncPayload(
                    true, false, grantSpeed && freshTrailNearby, remFrac, remSec, trackedTargets.size(), segments
            ));
        }
    }

    private static void appendTrailNode(Map<UUID, Deque<TrailNode>> dimMap, UUID id, double x, double y, double z, long now) {
        Deque<TrailNode> dq = dimMap.computeIfAbsent(id, k -> new ArrayDeque<>());
        TrailNode last = dq.peekLast();
        if (last != null) {
            double dSq = (x - last.x) * (x - last.x) + (y - last.y) * (y - last.y) + (z - last.z) * (z - last.z);
            if (dSq < 0.09) return; // Don't stack duplicate nodes while standing completely still
        }
        dq.addLast(new TrailNode(x, y, z, now));
        while (dq.size() > 36) {
            dq.pollFirst();
        }
    }

    private static boolean isWoundedOrBleeding(LivingEntity ent, float hpThreshold) {
        if (ent.getMaxHealth() > 0.0F && (ent.getHealth() / ent.getMaxHealth()) <= hpThreshold) {
            return true;
        }
        MedSystemCompat.LimbSnapshot snap = MedSystemCompat.readLimbs(ent);
        if (snap.hasMedSystem()) {
            if (snap.bleeding()) return true;
            if (snap.totalMaxHp() > 0.0F && (snap.totalHp() / snap.totalMaxHp()) <= hpThreshold) return true;
        }
        return false;
    }

    private static boolean isFriendly(ServerPlayer hunter, LivingEntity other) {
        String hSide = MatchManager.getCombatantTeam(hunter.getUUID());
        if ("ATK".equals(hSide) || "DEF".equals(hSide)) {
            if (hSide.equals(MatchManager.getCombatantTeam(other.getUUID()))) return true;
        }
        return hunter.getTeam() != null && other.getTeam() != null && hunter.getTeam().equals(other.getTeam());
    }

    public static void onCombatantEliminated(UUID entityId) {
        ACTIVE_HUNTERS.remove(entityId);
        for (Map<UUID, Deque<TrailNode>> dimMap : BLOOD_TRAILS.values()) {
            dimMap.remove(entityId);
        }
    }

    public static void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        UUID id = event.getEntity().getUUID();
        ACTIVE_HUNTERS.remove(id);
        EMP_DISABLED_UNTIL.remove(id);
        for (Map<UUID, Deque<TrailNode>> dimMap : BLOOD_TRAILS.values()) {
            dimMap.remove(id);
        }
    }

    public static void clearAll(@Nullable ServerLevel level) {
        ACTIVE_HUNTERS.clear();
        EMP_DISABLED_UNTIL.clear();
        BLOOD_TRAILS.clear();
        if (level != null) {
            for (ServerPlayer sp : level.getServer().getPlayerList().getPlayers()) {
                PacketDistributor.sendToPlayer(sp, WendigoSyncPayload.empty());
            }
        }
    }
}
