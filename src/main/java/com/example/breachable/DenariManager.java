package com.example.breachable;

import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.scores.Team;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class DenariManager {
    private static final Map<Long, Long> BEAM_COOLDOWN_UNTIL = new HashMap<>();

    private DenariManager() {}

    public static void clearStates() {
        BEAM_COOLDOWN_UNTIL.clear();
    }

    public static int onEmpPulse(ServerLevel level, Vec3 center, double radius, int disableTicks) {
        long until = level.getServer().getTickCount() + disableTicks;
        double rSq = radius * radius;
        int hits = 0;
        for (Entity e : level.getAllEntities()) {
            if (e instanceof DenariConnectorEntity conn && conn.isAlive() && conn.position().distanceToSqr(center) <= rSq) {
                conn.disableByEmp(until);
                level.sendParticles(ParticleTypes.ELECTRIC_SPARK, conn.getX(), conn.getY() + 0.12, conn.getZ(), 14, 0.2, 0.2, 0.2, 0.2);
                hits++;
            }
        }
        if (hits > 0) GadgetLaserSyncPayload.broadcastLevel(level);
        return hits;
    }

    public static void onExplosion(ServerLevel level, Vec3 center, float radius) {
        double rSq = radius * radius;
        List<DenariConnectorEntity> toDestroy = new ArrayList<>();
        for (Entity e : level.getAllEntities()) {
            if (e instanceof DenariConnectorEntity conn && conn.isAlive() && conn.position().distanceToSqr(center) <= rSq) {
                toDestroy.add(conn);
            }
        }
        for (DenariConnectorEntity conn : toDestroy) {
            conn.destroyNode(level, false);
        }
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        if (!Wave8Config.DENARI_ENABLED.get()) return;
        long now = event.getServer().getTickCount();
        if (now % 2 != 0) return;

        double maxDist = Wave8Config.DENARI_MAX_LINK_DISTANCE.get();
        double maxDistSq = maxDist * maxDist;
        float tripDmg = Wave8Config.DENARI_TRIP_DAMAGE.get().floatValue();
        int slowTicks = Wave8Config.DENARI_SLOWNESS_DURATION_TICKS.get();
        int slowAmp = Wave8Config.DENARI_SLOWNESS_AMPLIFIER.get();
        int rearmTicks = Wave8Config.DENARI_BEAM_REARM_TICKS.get();
        boolean alertOwner = Wave8Config.DENARI_ALERT_OWNER_ON_TRIP.get();

        for (ServerLevel level : event.getServer().getAllLevels()) {
            List<DenariConnectorEntity> nodes = collectActiveNodes(level, now);
            if (nodes.size() < 2) continue;

            boolean changed = false;

            for (int i = 0; i < nodes.size(); i++) {
                DenariConnectorEntity a = nodes.get(i);
                Vec3 pa = a.getLaserAnchor();
                for (int j = i + 1; j < nodes.size(); j++) {
                    DenariConnectorEntity b = nodes.get(j);
                    if (!canLink(a, b)) continue;
                    Vec3 pb = b.getLaserAnchor();
                    if (pa.distanceToSqr(pb) > maxDistSq) continue;
                    if (!hasClearLineOfSight(level, a, pa, pb)) continue;

                    long pairKey = pairKey(a.getId(), b.getId());
                    if (now < BEAM_COOLDOWN_UNTIL.getOrDefault(pairKey, 0L)) continue;

                    AABB segBox = new AABB(pa, pb).inflate(0.55);
                    for (LivingEntity target : level.getEntitiesOfClass(LivingEntity.class, segBox)) {
                        if (!target.isAlive() || target.isSpectator()) continue;
                        if (isFriendlyToNode(a, target)) continue;
                        if (!intersectsSegment(target.getBoundingBox().inflate(0.12), pa, pb)) continue;

                        boolean oc = OverclockRelayManager.isEntityOverclocked(a.getUUID()) || OverclockRelayManager.isEntityOverclocked(b.getUUID());
                        if (tripDmg > 0.0f) {
                            target.hurt(level.damageSources().magic(), oc ? tripDmg * 1.45F : tripDmg);
                        }
                        if (slowTicks > 0) {
                            target.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, oc ? Math.round(slowTicks * 1.25F) : slowTicks, oc ? slowAmp + 1 : slowAmp, false, true, true));
                        }

                        Vec3 mid = target.position().add(0, target.getBbHeight() * 0.55, 0);
                        level.sendParticles(ParticleTypes.ELECTRIC_SPARK, mid.x, mid.y, mid.z, 20, 0.25, 0.35, 0.25, 0.25);
                        level.playSound(null, target.blockPosition(), SoundEvents.TRIPWIRE_CLICK_ON, SoundSource.BLOCKS, 1.0f, 1.85f);
                        level.playSound(null, target.blockPosition(), SoundEvents.BEACON_DEACTIVATE, SoundSource.BLOCKS, 0.75f, 1.45f);

                        if (target instanceof ServerPlayer victim) {
                            victim.displayClientMessage(Component.translatable("msg.breachable.denari_tripped"), true);
                        }
                        if (alertOwner && a.getOwnerUuid() != null) {
                            ServerPlayer owner = level.getServer().getPlayerList().getPlayer(a.getOwnerUuid());
                            if (owner != null) {
                                owner.displayClientMessage(Component.translatable("msg.breachable.denari_owner_alert", target.getDisplayName().getString()), true);
                            }
                        }

                        boolean ocRearm = OverclockRelayManager.isEntityOverclocked(a.getUUID()) || OverclockRelayManager.isEntityOverclocked(b.getUUID());
                        BEAM_COOLDOWN_UNTIL.put(pairKey, now + (ocRearm ? Math.max(10, Math.round(rearmTicks * 0.60F)) : rearmTicks));
                        changed = true;
                        break;
                    }
                }
            }

            if (changed || now % 10 == 0) {
                GadgetLaserSyncPayload.broadcastLevel(level);
            }
        }
    }

    public static List<GadgetLaserSyncPayload.BeamEntry> buildSyncList(ServerLevel level) {
        long now = level.getServer().getTickCount();
        List<DenariConnectorEntity> nodes = collectActiveNodes(level, now);
        List<GadgetLaserSyncPayload.BeamEntry> beams = new ArrayList<>();
        double maxDist = Wave8Config.DENARI_MAX_LINK_DISTANCE.get();
        double maxDistSq = maxDist * maxDist;

        for (int i = 0; i < nodes.size(); i++) {
            DenariConnectorEntity a = nodes.get(i);
            Vec3 pa = a.getLaserAnchor();
            for (int j = i + 1; j < nodes.size(); j++) {
                DenariConnectorEntity b = nodes.get(j);
                if (!canLink(a, b)) continue;
                Vec3 pb = b.getLaserAnchor();
                if (pa.distanceToSqr(pb) > maxDistSq) continue;
                if (!hasClearLineOfSight(level, a, pa, pb)) continue;

                long pairKey = pairKey(a.getId(), b.getId());
                boolean active = now >= BEAM_COOLDOWN_UNTIL.getOrDefault(pairKey, 0L);
                beams.add(new GadgetLaserSyncPayload.BeamEntry(pa.x, pa.y, pa.z, pb.x, pb.y, pb.z, active));
            }
        }
        return beams;
    }

    private static List<DenariConnectorEntity> collectActiveNodes(ServerLevel level, long now) {
        List<DenariConnectorEntity> list = new ArrayList<>();
        for (Entity e : level.getAllEntities()) {
            if (e instanceof DenariConnectorEntity conn && conn.isAlive() && conn.isStuck() && !conn.isEmpDisabled(now)) {
                list.add(conn);
            }
        }
        return list;
    }

    private static boolean canLink(DenariConnectorEntity a, DenariConnectorEntity b) {
        if (a.getOwnerUuid() != null && a.getOwnerUuid().equals(b.getOwnerUuid())) return true;
        if (!Wave8Config.DENARI_LINK_WITH_TEAMMATES.get()) return false;
        return !a.getTeamName().isEmpty() && a.getTeamName().equals(b.getTeamName());
    }

    private static boolean isFriendlyToNode(DenariConnectorEntity node, LivingEntity target) {
        if (target instanceof Player p) {
            if (node.getOwnerUuid() != null && node.getOwnerUuid().equals(p.getUUID())) return true;
            if (!node.getTeamName().isEmpty()) {
                Team t = p.getTeam();
                if (t != null && node.getTeamName().equals(t.getName())) return true;
                String side = MatchManager.getPlayerTeam(p.getUUID());
                if (!side.isEmpty() && node.getTeamName().equals(side)) return true;
            }
        } else if (target instanceof SquadMinionEntity bot) {
            if (node.getOwnerUuid() != null && node.getOwnerUuid().equals(bot.getLeaderUuid())) return true;
            if (!node.getTeamName().isEmpty() && node.getTeamName().equals(bot.getMatchSide())) return true;
        }
        return false;
    }

    private static boolean hasClearLineOfSight(ServerLevel level, Entity context, Vec3 from, Vec3 to) {
        double dist = from.distanceTo(to);
        if (dist < 0.25) return true;
        Vec3 dir = to.subtract(from).scale(1.0 / dist);
        Vec3 start = from.add(dir.scale(0.14));
        Vec3 end = to.subtract(dir.scale(0.14));
        BlockHitResult clip = level.clip(new ClipContext(
                start, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, context
        ));
        return clip.getType() == HitResult.Type.MISS;
    }

    private static boolean intersectsSegment(AABB box, Vec3 a, Vec3 b) {
        if (box.contains(a) || box.contains(b)) return true;
        return box.clip(a, b).isPresent();
    }

    private static long pairKey(int idA, int idB) {
        int lo = Math.min(idA, idB);
        int hi = Math.max(idA, idB);
        return (((long) lo) << 32) | (hi & 0xFFFFFFFFL);
    }
}
