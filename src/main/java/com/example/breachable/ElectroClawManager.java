package com.example.breachable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.UUID;

/**
 * Server engine for Kaid-inspired Electroclaws:
 * - Electrifies ALL reinforced walls & hatches, deployable shields, razor wire, and armored barricades
 *   within a configurable 3D sphere around each armed Electroclaw.
 * - Zaps Thermite / Breach Charges, shocks enemies touching electrified surfaces, and seamlessly feeds into
 *   BanditManager.isBlockElectrified(...) so Ace S.E.L.M.A., Fuze, Maverick, and all drones react automatically!
 */
public final class ElectroClawManager {
    private static final Direction[] HORIZONTAL = {Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST};
    private static final Map<ResourceKey<Level>, Set<BlockPos>> ELECTRIFIED_CACHE = new HashMap<>();
    private static final Map<ResourceKey<Level>, Map<BlockPos, ElectroClawEntity>> BLOCK_SOURCE_CLAW = new HashMap<>();
    private static final Map<UUID, Long> LAST_SHOCK_TICK = new HashMap<>();

    private ElectroClawManager() {}

    public static void invalidateCache(ServerLevel level) {
        ELECTRIFIED_CACHE.remove(level.dimension());
        BLOCK_SOURCE_CLAW.remove(level.dimension());
    }

    public static void clearLevel(ServerLevel level) {
        invalidateCache(level);
    }

    public static void clearAll() {
        ELECTRIFIED_CACHE.clear();
        BLOCK_SOURCE_CLAW.clear();
        LAST_SHOCK_TICK.clear();
    }

    /** Called immediately when a claw finishes arming so charges on the wall/hatch are zapped right away. */
    public static void onClawArmed(ServerLevel level, ElectroClawEntity claw) {
        Set<BlockPos> powered = collectElectrifiedBlocksForClaw(level, claw);
        if (!powered.isEmpty()) {
            Set<BlockPos> cache = ELECTRIFIED_CACHE.computeIfAbsent(level.dimension(), k -> new HashSet<>());
            Map<BlockPos, ElectroClawEntity> src = BLOCK_SOURCE_CLAW.computeIfAbsent(level.dimension(), k -> new HashMap<>());
            for (BlockPos bp : powered) {
                cache.add(bp);
                src.put(bp, claw);
            }
            if (BreachConfig.BANDIT_DESTROY_THERMITE.get()) {
                ThermiteManager.zapThermiteOnBlocks(level, powered);
                BreachChargeManager.zapChargesOnBlocks(level, powered);
            }
        }
    }

    /** Fast check used by BanditManager.isBlockElectrified(...) so EVERY breach/drone mechanic respects Electroclaws! */
    public static boolean isBlockElectrified(ServerLevel level, BlockPos targetPos) {
        if (!Wave8Config.ELECTRO_CLAW_ENABLED.get()) return false;
        Set<BlockPos> cached = ELECTRIFIED_CACHE.get(level.dimension());
        if (cached != null) {
            return cached.contains(targetPos);
        }
        long now = level.getServer().getTickCount();
        for (ElectroClawEntity claw : collectActiveClaws(level, now)) {
            if (collectElectrifiedBlocksForClaw(level, claw).contains(targetPos)) {
                return true;
            }
        }
        return false;
    }

    public static int onEmpPulse(ServerLevel level, Vec3 center, double radius, int disableTicks, boolean destroy) {
        double rSq = radius * radius;
        long until = level.getServer().getTickCount() + disableTicks;
        List<ElectroClawEntity> hits = new ArrayList<>();
        for (Entity e : level.getAllEntities()) {
            if (e instanceof ElectroClawEntity claw && claw.isAlive() && claw.position().distanceToSqr(center) <= rSq) {
                hits.add(claw);
            }
        }
        int count = 0;
        for (ElectroClawEntity claw : hits) {
            count++;
            if (destroy) {
                claw.destroyClaw(level, false);
            } else {
                claw.disableByEmp(until);
                level.sendParticles(ParticleTypes.SMOKE, claw.getX(), claw.getY() + 0.14, claw.getZ(), 10, 0.16, 0.16, 0.16, 0.03);
                level.playSound(null, claw.blockPosition(), SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 0.7F, 1.45F);
            }
        }
        if (count > 0) {
            invalidateCache(level);
        }
        return count;
    }

