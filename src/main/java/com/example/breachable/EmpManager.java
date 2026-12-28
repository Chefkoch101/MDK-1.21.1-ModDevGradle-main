package com.example.breachable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

public final class EmpManager {
    private static final DustParticleOptions EMP_WAVE =
            new DustParticleOptions(new Vector3f(0.12f, 0.72f, 1.0f), 1.6f);
    private static final DustParticleOptions EMP_CORE =
            new DustParticleOptions(new Vector3f(0.65f, 0.92f, 1.0f), 1.2f);

    private EmpManager() {}

    public static void detonateEmp(ServerLevel level, Vec3 center, @Nullable Entity owner) {
        double radius = BreachConfig.EMP_RADIUS.get();
        int disableTicks = BreachConfig.EMP_DISABLE_TICKS.get();
        boolean destroyGadgets = BreachConfig.EMP_DESTROY_GADGETS.get();

        int affectedBandits = BanditManager.disableInRadius(level, center, radius, disableTicks, destroyGadgets)
                + ElectroClawManager.onEmpPulse(level, center, radius, disableTicks, destroyGadgets);
        int affectedMutes = MuteManager.disableInRadius(level, center, radius, disableTicks, destroyGadgets);
        int affectedTraps = EntryTrapManager.disableInRadius(level, center, radius, disableTicks, destroyGadgets);
        int affectedSensors = PulseSensorManager.onEmpPulse(level, center, radius, disableTicks)
                + TacticalScannerManager.onEmpPulse(level, center, radius, disableTicks)
                + ClusterChargeManager.onEmpPulse(level, center, radius)
                + GasManager.onEmpPulse(level, center, radius)
                + SilentStepManager.onEmpPulse(level, center, radius, disableTicks)
                + FootprintManager.onEmpPulse(level, center, radius, disableTicks)
                + SuryaGateManager.onEmpPulse(level, center, radius, disableTicks)
                + DenariManager.onEmpPulse(level, center, radius, disableTicks)
                + SiphonManager.onEmpPulse(level, center, radius, disableTicks)
                + AceSelmaManager.onEmpPulse(level, center, radius)
                + SanityStationManager.onEmpPulse(level, center, radius, disableTicks)
                + TacticalRadarManager.onEmpPulse(level, center, radius, disableTicks)
                + MotionScannerManager.onEmpPulse(level, center, radius, disableTicks)
                + KingManager.onEmpPulse(level, center, radius, disableTicks)
                + EchoVisorManager.onEmpPulse(level, center, radius, disableTicks)
                + RegicideManager.onEmpPulse(level, center, radius, disableTicks)
                + SiphonWhipManager.onEmpPulse(level, center, radius, disableTicks)
                + OverclockRelayManager.onEmpPulse(level, center, radius, disableTicks)
                + DeadeyeManager.onEmpPulse(level, center, radius, disableTicks)
                + BadCompositionManager.onEmpPulse(level, center, radius, disableTicks)
                + WendigoManager.onEmpPulse(level, center, radius, disableTicks)
                + BadDoctorManager.onEmpPulse(level, center, radius);
        DeadeyeHomingManager.onEmpPulse(level, center, radius, disableTicks);

        int affectedDrones = 0;
        if (BreachConfig.EMP_AFFECT_DRONES.get()) {
            double radiusSq = radius * radius;
            float droneDmg = BreachConfig.EMP_DRONE_DAMAGE.get().floatValue();
            AABB box = new AABB(center, center).inflate(radius);
            for (Entity entity : level.getEntitiesOfClass(Entity.class, box)) {
                if (entity instanceof Player || !entity.isAlive()) continue;
                if (entity.position().distanceToSqr(center) > radiusSq) continue;

                if (entity instanceof HoloDecoyEntity decoy) {
                    affectedDrones++;
                    decoy.shatterByEnemy(level);
                    continue;
                }

                if (entity instanceof PestBotEntity pest) {
                    affectedDrones++;
                    level.sendParticles(ParticleTypes.ELECTRIC_SPARK, entity.getX(), entity.getY() + 0.12, entity.getZ(), 14, 0.2, 0.15, 0.2, 0.2);
                    if (destroyGadgets) {
                        pest.hurt(level.damageSources().lightningBolt(), 100.0f);
                    } else {
                        pest.disableByEmp(level.getServer().getTickCount() + disableTicks);
                    }
                    continue;
                }

                if (entity instanceof StickyCamEntity cam) {
                    affectedDrones++;
                    level.sendParticles(ParticleTypes.ELECTRIC_SPARK, entity.getX(), entity.getY() + 0.2, entity.getZ(), 18, 0.25, 0.2, 0.25, 0.25);
                    if (destroyGadgets) {
                        cam.hurt(level.damageSources().lightningBolt(), 100.0f);
                    } else {
                        cam.disableByEmp(level.getServer().getTickCount() + disableTicks);
                    }
                    continue;
                }

                if (entity instanceof TwinShellEntity shell) {
                    affectedDrones++;
                    level.sendParticles(ParticleTypes.ELECTRIC_SPARK, entity.getX(), entity.getY() + 1.0, entity.getZ(), 22, 0.3, 0.5, 0.3, 0.25);
                    shell.disableByEmp(level.getServer().getTickCount() + disableTicks);
                    continue;
                }

                ResourceLocation entityId = BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType());
                if (!BreachConfig.isJammedDroneEntity(entityId)) continue;

                affectedDrones++;
                level.sendParticles(ParticleTypes.ELECTRIC_SPARK, entity.getX(), entity.getY() + 0.2, entity.getZ(), 18, 0.25, 0.2, 0.25, 0.25);
                if (entity instanceof LivingEntity living && droneDmg > 0f) {
                    living.hurt(level.damageSources().lightningBolt(), droneDmg);
                } else {
                    entity.discard();
                }
            }
        }

