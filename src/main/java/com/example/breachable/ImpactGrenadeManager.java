package com.example.breachable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;
import org.jetbrains.annotations.Nullable;

import java.util.HashSet;
import java.util.Set;

public final class ImpactGrenadeManager {
    private ImpactGrenadeManager() {}

    public static void detonateImpact(ServerLevel level, Vec3 center, @Nullable Entity owner) {
        double breachRadius = BreachConfig.IMPACT_BREACH_RADIUS.get();
        float pen = BreachConfig.IMPACT_PENETRATION.get().floatValue();
        boolean breakBarricades = BreachConfig.IMPACT_DESTROY_BARRICADES.get();
        boolean breakCastle = BreachConfig.IMPACT_DESTROY_CASTLE.get();

        // Blow out wooden and armored barricades within blast radius
        if (breakBarricades || breakCastle) {
            BarricadeData bData = BarricadeData.get(level);
            Set<Integer> toShatter = new HashSet<>();
            int r = Mth.ceil(breachRadius + 0.5);
            BlockPos origin = BlockPos.containing(center);

            for (int dx = -r; dx <= r; dx++) {
                for (int dy = -r; dy <= r; dy++) {
                    for (int dz = -r; dz <= r; dz++) {
                        BlockPos pos = origin.offset(dx, dy, dz);
                        if (Vec3.atCenterOf(pos).distanceTo(center) > breachRadius + 0.4) continue;
                        BarricadeData.BarricadeGroup group = bData.getAt(pos);
                        if (group == null) continue;
                        if (group.armored() ? breakCastle : breakBarricades) {
                            toShatter.add(group.id());
                        }
                    }
                }
            }
            for (int id : toShatter) {
                BarricadeManager.shatterBarricade(level, bData, id, false);
            }
        }

        // Destroy nearby gadgets (wire, traps, batteries, jammers, breach charges, shields)
        if (BreachConfig.IMPACT_DESTROY_GADGETS.get()) {
            float gadgetRadius = (float) Math.max(2.6, breachRadius * 1.45);
            BanditManager.onExplosion(level, center, gadgetRadius);
            MuteManager.onExplosion(level, center, gadgetRadius);
            BreachChargeManager.onExplosion(level, center, gadgetRadius);
            RazorWireManager.onExplosion(level, center, gadgetRadius);
            EntryTrapManager.onExplosion(level, center, gadgetRadius);
            ShieldManager.onExplosion(level, center, gadgetRadius, pen);
            DenariManager.onExplosion(level, center, gadgetRadius);
            SiphonManager.onExplosion(level, center, gadgetRadius);
            AceSelmaManager.onExplosion(level, center, gadgetRadius);
        }

        // Carve a clean rotation hole through soft walls, vertical-play floors, and foam
        if (BreachConfig.ENABLE_CHISEL_HOLES.get() && ModList.get().isLoaded("chiselsandbits")) {
            ChiselCompat.applyImpactBreach(level, center, breachRadius, pen, owner);
        } else {
            applyFallbackImpactBreach(level, center, breachRadius, pen, owner);
        }

        // Particles and punchy impact audio
        BlockPos soundPos = BlockPos.containing(center);
        level.sendParticles(ParticleTypes.EXPLOSION_EMITTER, center.x, center.y, center.z, 1, 0, 0, 0, 0);
        level.sendParticles(ParticleTypes.LARGE_SMOKE, center.x, center.y, center.z, 18, 0.65, 0.65, 0.65, 0.12);
        level.playSound(null, soundPos, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.BLOCKS, 1.45f, 1.15f);

        // Moderate splash damage to nearby players and mobs
        float maxDamage = BreachConfig.IMPACT_ENTITY_DAMAGE.get().floatValue();
        double dmgRadius = BreachConfig.IMPACT_DAMAGE_RADIUS.get();
        if (maxDamage > 0f && dmgRadius > 0.1) {
            AABB box = new AABB(center, center).inflate(dmgRadius);
            for (LivingEntity living : level.getEntitiesOfClass(LivingEntity.class, box)) {
                if (!living.isAlive() || living.isSpectator()) continue;
                double dist = living.position().add(0, living.getBbHeight() * 0.5, 0).distanceTo(center);
                if (dist > dmgRadius) continue;
                float falloff = (float) Mth.clamp(1.0 - (dist / dmgRadius), 0.15, 1.0);
                living.hurt(level.damageSources().explosion(owner, owner), maxDamage * falloff);
            }
        }
    }

    private static void applyFallbackImpactBreach(
            ServerLevel level,
            Vec3 center,
            double breachRadius,
            float pen,
            @Nullable Entity owner
    ) {
        int r = Mth.ceil(breachRadius + 0.5);
        BlockPos origin = BlockPos.containing(center);
        BlockHealthData healthData = BlockHealthData.get(level);
        FoamData foamData = FoamData.get(level);
        boolean dropBlocks = BreachConfig.DROP_BLOCKS.get();

        for (int dx = -r; dx <= r; dx++) {
            for (int dy = -r; dy <= r; dy++) {
                for (int dz = -r; dz <= r; dz++) {
                    BlockPos pos = origin.offset(dx, dy, dz);
                    if (Vec3.atCenterOf(pos).distanceTo(center) > breachRadius) continue;

                    BlockState state = level.getBlockState(pos);
                    if (state.isAir() || state.getDestroySpeed(level, pos) < 0f) continue;
                    if (ReinforcementManager.isValidReinforcedBlock(level, pos)
                            || MiraData.get(level).isMiraBlock(pos)
                            || ShieldData.get(level).isShieldBlock(pos)) {
                        continue;
                    }

                    boolean isFoam = foamData.isFoamBlock(pos);
                    BreachConfig.BlockSpec spec = BreachConfig.getBlockSpec(state);
                    if (spec == null && isFoam) spec = FoamManager.getFoamSpec();
                    if (spec == null || pen < spec.hardness()) continue;

                    ResetData.recordOriginal(level, pos);
                    healthData.remove(pos);
                    if (isFoam) foamData.removeFoamBlock(pos);
                    level.destroyBlockProgress(pos.hashCode(), pos, -1);
                    level.destroyBlock(pos, !isFoam && dropBlocks, owner);
                    level.sendParticles(
                            new BlockParticleOption(ParticleTypes.BLOCK, state),
                            pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5,
                            10, 0.3, 0.3, 0.3, 0.2
                    );
                }
            }
        }
    }
}