    public static void onExplosion(ServerLevel level, Vec3 center, float rawRadius) {
        double maxDist = Math.max(2.2, rawRadius * 0.9);
        double rSq = maxDist * maxDist;
        List<ElectroClawEntity> toDestroy = new ArrayList<>();
        for (Entity e : level.getAllEntities()) {
            if (e instanceof ElectroClawEntity claw && claw.isAlive() && claw.position().distanceToSqr(center) <= rSq) {
                toDestroy.add(claw);
            }
        }
        for (ElectroClawEntity claw : toDestroy) {
            claw.destroyClaw(level, false);
        }
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        if (!Wave8Config.ELECTRO_CLAW_ENABLED.get()) return;
        long gameTime = event.getServer().getTickCount();
        if (gameTime % 4 != 0) return;

        for (ServerLevel level : event.getServer().getAllLevels()) {
            List<ElectroClawEntity> activeClaws = collectActiveClaws(level, gameTime);
            if (activeClaws.isEmpty()) {
                ELECTRIFIED_CACHE.remove(level.dimension());
                BLOCK_SOURCE_CLAW.remove(level.dimension());
                continue;
            }

            Set<BlockPos> allElectrified = new HashSet<>();
            Map<BlockPos, ElectroClawEntity> sourceMap = new HashMap<>();
            RazorWireData wireData = RazorWireData.get(level);
            ElectroClawEntity soundSource = activeClaws.get(0);

            for (ElectroClawEntity claw : activeClaws) {
                if (gameTime % 8 == 0) {
                    level.sendParticles(
                            ParticleTypes.ELECTRIC_SPARK,
                            claw.getX(), claw.getY() + 0.14, claw.getZ(),
                            3, 0.14, 0.14, 0.14, 0.06
                    );
                }
                Set<BlockPos> blocks = collectElectrifiedBlocksForClaw(level, claw);
                for (BlockPos bp : blocks) {
                    allElectrified.add(bp);
                    sourceMap.putIfAbsent(bp, claw);
                }
            }

            ELECTRIFIED_CACHE.put(level.dimension(), allElectrified);
            BLOCK_SOURCE_CLAW.put(level.dimension(), sourceMap);

            if (allElectrified.isEmpty()) continue;

            if (BreachConfig.BANDIT_DESTROY_THERMITE.get()) {
                ThermiteManager.zapThermiteOnBlocks(level, allElectrified);
                BreachChargeManager.zapChargesOnBlocks(level, allElectrified);
            }

            // Crisp electric spark visual feedback on electrified walls, hatches, shields & wire
            if (gameTime % 8 == 0) {
                int sparkLimit = 0;
                for (BlockPos p : allElectrified) {
                    if (sparkLimit++ > 36) break;
                    boolean isWire = wireData.isWire(p);
                    level.sendParticles(
                            ParticleTypes.ELECTRIC_SPARK,
                            p.getX() + 0.5, p.getY() + (isWire ? 0.22 : 0.5), p.getZ() + 0.5,
                            2, 0.42, isWire ? 0.12 : 0.42, 0.42, 0.06
                    );
                }
            }
            if (gameTime % 28 == 0 && soundSource != null) {
                level.playSound(null, soundSource.blockPosition(), SoundEvents.BEACON_AMBIENT, SoundSource.BLOCKS, 0.32F, 1.95F);
            }

            // Shock damage to entities touching electrified panels, hatches, shields, or wire
            float shockDamage = Wave8Config.ELECTRO_CLAW_SHOCK_DAMAGE.get().floatValue();
            int shockInterval = Math.max(4, Wave8Config.ELECTRO_CLAW_SHOCK_INTERVAL_TICKS.get());
            boolean friendlyFire = Wave8Config.ELECTRO_CLAW_FRIENDLY_FIRE.get();
            if (shockDamage > 0.0F) {
                for (BlockPos p : allElectrified) {
                    ElectroClawEntity srcClaw = sourceMap.get(p);
                    AABB touchBox = new AABB(p).inflate(0.14);
                    for (LivingEntity entity : level.getEntitiesOfClass(LivingEntity.class, touchBox)) {
                        if (!entity.isAlive() || entity.isSpectator()) continue;
                        if (!friendlyFire && srcClaw != null && isFriendlyToClaw(srcClaw, entity)) continue;
                        long last = LAST_SHOCK_TICK.getOrDefault(entity.getUUID(), -100L);
                        if (gameTime - last < shockInterval) continue;
                        LAST_SHOCK_TICK.put(entity.getUUID(), gameTime);

                        boolean oc = srcClaw != null && OverclockRelayManager.isEntityOverclocked(srcClaw.getUUID());
                        entity.hurt(level.damageSources().lightningBolt(), oc ? shockDamage * 1.40F : shockDamage);
                        Vec3 center = entity.position().add(0.0, entity.getBbHeight() * 0.5, 0.0);
                        level.sendParticles(ParticleTypes.ELECTRIC_SPARK, center.x, center.y, center.z, 10, 0.25, 0.35, 0.25, 0.20);
                        level.playSound(null, entity.blockPosition(), SoundEvents.FIREWORK_ROCKET_TWINKLE, SoundSource.BLOCKS, 0.6F, 1.75F);
                    }
                }
            }
        }
    }

