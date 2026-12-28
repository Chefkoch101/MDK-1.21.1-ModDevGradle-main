package com.example.breachable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.scores.Team;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;
import java.util.UUID;

/** Server engine for toxic gas clouds (dense concealment + periodic area damage). */
public final class GasManager {
    private static final DustParticleOptions GAS_DENSE_1 =
            new DustParticleOptions(new Vector3f(0.76f, 0.72f, 0.16f), 3.2f);
    private static final DustParticleOptions GAS_DENSE_2 =
            new DustParticleOptions(new Vector3f(0.58f, 0.64f, 0.14f), 2.6f);

    private static final class ActiveGasCloud {
        final ResourceKey<Level> dimension;
        final Vec3 center;
        final double radius;
        @Nullable final UUID ownerUuid;
        final String teamName;
        int ticksRemaining;
        int ageTicks = 0;

        ActiveGasCloud(ResourceKey<Level> dimension, Vec3 center, double radius, @Nullable UUID ownerUuid, String teamName, int durationTicks) {
            this.dimension = dimension;
            this.center = center;
            this.radius = radius;
            this.ownerUuid = ownerUuid;
            this.teamName = teamName;
            this.ticksRemaining = durationTicks;
        }
    }

    private static final List<ActiveGasCloud> CLOUDS = new ArrayList<>();

    private GasManager() {}

    public static void clearAll(ServerLevel level) {
        CLOUDS.removeIf(c -> c.dimension.equals(level.dimension()));
        List<GasCanisterEntity> toDiscard = new ArrayList<>();
        for (Entity e : level.getAllEntities()) {
            if (e instanceof GasCanisterEntity canister) {
                toDiscard.add(canister);
            }
        }
        for (GasCanisterEntity canister : toDiscard) {
            canister.discard();
        }
    }

    public static boolean tryDetonateOldest(ServerLevel level, Player player) {
        List<GasCanisterEntity> owned = new ArrayList<>();
        for (Entity e : level.getAllEntities()) {
            if (e instanceof GasCanisterEntity c && c.isAlive() && player.getUUID().equals(c.getOwnerUuid())) {
                owned.add(c);
            }
        }
        if (owned.isEmpty()) {
            player.displayClientMessage(Component.translatable("msg.breachable.gas_none"), true);
            return false;
        }

        owned.sort(Comparator.comparingLong(GasCanisterEntity::getPlacedTick).thenComparingInt(Entity::getId));
        GasCanisterEntity target = owned.get(0);

        Vec3 center = target.position();
        BlockPos bp = target.blockPosition();
        String team = target.getTeamName();
        target.discard();

        double radius = BreachConfig.GAS_RADIUS.get();
        int duration = Math.max(40, BreachConfig.GAS_DURATION_TICKS.get());
        CLOUDS.add(new ActiveGasCloud(level.dimension(), center, radius, player.getUUID(), team, duration));

        level.playSound(null, player.blockPosition(), SoundEvents.LEVER_CLICK, SoundSource.PLAYERS, 0.7f, 1.55f);
        level.playSound(null, bp, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.BLOCKS, 0.7f, 1.65f);
        level.playSound(null, bp, SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 1.25f, 0.75f);
        spawnGasBurst(level, center, radius, 42);
        return true;
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        if (CLOUDS.isEmpty()) return;

        int dmgInterval = Math.max(4, BreachConfig.GAS_DAMAGE_INTERVAL_TICKS.get());
        float dmgPerTick = BreachConfig.GAS_DAMAGE_PER_TICK.get().floatValue();
        boolean immuneOwner = BreachConfig.GAS_IMMUNE_OWNER.get();
        boolean damageTeammates = BreachConfig.GAS_DAMAGE_TEAMMATES.get();

        Iterator<ActiveGasCloud> it = CLOUDS.iterator();
        while (it.hasNext()) {
            ActiveGasCloud cloud = it.next();
            ServerLevel level = event.getServer().getLevel(cloud.dimension);
            if (level == null) {
                it.remove();
                continue;
            }

            cloud.ageTicks++;
            cloud.ticksRemaining--;

            // Dense smoke particles (ramps up to full radius over the first 10 ticks)
            double grow = Math.min(1.0, (cloud.ageTicks + 2) / 10.0);
            double curRadius = cloud.radius * grow;

            if (cloud.ageTicks % 2 == 0) {
                spawnGasBurst(level, cloud.center, curRadius, 18);
            }
            if (cloud.ageTicks % 18 == 0) {
                level.playSound(null, BlockPos.containing(cloud.center), SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 0.45f, 0.6f);
            }

            // Periodic toxic gas damage
            if (dmgPerTick > 0.0f && cloud.ageTicks % dmgInterval == 0) {
                Player owner = cloud.ownerUuid != null ? level.getPlayerByUUID(cloud.ownerUuid) : null;
                double rSq = curRadius * curRadius;
                AABB box = new AABB(cloud.center, cloud.center).inflate(curRadius);

                for (LivingEntity target : level.getEntitiesOfClass(LivingEntity.class, box)) {
                    if (!target.isAlive() || target.isSpectator() || target instanceof ReconDroneEntity) continue;
                    Vec3 body = target.position().add(0, target.getBbHeight() * 0.5, 0);
                    if (body.distanceToSqr(cloud.center) > rSq) continue;

                    if (target instanceof Player p) {
                        if (immuneOwner && cloud.ownerUuid != null && cloud.ownerUuid.equals(p.getUUID())) continue;
                        if (!damageTeammates && !cloud.teamName.isEmpty()) {
                            Team t = p.getTeam();
                            if (t != null && cloud.teamName.equals(t.getName())) continue;
                        }
                    }

                    target.hurt(level.damageSources().indirectMagic(owner, owner), dmgPerTick);
                    target.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, dmgInterval + 8, 0, false, false, false));
                }
            }