        BlockPos soundPos = BlockPos.containing(center);
        level.playSound(null, soundPos, SoundEvents.BEACON_DEACTIVATE, SoundSource.BLOCKS, 1.8f, 0.65f);
        level.playSound(null, soundPos, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.BLOCKS, 0.85f, 1.65f);
        level.playSound(null, soundPos, SoundEvents.RESPAWN_ANCHOR_CHARGE, SoundSource.BLOCKS, 1.0f, 0.55f);

        level.sendParticles(ParticleTypes.ELECTRIC_SPARK, center.x, center.y, center.z, 45, 0.6, 0.6, 0.6, 0.45);
        level.sendParticles(EMP_CORE, center.x, center.y, center.z, 24, 0.45, 0.45, 0.45, 0.05);

        int ringSteps = 32;
        for (int rStep = 1; rStep <= 2; rStep++) {
            double r = radius * (rStep * 0.5);
            for (int i = 0; i < ringSteps; i++) {
                double angle = (i * Math.PI * 2.0) / ringSteps;
                double px = center.x + Math.cos(angle) * r;
                double pz = center.z + Math.sin(angle) * r;
                level.sendParticles(EMP_WAVE, px, center.y + 0.15, pz, 1, 0, 0, 0, 0);
            }
        }
        for (int i = 0; i < 20; i++) {
            double angle = (i * Math.PI * 2.0) / 20.0;
            double px = center.x + Math.cos(angle) * (radius * 0.7);
            double py = center.y + Math.sin(angle) * (radius * 0.7);
            level.sendParticles(EMP_WAVE, px, py, center.z, 1, 0, 0, 0, 0);
        }

        int total = affectedBandits + affectedMutes + affectedTraps + affectedDrones + affectedSensors;
        if (owner instanceof Player player && total > 0) {
            Component msg = destroyGadgets
                    ? Component.translatable("msg.breachable.emp_destroyed", total)
                    : Component.translatable("msg.breachable.emp_disabled", total, disableTicks / 20);
            player.displayClientMessage(msg, true);
        }
    }
}