    private static List<ElectroClawEntity> collectActiveClaws(ServerLevel level, long now) {
        List<ElectroClawEntity> list = new ArrayList<>();
        for (Entity e : level.getAllEntities()) {
            if (e instanceof ElectroClawEntity claw && claw.isActive(now)) {
                list.add(claw);
            }
        }
        return list;
    }

    private static Set<BlockPos> collectElectrifiedBlocksForClaw(ServerLevel level, ElectroClawEntity claw) {
        Set<BlockPos> result = new HashSet<>();
        double r = Math.max(0.75, Wave8Config.ELECTRO_CLAW_RADIUS_BLOCKS.get());
        if (OverclockRelayManager.isEntityOverclocked(claw.getUUID())) r *= 1.25;
        double rSq = r * r;
        Vec3 c = claw.position();

        ReinforcementData rData = ReinforcementData.get(level);
        ShieldData sData = ShieldData.get(level);
        RazorWireData wData = RazorWireData.get(level);
        BarricadeData bData = BarricadeData.get(level);

        boolean allowShields = Wave8Config.ELECTRO_CLAW_ELECTRIFY_SHIELDS.get();
        boolean allowWire = Wave8Config.ELECTRO_CLAW_ELECTRIFY_WIRE.get();
        boolean allowCastle = Wave8Config.ELECTRO_CLAW_ELECTRIFY_CASTLE.get();

        int minX = Mth.floor(c.x - r);
        int maxX = Mth.floor(c.x + r);
        int minY = Mth.floor(c.y - r);
        int maxY = Mth.floor(c.y + r);
        int minZ = Mth.floor(c.z - r);
        int maxZ = Mth.floor(c.z + r);

        Queue<BlockPos> wireQueue = allowWire ? new ArrayDeque<>() : null;
        int wireCount = 0;

        for (int x = minX; x <= maxX; x++) {
            for (int y = minY; y <= maxY; y++) {
                for (int z = minZ; z <= maxZ; z++) {
                    double dx = (x + 0.5) - c.x;
                    double dy = (y + 0.5) - c.y;
                    double dz = (z + 0.5) - c.z;
                    if (dx * dx + dy * dy + dz * dz > rSq) continue;

                    BlockPos bp = new BlockPos(x, y, z);

                    // 1. Reinforced Walls & Hatches (electrifies the entire reinforced panel/hatch!)
                    ReinforcementData.ReinforcementGroup rg = rData.getAt(bp);
                    if (rg != null) {
                        result.addAll(rg.blocks());
                    }

                    // 2. Deployable Shields (both bottom & top blocks!)
                    if (allowShields) {
                        ShieldData.PlacedShield shield = sData.getAt(bp);
                        if (shield != null) {
                            result.add(shield.bottomPos());
                            result.add(shield.topPos());
                        }
                    }

                    // 3. Armored Barricades (Castle)
                    if (allowCastle) {
                        BarricadeData.BarricadeGroup bg = bData.getAt(bp);
                        if (bg != null && bg.armored()) {
                            result.addAll(bg.blocks());
                        }
                    }

                    // 4. Razor Wire clusters
                    if (allowWire && wData.isWire(bp) && result.add(bp.immutable())) {
                        wireQueue.add(bp.immutable());
                        wireCount++;
                    }
                }
            }
        }

        if (wireQueue != null) {
            while (!wireQueue.isEmpty() && wireCount < 10) {
                BlockPos cur = wireQueue.poll();
                for (Direction dir : HORIZONTAL) {
                    BlockPos next = cur.relative(dir).immutable();
                    if (wData.isWire(next) && result.add(next)) {
                        wireQueue.add(next);
                        wireCount++;
                        if (wireCount >= 10) break;
                    }
                }
            }
        }
        return result;
    }

    private static boolean isFriendlyToClaw(ElectroClawEntity claw, LivingEntity target) {
        UUID owner = claw.getOwnerUuid();
        if (owner != null && owner.equals(target.getUUID())) return true;
        String clawTeam = claw.getTeamName();
        if (clawTeam == null || clawTeam.isEmpty()) return false;
        String targetTeam = target.getTeam() != null ? target.getTeam().getName() : MatchManager.getCombatantTeam(target.getUUID());
        return !targetTeam.isEmpty() && clawTeam.equalsIgnoreCase(targetTeam);
    }
}