            if (cloud.ticksRemaining <= 0) {
                it.remove();
            }
        }
    }

    private static void spawnGasBurst(ServerLevel level, Vec3 center, double radius, int count) {
        for (int i = 0; i < count; i++) {
            // Uniform sphere sampling, slightly flattened vertically to fill rooms densely
            double u = level.random.nextDouble() * 2.0 - 1.0;
            double theta = level.random.nextDouble() * Math.PI * 2.0;
            double r = Math.cbrt(level.random.nextDouble()) * radius;
            double s = Math.sqrt(Math.max(0.0, 1.0 - u * u));

            double px = center.x + r * s * Math.cos(theta);
            double py = center.y + r * u * 0.72;
            double pz = center.z + r * s * Math.sin(theta);

            if (i % 5 == 0) {
                level.sendParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE, px, py, pz, 1, 0.12, 0.08, 0.12, 0.005);
            } else {
                level.sendParticles((i % 2 == 0) ? GAS_DENSE_1 : GAS_DENSE_2, px, py, pz, 1, 0.18, 0.14, 0.18, 0.0);
            }
        }
    }

    public static void onExplosion(ServerLevel level, Vec3 center, float rawRadius) {
        double maxDist = Math.max(2.2, rawRadius * 0.9);
        double maxSq = maxDist * maxDist;
        for (Entity e : level.getAllEntities()) {
            if (e instanceof GasCanisterEntity canister && canister.isAlive()) {
                if (canister.position().distanceToSqr(center) <= maxSq) {
                    canister.destroyHarmlessly(level);
                }
            }
        }
    }

    public static int onEmpPulse(ServerLevel level, Vec3 center, double radius) {
        double radiusSq = radius * radius;
        int hit = 0;
        for (Entity e : level.getAllEntities()) {
            if (e instanceof GasCanisterEntity canister && canister.isAlive()) {
                if (canister.position().distanceToSqr(center) <= radiusSq) {
                    canister.destroyHarmlessly(level);
                    hit++;
                }
            }
        }
        return hit;
    }
}
